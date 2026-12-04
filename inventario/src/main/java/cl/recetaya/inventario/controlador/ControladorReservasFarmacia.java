package cl.recetaya.inventario.controlador;

import cl.recetaya.inventario.servicio.ServicioReservas;
import java.util.Map;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.*;

@RestController
@Profile("!prueba")
@RequestMapping("/api/v1/inventario/reservas")
public class ControladorReservasFarmacia {

    private final ServicioReservas servicio;

    public ControladorReservasFarmacia(ServicioReservas servicio) {
        this.servicio = servicio;
    }

    @GetMapping
    public java.util.List<Map<String, Object>> listar() {
        return servicio.listarActivas().stream()
                .map(reserva -> Map.<String, Object>of(
                    "recetaId", reserva.recetaId(),
                    "reservaId", reserva.id(),
                    "sucursalId", reserva.sucursalId(),
                    "estado", reserva.estado(),
                    "medicamentos", reserva.medicamentos()
                ))
                .toList();
    }

    @GetMapping("/{recetaId}")
    public Map<String, Object> consultar(@PathVariable UUID recetaId) {
        var reserva = servicio.consultar(recetaId);

        return Map.of(
            "recetaId", recetaId,
            "reservaId", reserva.id(),
            "sucursalId", reserva.sucursalId(),
            "estado", reserva.estado(),
            "medicamentos", reserva.medicamentos()
        );
    }
}