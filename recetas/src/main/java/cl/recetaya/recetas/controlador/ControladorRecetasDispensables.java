package cl.recetaya.recetas.controlador;

import cl.recetaya.recetas.entidad.EstadoReceta;
import cl.recetaya.recetas.repositorio.RepositorioReceta;
import cl.recetaya.recetas.excepcion.ConflictoRecetaException;
import cl.recetaya.recetas.excepcion.RecursoNoEncontradoException;
import java.util.Map;
import java.util.UUID;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/recetas")
public class ControladorRecetasDispensables {

    private final RepositorioReceta repositorio;

    public ControladorRecetasDispensables(RepositorioReceta repositorio) {
        this.repositorio = repositorio;
    }

    @GetMapping("/{id}/dispensable")
    @Transactional(readOnly = true)
    public Map<String, Object> consultar(@PathVariable UUID id) {
        var receta = repositorio.findById(id)
            .orElseThrow(() -> new RecursoNoEncontradoException(
                "No existe la receta solicitada."));

        if (receta.getEstado() != EstadoReceta.RESERVADA) {
            throw new ConflictoRecetaException(
                "La receta no se encuentra reservada.");
        }

        return Map.of(
            "recetaId", receta.getId(),
            "sucursalId", receta.getSucursalId(),
            "estado", receta.getEstado(),
            "medicamentos", receta.getDetalles().stream()
                .map(d -> Map.of(
                    "medicamentoId", d.getMedicamentoId(),
                    "cantidad", d.getCantidad()
                )).toList()
        );
    }
}