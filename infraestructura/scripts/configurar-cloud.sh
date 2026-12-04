#!/usr/bin/env bash
set -euo pipefail

REGION="us-east-1"

configurar() {
    local stack="$1"
    local plantilla="$2"
    local cambios="ci-${GITHUB_RUN_ID}-${GITHUB_RUN_ATTEMPT}"

    echo "===== CONFIGURANDO: $stack ====="

    aws cloudformation validate-template \
        --template-body "file://$plantilla" \
        --region "$REGION" >/dev/null

    aws cloudformation describe-stacks \
        --stack-name "$stack" \
        --query 'Stacks[0].Parameters[].ParameterKey' \
        --output json \
        --region "$REGION" |
        jq '[.[]? | {ParameterKey: ., UsePreviousValue: true}]' \
        > /tmp/parametros.json

    id="$(aws cloudformation create-change-set \
        --stack-name "$stack" \
        --change-set-name "$cambios" \
        --change-set-type UPDATE \
        --template-body "file://$plantilla" \
        --parameters file:///tmp/parametros.json \
        --capabilities CAPABILITY_NAMED_IAM \
        --query Id \
        --output text \
        --region "$REGION")"

    if ! aws cloudformation wait change-set-create-complete \
        --change-set-name "$id" \
        --region "$REGION"; then

        motivo="$(aws cloudformation describe-change-set \
            --change-set-name "$id" \
            --query StatusReason \
            --output text \
            --region "$REGION")"

        if grep -Eiq "didn.t contain changes|no updates are to be performed" <<< "$motivo"; then
            aws cloudformation delete-change-set \
                --change-set-name "$id" \
                --region "$REGION"

            echo "$stack : CONFIGURACION VIGENTE"
            return 0
        fi

        echo "$motivo"
        return 1
    fi

    aws cloudformation describe-change-set \
        --change-set-name "$id" \
        --region "$REGION" \
        --output json > /tmp/cambios.json

    if ! jq -e '
        all(.Changes[]?;
            .ResourceChange.Action == "Add" or
            (.ResourceChange.Action == "Modify" and
             .ResourceChange.Replacement == "False")
        )' /tmp/cambios.json >/dev/null; then

        echo "Cambio potencialmente destructivo. Ejecucion bloqueada."
        return 1
    fi

    aws cloudformation execute-change-set \
        --change-set-name "$id" \
        --region "$REGION"

    aws cloudformation wait stack-update-complete \
        --stack-name "$stack" \
        --region "$REGION"

    echo "$stack : CONFIGURACION OK"
}

configurar recetaya-swarm infraestructura/ec2-swarm.yaml
configurar recetaya-rds infraestructura/rds-postgresql.yaml
configurar recetaya-sqs infraestructura/sqs.yaml
configurar recetaya-balanceador infraestructura/balanceador.json
configurar recetaya-lambda infraestructura/lambda.json
configurar recetaya-api-gateway infraestructura/api-gateway.json

echo "INFRAESTRUCTURA CLOUD: OK"
