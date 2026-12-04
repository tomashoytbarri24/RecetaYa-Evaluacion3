package cl.recetaya.inventario.integracion;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.SendMessageRequest;
import tools.jackson.databind.json.JsonMapper;

@Component
@ConditionalOnProperty(prefix = "recetaya.integracion.sqs", name = "habilitada", havingValue = "true")
public class PublicadorSqs {

    private static final Logger REGISTRO = LoggerFactory.getLogger(PublicadorSqs.class);

    private final SqsClient cliente;
    private final ServicioBandejaSalida bandeja;
    private final String colaRecetas;
    private final String colaDispensacion;
    private final JsonMapper json = JsonMapper.builder().build();

    public PublicadorSqs(
            SqsClient cliente,
            ServicioBandejaSalida bandeja,
            @Value("${recetaya.integracion.sqs.resultados}")
            String colaRecetas,
            @Value("${RECETAYA_SQS_RESULTADOS_DISPENSACION:${recetaya.integracion.sqs.resultados}}")
            String colaDispensacion) {

        if (colaRecetas == null || colaRecetas.isBlank()
                || colaDispensacion == null || colaDispensacion.isBlank()) {
            throw new IllegalArgumentException(
                    "Deben configurarse las colas SQS de resultados.");
        }

        this.cliente = cliente;
        this.bandeja = bandeja;
        this.colaRecetas = colaRecetas;
        this.colaDispensacion = colaDispensacion;
    }

    @Scheduled(fixedDelay = 1000)
    public void publicar() {
        for (MensajePendiente mensaje : bandeja.pendientes()) {
            try {
                String operacion = json.readTree(mensaje.contenido())
                        .path("tipoOperacion").asText();

                String colaDestino = switch (operacion) {
                    case "RESERVAR", "LIBERAR" -> colaRecetas;
                    case "CONSUMIR" -> colaDispensacion;
                    default -> throw new IllegalArgumentException(
                            "Operacion de inventario desconocida.");
                };

                SendMessageRequest.Builder solicitud =
                        SendMessageRequest.builder()
                                .queueUrl(colaDestino)
                                .messageBody(mensaje.contenido());

                if (colaDestino.endsWith(".fifo")) {
                    solicitud.messageGroupId("inventario")
                            .messageDeduplicationId(mensaje.id().toString());
                }

                cliente.sendMessage(solicitud.build());
                bandeja.marcarPublicado(mensaje.id());

                REGISTRO.info(
                        "Resultado SQS publicado: {} - {}",
                        operacion, mensaje.id());

            } catch (RuntimeException excepcion) {
                bandeja.registrarFallo(mensaje.id());

                REGISTRO.warn(
                        "Fallo la publicacion SQS del resultado {}.",
                        mensaje.id());
            }
        }
    }
}
