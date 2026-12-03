package cl.recetaya.recetas;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import cl.recetaya.recetas.entidad.EstadoPublicacionReserva;
import cl.recetaya.recetas.repositorio.RepositorioSolicitudReserva;

import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
    "recetaya.seguridad.jwt.secreto=solo-pruebas-no-usar-en-produccion-0123456789",
    "RECETAYA_SQS_HABILITADA=false"
})
class PruebasPersistenciaRecetasTest {

    private static final String RUTA = "/api/v1/recetas";

    private static final UUID MEDICO = UUID.randomUUID();
    private static final UUID SUCURSAL = UUID.randomUUID();
    private static final UUID MEDICAMENTO = UUID.randomUUID();

    private static final String BASE_DATOS =
            "jdbc:h2:file:./target/recetas-regresion-" + UUID.randomUUID();

    @DynamicPropertySource
    static void configurarBaseDatos(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> BASE_DATOS);
    }

    @Autowired
    MockMvc mvc;

    @Autowired
    ObjectMapper serializador;

    @Autowired
    DataSource dataSource;

    @Autowired
    RepositorioSolicitudReserva repositorioSolicitudes;

    @Test
    void creaRecetaEnBasePersistenteSinConflicto() throws Exception {

        String solicitud = """
                {
                    "paciente": {
                        "documento": "PAC-REGRESION-001",
                        "nombre": "Paciente Regresion"
                    },
                    "sucursalId": "%s",
                    "medicamentos": [
                        {
                            "medicamentoId": "%s",
                            "cantidad": 10
                        }
                    ]
                }
                """.formatted(SUCURSAL, MEDICAMENTO);

        String id;

        try (var conexion = dataSource.getConnection()) {

            var resultado = mvc.perform(post(RUTA)
                    .with(jwt()
                            .jwt(token -> token
                                    .subject(MEDICO.toString())
                                    .claim("roles", List.of("MEDICO")))
                            .authorities(
                                    new SimpleGrantedAuthority("ROLE_MEDICO")))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(solicitud))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.estado")
                            .value("ACEPTADA_PENDIENTE_RESERVA"))
                    .andExpect(jsonPath("$.medicamentos[0].cantidad")
                            .value(10))
                    .andReturn();

            id = serializador.readTree(
                    resultado.getResponse().getContentAsString())
                    .get("id").asText();
        }

        mvc.perform(get(RUTA + "/" + id)
                .with(jwt()
                        .jwt(token -> token
                                .subject(MEDICO.toString())
                                .claim("roles", List.of("MEDICO")))
                        .authorities(
                                new SimpleGrantedAuthority("ROLE_MEDICO"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id))
                .andExpect(jsonPath("$.estado")
                        .value("ACEPTADA_PENDIENTE_RESERVA"))
                .andExpect(jsonPath("$.medicamentos[0].cantidad")
                        .value(10));

        var reserva = repositorioSolicitudes
                .buscarPorRecetaId(UUID.fromString(id))
                .orElseThrow();

        assertEquals(
                EstadoPublicacionReserva.PENDIENTE,
                reserva.getEstadoPublicacion());
    }
}