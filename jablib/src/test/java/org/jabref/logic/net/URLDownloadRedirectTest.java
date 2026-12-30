package org.jabref.logic.net;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;

import org.jabref.logic.importer.FetcherException;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertThrows;

/// The remote side is a local server, because this tests the redirect handling of [URLDownload] and not a remote API.
class URLDownloadRedirectTest {

    private HttpServer server;

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            exchange.sendResponseHeaders(HttpURLConnection.HTTP_MOVED_TEMP, -1);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void tearDown() {
        server.stop(0);
    }

    @Test
    void redirectWithoutLocationThrowsFetcherException() throws IOException {
        URLDownload download = new URLDownload("http://127.0.0.1:" + server.getAddress().getPort() + "/");
        assertThrows(FetcherException.class, download::openConnection);
    }
}
