package cl.recetaya.inventario.integracion;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@Profile("cloud")
@ConditionalOnProperty(
    prefix = "recetaya.integracion.lambda",
    name = "habilitada",
    havingValue = "true"
)
@RequestMapping("/interno/inventario/eventos")
public class ControladorEventosLambda {

    private final ProcesadorEventosInventario procesador;
    private final byte[] secreto;

    public ControladorEventosLambda(
            ProcesadorEventosInventario procesador,
            @Value("${RECETAYA_LAMBDA_SECRETO:}") String secreto) {

        if (secreto == null || secreto.length() < 32) {
            throw new IllegalArgumentException(
                    "Debe configurarse un secreto de integracion Lambda.");
        }

        this.procesador = procesador;
        this.secreto = secreto.getBytes(StandardCharsets.UTF_8);
    }

    @PostMapping(consumes = "application/json")
    public ResponseEntity<Void> procesar(
            @RequestHeader(
                value = "X-RecetaYa-Interno",
                required = false
            ) String credencial,
            @RequestBody String contenido) {

        if (credencial == null || !MessageDigest.isEqual(
                secreto,
                credencial.getBytes(StandardCharsets.UTF_8))) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }

        procesador.procesar(contenido);

        return ResponseEntity.noContent().build();
    }
}
