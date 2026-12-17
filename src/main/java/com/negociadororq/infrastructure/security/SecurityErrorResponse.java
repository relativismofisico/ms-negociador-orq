package com.negociadororq.infrastructure.security;

import java.time.LocalDateTime;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Builder;
import lombok.Getter;

/**
 * Respuesta estándar de error para las capas de seguridad (401 / 403).
 * Autocontenida en el paquete de seguridad para evitar dependencias circulares
 * con la capa de aplicación.
 */
@Getter
@Builder
@JsonInclude(JsonInclude.Include.NON_NULL)
public class SecurityErrorResponse {
    private final LocalDateTime timestamp;
    private final int status;
    private final String error;
    private final String codigo;
    /** S-12: clave común del plan para {@code SESION_REVOCADA} (solo en ese 401 y en su 503; si no, se omite). */
    private final String code;
    private final String mensaje;
    /** S-12: clave común del plan para el texto del 401 de revocación (solo ahí; si no, se omite). */
    private final String message;
    private final String path;
    private final List<String> detalles;
}

