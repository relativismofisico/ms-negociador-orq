package com.negociadororq.auth;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;

import javax.crypto.SecretKey;
import java.util.Date;

/**
 * Generador de JWT de prueba compatible con JjwtDecoder del microservicio (HS384).
 * Llamado desde karate-config-dev.js y karate-config-qa.js via Java.type().
 */
public final class JwtTestHelper {

    private JwtTestHelper() {}

    public static String generate(String subject, String rol, String base64Secret) {
        return generateConUid(subject, rol, base64Secret, uidSintetico(subject));
    }

    /**
     * S-12 (J-18): todo token de usuario lleva el claim {@code uid}; sin él el servicio responde 401 SESION_REVOCADA.
     * La suite usa un uid sintético estable por subject (900000000 + algo), que nunca tiene un corte.
     */
    public static long uidSintetico(String subject) {
        return 900_000_000L + Math.floorMod(String.valueOf(subject).hashCode(), 99_999_999);
    }

    /** S-12: token de usuario con un {@code uid} dado; {@code null} genera un token sin uid (debe dar 401). */
    public static String generateConUid(String subject, String rol, String base64Secret, Long uid) {
        SecretKey key = Keys.hmacShaKeyFor(Decoders.BASE64.decode(base64Secret));
        var builder = Jwts.builder()
                .subject(subject)
                .claim("rol", rol);
        if (uid != null) {
            builder.claim("uid", uid);
        }
        return builder
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + 3_600_000L))
                .signWith(key, Jwts.SIG.HS384)
                .compact();
    }

    public static String generateExpired(String subject, String rol, String base64Secret) {
        SecretKey key = Keys.hmacShaKeyFor(Decoders.BASE64.decode(base64Secret));
        return Jwts.builder()
                .subject(subject)
                .claim("rol", rol)
                .claim("uid", uidSintetico(subject))
                .issuedAt(new Date(System.currentTimeMillis() - 7_200_000L))
                .expiration(new Date(System.currentTimeMillis() - 1_000L))
                .signWith(key, Jwts.SIG.HS384)
                .compact();
    }
}