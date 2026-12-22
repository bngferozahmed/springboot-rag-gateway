package com.example.gateway;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

/** Misconfiguration must fail closed, never open: a valid user but no app key configured. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "auth.google-client-ids=" + TestJwt.CLIENT_ID,
        "auth.allowed-emails=tester@example.com",
        "auth.app-api-key="})
@Import(TestJwt.DecoderConfig.class)
class MissingAppKeyTests {

    @LocalServerPort
    int port;

    @Test
    void validUserGets503NotAnOpenDoor() {
        WebTestClient.bindToServer().baseUrl("http://localhost:" + port).build()
                .post().uri("/chat").contentType(MediaType.APPLICATION_JSON)
                .headers(h -> h.setBearerAuth(TestJwt.token().build()))
                .bodyValue("{}").exchange().expectStatus().isEqualTo(503);
    }
}
