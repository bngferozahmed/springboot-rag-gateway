package com.example.gateway;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

/** No client ID and no allow-list configured: even a perfectly valid Google token must be rejected. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "auth.google-client-ids=",
        "auth.allowed-emails=",
        "auth.app-api-key=internal-secret"})
@Import(TestJwt.DecoderConfig.class)
class NothingConfiguredTests {

    @LocalServerPort
    int port;

    @Test
    void everyoneIsRejected() {
        WebTestClient.bindToServer().baseUrl("http://localhost:" + port).build()
                .post().uri("/chat").contentType(MediaType.APPLICATION_JSON)
                .headers(h -> h.setBearerAuth(TestJwt.token().build()))
                .bodyValue("{}").exchange().expectStatus().isUnauthorized();
    }

    @Test
    void healthStillWorksSoMisconfigurationIsVisibleNotACrashLoop() {
        WebTestClient.bindToServer().baseUrl("http://localhost:" + port).build()
                .get().uri("/actuator/health").exchange().expectStatus().isOk();
    }
}
