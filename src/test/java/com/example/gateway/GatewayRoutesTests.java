package com.example.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

/** A fake "chat app" behind the real gateway: checks who gets through and what the app sees. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "auth.google-client-ids=" + TestJwt.CLIENT_ID,
        "auth.allowed-emails=Tester@Example.com, other@example.com",
        "auth.app-api-key=internal-secret"})
@Import(TestJwt.DecoderConfig.class)
class GatewayRoutesTests {

    static HttpServer fakeApp;
    static volatile String seenApiKey;
    static volatile String seenAuthorization;
    static volatile int hits;

    @BeforeAll
    static void startFakeApp() throws IOException {
        fakeApp = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        fakeApp.createContext("/chat", exchange -> {
            hits++;
            seenApiKey = exchange.getRequestHeaders().getFirst("X-API-Key");
            seenAuthorization = exchange.getRequestHeaders().getFirst("Authorization");
            byte[] body = "{\"reply\":\"hi\"}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        // Streams two SSE events 400 ms apart, like tokens arriving from the model.
        fakeApp.createContext("/chat/stream", exchange -> {
            seenApiKey = exchange.getRequestHeaders().getFirst("X-API-Key");
            seenAuthorization = exchange.getRequestHeaders().getFirst("Authorization");
            exchange.getResponseHeaders().add("Content-Type", "text/event-stream");
            exchange.sendResponseHeaders(200, 0); // 0 = chunked, length unknown
            try {
                exchange.getResponseBody().write("data: first\n\n".getBytes(StandardCharsets.UTF_8));
                exchange.getResponseBody().flush();
                Thread.sleep(400);
                exchange.getResponseBody().write("data: second\n\n".getBytes(StandardCharsets.UTF_8));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            exchange.close();
        });
        fakeApp.start();
    }

    @AfterAll
    static void stopFakeApp() {
        fakeApp.stop(0);
    }

    @BeforeEach
    void reset() {
        seenApiKey = null;
        seenAuthorization = null;
        hits = 0;
    }

    @DynamicPropertySource
    static void upstream(DynamicPropertyRegistry registry) {
        registry.add("app.upstream", () -> "http://127.0.0.1:" + fakeApp.getAddress().getPort());
    }

    @LocalServerPort
    int port;

    WebTestClient client() {
        return WebTestClient.bindToServer().baseUrl("http://localhost:" + port).build();
    }

    WebTestClient.RequestBodySpec chat(String bearer) {
        WebTestClient.RequestBodySpec spec = client().post().uri("/chat").contentType(MediaType.APPLICATION_JSON);
        if (bearer != null) {
            spec.headers(h -> h.setBearerAuth(bearer));
        }
        return spec;
    }

    // ---- who gets in -------------------------------------------------------------------------------

    @Test
    void allowListedUserIsForwardedWithTheInternalKeyAndWithoutTheirToken() {
        chat(TestJwt.token().build())
                .header("X-API-Key", "key-forged-by-the-client")
                .bodyValue("{\"message\":\"hello\"}")
                .exchange()
                .expectStatus().isOk()
                .expectBody().jsonPath("$.reply").isEqualTo("hi");

        assertThat(seenApiKey).isEqualTo("internal-secret");
        assertThat(seenAuthorization).isNull();
    }

    @Test
    void emailMatchingIgnoresCase() {
        chat(TestJwt.token().email("TESTER@EXAMPLE.COM").build())
                .bodyValue("{\"message\":\"hello\"}").exchange().expectStatus().isOk();
    }

    @Test
    void noTokenIs401AndNeverReachesTheApp() {
        chat(null).bodyValue("{\"message\":\"hello\"}").exchange().expectStatus().isUnauthorized();
        assertThat(hits).isZero();
    }

    @Test
    void anOldStyleApiKeyAloneIsNotEnough() {
        chat(null).header("X-API-Key", "internal-secret").bodyValue("{}").exchange()
                .expectStatus().isUnauthorized();
        assertThat(hits).isZero();
    }

    @Test
    void garbageTokenIs401() {
        chat("not-a-jwt").bodyValue("{}").exchange().expectStatus().isUnauthorized();
    }

    @Test
    void expiredTokenIs401() {
        chat(TestJwt.token().expiresInSeconds(-3600).build()).bodyValue("{}").exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void tokenForAnotherClientIdIs401() {
        chat(TestJwt.token().audience("someone-elses-app.apps.example.com").build()).bodyValue("{}").exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void tokenFromAnotherIssuerIs401() {
        chat(TestJwt.token().issuer("https://evil.example.com").build()).bodyValue("{}").exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void googleStyleIssuerWithoutSchemeIsAccepted() {
        chat(TestJwt.token().issuer("accounts.google.com").build()).bodyValue("{}").exchange()
                .expectStatus().isOk();
    }

    @Test
    void unverifiedEmailIs401() {
        chat(TestJwt.token().emailVerified(false).build()).bodyValue("{}").exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void tokenSignedWithTheWrongKeyIs401() {
        chat(TestJwt.token().signWith(TestJwt.OTHER_KEY).build()).bodyValue("{}").exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void validGoogleUserWhoIsNotOnTheAllowListIs403() {
        chat(TestJwt.token().email("stranger@example.com").build()).bodyValue("{}").exchange()
                .expectStatus().isForbidden();
        assertThat(hits).isZero();
    }

    // ---- what is reachable -------------------------------------------------------------------------

    @Test
    void healthStaysOpen() {
        client().get().uri("/actuator/health").exchange()
                .expectStatus().isOk()
                .expectBody().jsonPath("$.status").isEqualTo("UP");
    }

    @Test
    void unlistedPathsAreDeniedEvenWithAValidToken() {
        client().get().uri("/anything-else").exchange().expectStatus().isUnauthorized();
        client().get().uri("/anything-else").headers(h -> h.setBearerAuth(TestJwt.token().build())).exchange()
                .expectStatus().isForbidden();
        client().get().uri("/actuator/info").headers(h -> h.setBearerAuth(TestJwt.token().build())).exchange()
                .expectStatus().isForbidden();
    }

    @Test
    void oversizedBodyIsRejectedAtTheGateway() {
        String big = "x".repeat(32 * 1024);
        chat(TestJwt.token().build()).bodyValue("{\"message\":\"" + big + "\"}").exchange()
                .expectStatus().isEqualTo(413);
        assertThat(hits).isZero();
    }

    @Test
    void streamsTokensThroughWithoutBuffering() {
        List<Long> arrivals = new ArrayList<>();
        Flux<String> body = client().post().uri("/chat/stream")
                .headers(h -> h.setBearerAuth(TestJwt.token().build()))
                .accept(MediaType.TEXT_EVENT_STREAM)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"message\":\"hello\"}")
                .exchange()
                .expectStatus().isOk()
                .returnResult(String.class)
                .getResponseBody()
                .doOnNext(x -> arrivals.add(System.nanoTime()));

        StepVerifier.create(body).expectNext("first").expectNext("second").verifyComplete();

        // If the gateway had buffered the whole reply, both events would arrive together.
        long gapMs = (arrivals.get(1) - arrivals.get(0)) / 1_000_000;
        assertThat(gapMs).isGreaterThan(250);
        assertThat(seenApiKey).isEqualTo("internal-secret");
        assertThat(seenAuthorization).isNull();
    }
}
