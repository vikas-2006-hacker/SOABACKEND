package com.klef.soa.sdp;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.reactive.AutoConfigureWebTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cloud.gateway.config.GlobalCorsProperties;
import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.http.HttpMethod;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.test.context.ActiveProfiles;
import reactor.core.publisher.Mono;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "eureka.client.enabled=false",
        "spring.cloud.gateway.discovery.locator.enabled=false",
        "jwt.secret=TestOnlyGatewayJwtSecretKeyNotForProduction2026"
})
@ActiveProfiles("dev")
@AutoConfigureWebTestClient
class GatewayHealthEndpointTest {
    @Autowired WebTestClient webTestClient;
    @Autowired GlobalCorsProperties globalCorsProperties;
    @Autowired RouteLocator routeLocator;

    @Test
    void actuatorHealthIsPublicAndRedacted() {
        webTestClient.get().uri("/actuator/health").exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.status").isEqualTo("UP")
                .jsonPath("$.components").doesNotExist();
    }

    @Test
    void corsConfigurationAllowsLoopbackViteRegistration() {
        var cors = globalCorsProperties.getCorsConfigurations().get("/**");
        org.junit.jupiter.api.Assertions.assertNotNull(cors);
        for (String origin : new String[]{"http://127.0.0.1:5173", "http://localhost:5173"}) {
            org.junit.jupiter.api.Assertions.assertEquals(origin, cors.checkOrigin(origin));
            org.junit.jupiter.api.Assertions.assertTrue(cors.checkHttpMethod(HttpMethod.POST).contains(HttpMethod.POST));
            org.junit.jupiter.api.Assertions.assertNotNull(cors.checkHeaders(java.util.List.of("content-type")));
        }
    }

    @Test
    void unrelatedOriginsRemainBlocked() {
        webTestClient.options().uri("/api/auth/register")
                .header("Origin", "https://untrusted.example")
                .header("Access-Control-Request-Method", "POST")
                .exchange()
                .expectStatus().isForbidden();
    }

    @Test
    void authRouteTargetsStudentServiceForLoginAndRegistration() {
        var authRoute = routeLocator.getRoutes()
                .filter(route -> "auth-route".equals(route.getId()))
                .blockFirst();

        org.junit.jupiter.api.Assertions.assertNotNull(authRoute);
        org.junit.jupiter.api.Assertions.assertEquals("lb://STUDENT-SERVICE", authRoute.getUri().toString());
        for (String path : new String[]{"/api/auth/login", "/api/auth/register"}) {
            var request = MockServerWebExchange.from(MockServerHttpRequest.post(path).build());
            org.junit.jupiter.api.Assertions.assertTrue(
                    Mono.from(authRoute.getPredicate().apply(request)).block(), path);
        }
    }

}
