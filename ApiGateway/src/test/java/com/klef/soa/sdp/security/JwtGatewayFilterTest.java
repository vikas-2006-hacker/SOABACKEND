package com.klef.soa.sdp.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.crypto.SecretKey;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.test.util.ReflectionTestUtils;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import reactor.core.publisher.Mono;

class JwtGatewayFilterTest {
    private static final String SECRET = "gateway-test-signing-secret-with-more-than-32-bytes";

    @Test
    void publicLoginAndRegistrationPassWithoutJwtAndIgnoreStaleJwt() {
        JwtGatewayFilter filter = new JwtGatewayFilter();

        for (String path : new String[]{"/api/auth/login", "/api/auth/register"}) {
            for (String authorization : new String[]{null, "Bearer stale-invalid-token"}) {
                MockServerHttpRequest.BaseBuilder<?> request = MockServerHttpRequest.post(path);
                if (authorization != null) request.header(HttpHeaders.AUTHORIZATION, authorization);
                MockServerWebExchange exchange = MockServerWebExchange.from(request.build());
                AtomicBoolean forwarded = new AtomicBoolean();

                filter.filter(exchange, ignored -> {
                    forwarded.set(true);
                    return Mono.empty();
                }).block();

                assertTrue(forwarded.get(), path);
                assertEquals(null, exchange.getResponse().getStatusCode(), path);
            }
        }
    }

    @Test
    void optionsPreflightPassesWithoutJwt() {
        JwtGatewayFilter filter = new JwtGatewayFilter();
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.options("/api/auth/register")
                        .header("Origin", "http://127.0.0.1:5173")
                        .header("Access-Control-Request-Method", "POST")
                        .build());
        AtomicBoolean forwarded = new AtomicBoolean();

        filter.filter(exchange, ignored -> {
            forwarded.set(true);
            return Mono.empty();
        }).block();

        assertTrue(forwarded.get());
        assertEquals(null, exchange.getResponse().getStatusCode());
    }

    @Test
    void protectedPathRejectsMissingJwt() {
        JwtGatewayFilter filter = new JwtGatewayFilter();
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/students").build());
        AtomicBoolean forwarded = new AtomicBoolean();

        filter.filter(exchange, ignored -> {
            forwarded.set(true);
            return Mono.empty();
        }).block();

        assertFalse(forwarded.get());
        assertEquals(HttpStatus.UNAUTHORIZED, exchange.getResponse().getStatusCode());
    }

    @Test
    void protectedPathAcceptsValidJwt() {
        JwtGatewayFilter filter = new JwtGatewayFilter();
        ReflectionTestUtils.setField(filter, "secret", SECRET);
        SecretKey key = Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8));
        Instant now = Instant.now();
        String token = Jwts.builder().subject("admin@example.test").claim("role", "ADMIN")
                .issuedAt(Date.from(now)).expiration(Date.from(now.plusSeconds(300)))
                .signWith(key).compact();
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/students")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token).build());
        AtomicBoolean forwarded = new AtomicBoolean();

        filter.filter(exchange, ignored -> {
            forwarded.set(true);
            return Mono.empty();
        }).block();

        assertTrue(forwarded.get());
        assertEquals(null, exchange.getResponse().getStatusCode());
    }

    @Test
    void registrationLikePrefixDoesNotBecomePublic() {
        JwtGatewayFilter filter = new JwtGatewayFilter();
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.post("/api/auth/register/extra").build());
        AtomicBoolean forwarded = new AtomicBoolean();

        filter.filter(exchange, ignored -> {
            forwarded.set(true);
            return Mono.empty();
        }).block();

        assertFalse(forwarded.get());
        assertEquals(HttpStatus.UNAUTHORIZED, exchange.getResponse().getStatusCode());
    }
}
