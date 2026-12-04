package cl.recetaya.dispensacion.integracion;

import cl.recetaya.dispensacion.excepcion.ConflictoDispensacionException;
import cl.recetaya.dispensacion.excepcion.IntegracionNoDisponibleException;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.io.IOException;
import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import tools.jackson.databind.json.JsonMapper;
import tools.jackson.core.JacksonException;

public class ValidadorRecetasHttp implements ValidadorRecetas {

    private final String recetasUrl;
    private final String inventarioUrl;
    private final JsonMapper json;

    private final HttpClient cliente = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(5))
        .build();

    public ValidadorRecetasHttp(
            String recetasUrl,
            String inventarioUrl,
            JsonMapper json) {
        this.recetasUrl = recetasUrl.replaceAll("/+$", "");
        this.inventarioUrl = inventarioUrl.replaceAll("/+$", "");
        this.json = json;
    }

    public record ResumenReceta(
        UUID recetaId,
        UUID sucursalId,
        String estado,
        List<DetalleRecetaValidada> medicamentos
    ) {}

    @Override
    public RecetaDispensable consultarRecetaDispensable(UUID recetaId) {

        var autenticacion =
            SecurityContextHolder.getContext().getAuthentication();

        if (!(autenticacion instanceof JwtAuthenticationToken jwt)) {
            throw new AccessDeniedException("Se requiere autenticacion JWT.");
        }

        String token = jwt.getToken().getTokenValue();

        ResumenReceta receta = consultar(
            recetasUrl + "/api/v1/recetas/" + recetaId + "/dispensable",
            token,
            ResumenReceta.class
        );

        RecetaDispensable reserva = consultar(
            inventarioUrl + "/api/v1/inventario/reservas/" + recetaId,
            token,
            RecetaDispensable.class
        );

        if (receta == null || reserva == null
                || !recetaId.equals(receta.recetaId())
                || !recetaId.equals(reserva.recetaId())
                || reserva.reservaId() == null
                || receta.sucursalId() == null
                || !receta.sucursalId().equals(reserva.sucursalId())
                || !"RESERVADA".equals(receta.estado())
                || !"RESERVADA".equals(reserva.estado())
                || receta.medicamentos() == null
                || reserva.medicamentos() == null
                || !new HashSet<>(receta.medicamentos())
                    .equals(new HashSet<>(reserva.medicamentos()))) {

            throw new ConflictoDispensacionException(
                "La receta y la reserva activa no coinciden.");
        }

        return reserva;
    }

    private <T> T consultar(String url, String token, Class<T> tipo) {

        try {
            HttpRequest solicitud = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(10))
                .header("Authorization", "Bearer " + token)
                .header("Accept", "application/json")
                .GET()
                .build();

            var respuesta = cliente.send(
                solicitud, HttpResponse.BodyHandlers.ofString());

            int estado = respuesta.statusCode();

            if (estado == 401 || estado == 403) {
                throw new AccessDeniedException(
                    "Consulta de receta o reserva no autorizada.");
            }

            if (estado == 404 || estado == 409) {
                throw new ConflictoDispensacionException(
                    "No existe una receta con reserva activa.");
            }

            if (estado != 200) {
                throw new IntegracionNoDisponibleException(
                    "Servicio de validacion temporalmente no disponible.");
            }

            return json.readValue(respuesta.body(), tipo);

        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new IntegracionNoDisponibleException(
                "Consulta de validacion interrumpida.");
        } catch (JacksonException error) {
            throw new IntegracionNoDisponibleException(
                "Respuesta de validacion no valida.");
        } catch (IOException error) {
            throw new IntegracionNoDisponibleException(
                "No se pudo consultar la receta o su reserva.");
        }
    }
}