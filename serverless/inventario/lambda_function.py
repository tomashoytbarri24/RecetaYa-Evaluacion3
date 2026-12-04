import os
import logging
import urllib.request

logger = logging.getLogger()
logger.setLevel(logging.INFO)


def lambda_handler(event, context):
    url = os.environ["INVENTARIO_URL"].rstrip("/")
    secreto = os.environ["RECETAYA_LAMBDA_SECRETO"]

    fallidos = []

    for registro in event["Records"]:
        mensaje_id = registro["messageId"]

        try:
            solicitud = urllib.request.Request(
                url=f"{url}/interno/inventario/eventos",
                data=registro["body"].encode("utf-8"),
                headers={
                    "Content-Type": "application/json",
                    "X-RecetaYa-Interno": secreto
                },
                method="POST"
            )

            with urllib.request.urlopen(
                solicitud, timeout=10
            ) as respuesta:
                if not 200 <= respuesta.status < 300:
                    raise RuntimeError("Respuesta no satisfactoria")

            logger.info(
                "Solicitud procesada correctamente: %s",
                mensaje_id
            )

        except Exception as error:
            logger.error(
                "Solicitud pendiente de reintento: %s - %s",
                mensaje_id,
                type(error).__name__
            )

            fallidos.append({
                "itemIdentifier": mensaje_id
            })

    return {
        "batchItemFailures": fallidos
    }
