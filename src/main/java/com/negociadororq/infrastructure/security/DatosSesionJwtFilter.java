package com.negociadororq.infrastructure.security;

import java.io.IOException;
import java.time.Instant;

import com.factoring.commons.revocacion.RevocacionConstantes;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * S-12: deja en la petición el {@code iat} y el {@code uid} del JWT de usuario ya validado por {@link JjwtDecoder}
 * (va justo después de {@code BearerTokenAuthenticationFilter}), para que {@code RevocacionSesionFilter} de
 * ms-commons-util aplique el corte. Todo JWT que acepta este servicio es de usuario (el decoder exige que su
 * {@code sub} exista en {@code user}); las cuentas de servicio entran por Basic y no llevan estos atributos.
 */
public class DatosSesionJwtFilter extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(final HttpServletRequest request, final HttpServletResponse response,
            final FilterChain filterChain) throws ServletException, IOException {
        final Authentication autenticacion = SecurityContextHolder.getContext().getAuthentication();
        if (autenticacion instanceof JwtAuthenticationToken jwtToken) {
            exportar(request, jwtToken.getToken());
        }
        filterChain.doFilter(request, response);
    }

    /**
     * @param request petición
     * @param jwt     token validado
     */
    static void exportar(final HttpServletRequest request, final Jwt jwt) {
        final Instant emitido = jwt.getIssuedAt();
        if (emitido != null) {
            request.setAttribute(RevocacionConstantes.ATRIBUTO_IAT, emitido.getEpochSecond());
        }
        if (jwt.getClaims().get(RevocacionConstantes.CLAIM_UID) instanceof Number uid) {
            request.setAttribute(RevocacionConstantes.ATRIBUTO_UID, uid.longValue());
        }
    }
}
