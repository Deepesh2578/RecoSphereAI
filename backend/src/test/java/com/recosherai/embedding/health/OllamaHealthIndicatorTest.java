package com.recosherai.embedding.health;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.InetSocketAddress;
import java.time.Duration;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.health.contributor.Status;

import com.recosherai.embedding.config.EmbeddingProperties;
import com.sun.net.httpserver.HttpServer;

class OllamaHealthIndicatorTest {

    private HttpServer server;

    @AfterEach
    void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void reportsUpWhenTheVersionEndpointAnswers() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/version", exchange -> {
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
        });
        server.start();

        OllamaHealthIndicator indicator = new OllamaHealthIndicator(
                properties(server.getAddress().getPort(), Duration.ofMillis(500)));
        assertEquals(Status.UP, indicator.health().getStatus());
    }

    @Test
    void reportsDownWhenOllamaIsUnreachable() {
        OllamaHealthIndicator indicator = new OllamaHealthIndicator(
                properties(1, Duration.ofMillis(200)));
        assertEquals(Status.DOWN, indicator.health().getStatus());
    }

    @Test
    void reportsDownWithoutBlockingBeyondTheConfiguredTimeout() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/version", exchange -> {
            try {
                Thread.sleep(1500);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            }
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
        });
        server.start();

        OllamaHealthIndicator indicator = new OllamaHealthIndicator(
                properties(server.getAddress().getPort(), Duration.ofMillis(200)));
        long started = System.nanoTime();
        Status status = indicator.health().getStatus();
        long elapsedMs = (System.nanoTime() - started) / 1_000_000;

        assertEquals(Status.DOWN, status);
        assertTrue(elapsedMs < 1200,
                "health check must respect its timeout, took " + elapsedMs + " ms");
    }

    private static EmbeddingProperties properties(int port, Duration timeout) {
        return new EmbeddingProperties(
                "nomic-embed-text",
                "v1.5",
                768,
                "http://127.0.0.1:" + port,
                timeout,
                timeout,
                6000,
                8,
                16,
                0,
                20);
    }
}
