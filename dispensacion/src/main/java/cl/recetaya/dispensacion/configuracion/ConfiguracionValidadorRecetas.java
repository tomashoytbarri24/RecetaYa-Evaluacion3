package cl.recetaya.dispensacion.configuracion;

import cl.recetaya.dispensacion.integracion.ValidadorRecetas;
import cl.recetaya.dispensacion.integracion.ValidadorRecetasHttp;
import cl.recetaya.dispensacion.integracion.ValidadorRecetasNoDisponible;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import tools.jackson.databind.json.JsonMapper;

@Configuration
public class ConfiguracionValidadorRecetas {

    @Bean
    @ConditionalOnMissingBean(ValidadorRecetas.class)
    ValidadorRecetas validadorRecetasNoDisponible(
            @Value("${RECETAYA_RECETAS_URL:}") String recetas,
            @Value("${RECETAYA_INVENTARIO_URL:}") String inventario,
            JsonMapper json) {

        if (recetas.isBlank() || inventario.isBlank()) {
            return new ValidadorRecetasNoDisponible();
        }

        return new ValidadorRecetasHttp(recetas, inventario, json);
    }
}