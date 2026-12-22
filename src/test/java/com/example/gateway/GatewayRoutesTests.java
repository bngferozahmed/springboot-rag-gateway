package com.example.gateway;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

/** Starts a tiny fake "chat app" and checks what the gateway forwards, rejects and hides. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class GatewayRoutesTests {

    static HttpServer fakeApp;

    @BeforeAll
    static void startFakeApp() throws IOException {
        fakeApp = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        // Echoes the X-API-Key it received so the test can prove the header is passed through.
        fakeApp.createContext("/chat", exchange -> {
            String key = exchange.getRequestHeaders().getFirst("X-API-Key");
            byte[] body = ("{\"reply\":\"hi\",\"key\":\"" + key + "\"}").getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        // Streams two SSE events 400 ms apart, like tokens arriving from the model.
        fakeApp.createContext("/chat/stream", exchange -> {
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

    @DynamicPropertySource
    static void upstream(DynamicPropertyRegistry registry) {
        registry.add("app.upstream", () -> "http://127.0.0.1:" + fakeApp.getAddress().getPort());
    }

    @LocalServerPort
    int port;

    WebTestClient client() {
        return WebTestClient.bindToServer().baseUrl("http://localhost:" + port).build();
    }

    @Test
    void forwardsChatAndPassesApiKeyHeaderThrough() {
        client().post().uri("/chat")
                .header("X-API-Key", "secret-for-test")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"message\":\"hello\"}")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.reply").isEqualTo("hi")
                .jsonPath("$.key").isEqualTo("secret-for-test");
    }

    @Test
    void unlistedPathsNeverReachTheApp() {
        client().get().uri("/actuator/info").exchange().expectStatus().isNotFound();
        client().get().uri("/anything-else").exchange().expectStatus().isNotFound();
    }

    @Test
    void oversizedBodyIsRejectedAtTheGateway() {
        String big = "x".repeat(32 * 1024);
        client().post().uri("/chat")
                .header("X-API-Key", "k")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"message\":\"" + big + "\"}")
                .exchange()
                .expectStatus().isEqualTo(413);
    }

    @Test
    void streamsTokensThroughWithoutBuffering() {
        List<Long> arrivals = new ArrayList<>();
        Flux<String> body = client().post().uri("/chat/stream")
                .header("X-API-Key", "k")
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
    }

    @Test
    void gatewayOwnHealthIsUp() {
        client().get().uri("/actuator/health").exchange()
                .expectStatus().isOk()
                .expectBody().jsonPath("$.status").isEqualTo("UP");
    }
}
