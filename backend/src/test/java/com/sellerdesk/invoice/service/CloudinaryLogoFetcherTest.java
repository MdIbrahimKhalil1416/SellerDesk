package com.sellerdesk.invoice.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Logo problems never fail a PDF (docs/modules/INVOICE.md §7): a local HTTP server plays
 * Cloudinary and misbehaves in every way.
 */
class CloudinaryLogoFetcherTest {

    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10, 0, 0, 0, 13};

    private HttpServer server;
    private String prefix;
    private final Map<String, AtomicInteger> hits = new ConcurrentHashMap<>();

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            hits.computeIfAbsent(path.substring(path.lastIndexOf('/') + 1), k -> new AtomicInteger()).incrementAndGet();
            byte[] body;
            int status = 200;
            if (path.endsWith("/ok.png")) {
                body = PNG;
            } else if (path.endsWith("/html.png")) {
                body = "<html>".getBytes(StandardCharsets.UTF_8);
            } else if (path.endsWith("/huge.png")) {
                body = new byte[CloudinaryLogoFetcher.MAX_BYTES + 10];
                System.arraycopy(PNG, 0, body, 0, PNG.length);
            } else if (path.endsWith("/slow.png")) {
                sleep(4_000);
                body = PNG;
            } else {
                status = 404;
                body = new byte[0];
            }
            exchange.sendResponseHeaders(status, body.length == 0 ? -1 : body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        server.start();
        prefix = "http://127.0.0.1:" + server.getAddress().getPort() + "/demo/image/upload/";
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void aGoodLogoIsFetchedOnceAndCached() {
        CloudinaryLogoFetcher fetcher = new CloudinaryLogoFetcher(prefix);
        assertThat(fetcher.fetch(prefix + "v1/shop/ok.webp")).hasValueSatisfying(b -> assertThat(b).startsWith(PNG));
        assertThat(fetcher.fetch(prefix + "v1/shop/ok.webp")).isPresent();
        assertThat(hits.get("ok.png").get()).isOne();
    }

    @Test
    void everyFailureMeansNoLogoAndIsNotRetriedForAWhile() {
        CloudinaryLogoFetcher fetcher = new CloudinaryLogoFetcher(prefix);
        assertThat(fetcher.fetch(prefix + "v1/shop/missing.png")).isEmpty();
        assertThat(fetcher.fetch(prefix + "v1/shop/html.png")).isEmpty();
        assertThat(fetcher.fetch(prefix + "v1/shop/huge.png")).isEmpty();

        // Like a bulk print of many slips: the failed logo is asked for again, but not fetched again.
        for (int i = 0; i < 5; i++) {
            assertThat(fetcher.fetch(prefix + "v1/shop/missing.png")).isEmpty();
        }
        assertThat(hits.get("missing.png").get()).isOne();
    }

    @Test
    void aSlowServerTimesOutAfterThreeSeconds() {
        CloudinaryLogoFetcher fetcher = new CloudinaryLogoFetcher(prefix);
        long start = System.nanoTime();
        assertThat(fetcher.fetch(prefix + "v1/shop/slow.png")).isEmpty();
        assertThat((System.nanoTime() - start) / 1_000_000).isLessThan(3_900);
    }

    @Test
    void anUnreachableServerMeansNoLogo() {
        CloudinaryLogoFetcher fetcher = new CloudinaryLogoFetcher("http://127.0.0.1:1/demo/image/upload/");
        assertThat(fetcher.fetch("http://127.0.0.1:1/demo/image/upload/v1/x.png")).isEmpty();
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
