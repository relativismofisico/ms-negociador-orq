package com.negociadororq.infrastructure.security;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;

import com.factoring.commons.revocacion.ResultadoRevocacion;
import com.factoring.commons.revocacion.RevocacionResponseWriter;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;

/**
 * S-12: cuerpo del rechazo de {@code RevocacionSesionFilter} con la forma de {@link SecurityErrorResponse} de este
 * servicio ({@code codigo}, {@code mensaje}) más las claves del contrato común del plan ({@code code},
 * {@code message}): 401 {@code SESION_REVOCADA} (corte o token sin {@code uid}, J-18) o 503
 * {@code REVOCACION_SIN_SINCRONIZAR} (escritura sin sincronizar y con Redis caído, J-20). El estado HTTP lo pone el
 * filtro de commons.
 */
public class RevocacionErrorWriter implements RevocacionResponseWriter {

    /** Texto del plan S-12 (§1.3), el mismo de security y registro; por defecto de la propiedad. */
    public static final String MENSAJE_SESION_REVOCADA = "Tu sesión fue cerrada. Vuelve a iniciar sesión.";

    private final ObjectMapper objectMapper;

    private final String mensajeSesionRevocada;

    /**
     * @param objectMapper          serializador
     * @param mensajeSesionRevocada texto del 401 (vacío o nulo: el del plan)
     */
    public RevocacionErrorWriter(final ObjectMapper objectMapper, final String mensajeSesionRevocada) {
        this.objectMapper = objectMapper;
        if (mensajeSesionRevocada == null || mensajeSesionRevocada.isBlank()) {
            this.mensajeSesionRevocada = MENSAJE_SESION_REVOCADA;
        } else {
            this.mensajeSesionRevocada = mensajeSesionRevocada;
        }
    }

    @Override
    public void escribir(final HttpServletRequest request, final HttpServletResponse response,
            final ResultadoRevocacion resultado) throws IOException {
        String mensaje = mensajeSesionRevocada;
        HttpStatus estado = HttpStatus.UNAUTHORIZED;
        if (resultado == ResultadoRevocacion.SIN_SINCRONIZAR) {
            mensaje = MENSAJE_SIN_SINCRONIZAR;
            estado = HttpStatus.SERVICE_UNAVAILABLE;
        }
        final String codigo = RevocacionResponseWriter.codigo(resultado);
        final SecurityErrorResponse cuerpo = SecurityErrorResponse.builder()
                .timestamp(LocalDateTime.now())
                .status(estado.value())
                .error(estado.getReasonPhrase())
                .codigo(codigo)
                .code(codigo)
                .mensaje(mensaje)
                .message(mensaje)
                .path(request.getRequestURI())
                .build();
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        objectMapper.writeValue(response.getWriter(), cuerpo);
    }
}
