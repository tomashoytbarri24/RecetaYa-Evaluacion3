#!/usr/bin/env bash
set -euo pipefail

VERSION="${1:?Version requerida}"
REGION="us-east-1"
ECR="726923057054.dkr.ecr.us-east-1.amazonaws.com"

[[ "$VERSION" =~ ^ci-[0-9]+-[0-9]+$ ]]

exec 9>/var/lock/recetaya-deploy.lock
flock -n 9

SERVICIOS=(auth inventario recetas dispensacion)

declare -A PUERTOS=(
    [auth]=8081
    [inventario]=8080
    [recetas]=8082
    [dispensacion]=8083
)

declare -A ANTERIORES
declare -A NUEVAS
ACTUALIZADOS=()

salud() {
    local servicio="$1"
    local puerto="${PUERTOS[$servicio]}"

    for intento in {1..30}; do
        if curl -fsS --max-time 4 \
            "http://127.0.0.1:$puerto/actuator/health" \
            2>/dev/null | grep -q '"status":"UP"'; then
            echo "$servicio : HEALTH UP"
            return 0
        fi
        sleep 4
    done

    return 1
}

revertir() {
    trap - ERR
    set +e

    echo "ERROR DE DESPLIEGUE: iniciando reversion"

    for ((i=${#ACTUALIZADOS[@]}-1; i>=0; i--)); do
        servicio="${ACTUALIZADOS[$i]}"

        timeout 180 docker service update \
            --detach=false \
            --with-registry-auth \
            --image "${ANTERIORES[$servicio]}" \
            "recetaya_$servicio"

        salud "$servicio" || echo "REVISAR: $servicio"
    done

    exit 1
}

docker node ls

aws ecr get-login-password --region "$REGION" |
    docker login --username AWS --password-stdin "$ECR"

for servicio in "${SERVICIOS[@]}"; do
    ANTERIORES[$servicio]="$(docker service inspect \
        --format '{{.Spec.TaskTemplate.ContainerSpec.Image}}' \
        "recetaya_$servicio")"

    digest="$(aws ecr describe-images \
        --repository-name "recetaya/$servicio" \
        --image-ids "imageTag=$VERSION" \
        --query 'imageDetails[0].imageDigest' \
        --output text \
        --region "$REGION")"

    [[ "$digest" =~ ^sha256:[a-f0-9]{64}$ ]]

    NUEVAS[$servicio]="$ECR/recetaya/$servicio:$VERSION@$digest"

    salud "$servicio"
done

trap revertir ERR

for servicio in "${SERVICIOS[@]}"; do
    echo "DESPLEGANDO: $servicio"

    ACTUALIZADOS+=("$servicio")

    timeout 180 docker service update \
        --detach=false \
        --with-registry-auth \
        --update-failure-action rollback \
        --image "${NUEVAS[$servicio]}" \
        "recetaya_$servicio"

    actual="$(docker service inspect \
        --format '{{.Spec.TaskTemplate.ContainerSpec.Image}}' \
        "recetaya_$servicio")"

    [[ "$actual" == "${NUEVAS[$servicio]}" ]]

    salud "$servicio"
done

for servicio in "${SERVICIOS[@]}"; do
    salud "$servicio"
done

docker stack services recetaya

echo "DESPLIEGUE AUTOMATIZADO: OK"
