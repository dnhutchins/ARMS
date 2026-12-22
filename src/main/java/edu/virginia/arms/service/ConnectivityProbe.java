package edu.virginia.arms.service;

import edu.virginia.arms.exception.ConnectorTestException;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * Reachability checks behind the connector "Test" buttons. They prove that the configured
 * address answers as the right kind of server. They do not log in, so a pass does not prove
 * the credentials.
 */
final class ConnectivityProbe {

    private static final int TIMEOUT_MS = 5000;

    private ConnectivityProbe() {
    }

    /** Connects and expects the SMTP greeting (RFC 5321 "220"). */
    static void smtp(String host, Integer port) {
        require(host, "SMTP host");
        int smtpPort = port != null ? port : 587;
        try (Socket socket = open(host, smtpPort)) {
            if (smtpPort == 465) {
                return; // implicit TLS: the greeting comes after the handshake
            }
            String greeting = new BufferedReader(
                    new InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII)).readLine();
            if (greeting == null || !greeting.startsWith("220")) {
                throw new ConnectorTestException(host + ":" + smtpPort + " did not greet as an SMTP server.");
            }
        } catch (IOException e) {
            throw unreachable(host + ":" + smtpPort, e);
        }
    }

    /** Opens a TCP connection to the host and port of an ldap(s), jdbc or http(s) URL. */
    static void endpoint(String url) {
        require(url, "connection URL");
        // "jdbc:postgresql://host:5432/db" has an opaque outer scheme: look inside it.
        URI uri = parse(url.startsWith("jdbc:") ? url.substring("jdbc:".length()) : url);
        if (uri.getHost() == null) {
            throw new ConnectorTestException("Cannot tell which host to contact from '" + url + "'.");
        }
        int port = uri.getPort() != -1 ? uri.getPort() : defaultPort(uri.getScheme());
        if (port == -1) {
            throw new ConnectorTestException("'" + url + "' names no port and its scheme has no default.");
        }
        try (Socket ignored = open(uri.getHost(), port)) {
            // Connected: that is all this check claims.
        } catch (IOException e) {
            throw unreachable(uri.getHost() + ":" + port, e);
        }
    }

    /** Fetches an http(s) URL and expects a 2xx answer. */
    static void httpGet(String url) {
        require(url, "URL");
        URI uri = parse(url);
        try {
            HttpResponse<Void> response = HttpClient.newBuilder()
                    .connectTimeout(Duration.ofMillis(TIMEOUT_MS))
                    .followRedirects(HttpClient.Redirect.NORMAL)
                    .build()
                    .send(HttpRequest.newBuilder(uri).timeout(Duration.ofMillis(TIMEOUT_MS)).GET().build(),
                            HttpResponse.BodyHandlers.discarding());
            if (response.statusCode() / 100 != 2) {
                throw new ConnectorTestException(url + " answered HTTP " + response.statusCode() + ".");
            }
        } catch (IOException | IllegalArgumentException e) {
            throw unreachable(url, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw unreachable(url, e);
        }
    }

    private static Socket open(String host, int port) throws IOException {
        Socket socket = new Socket();
        socket.connect(new InetSocketAddress(host, port), TIMEOUT_MS);
        socket.setSoTimeout(TIMEOUT_MS);
        return socket;
    }

    private static URI parse(String url) {
        try {
            return URI.create(url.trim());
        } catch (IllegalArgumentException e) {
            throw new ConnectorTestException("'" + url + "' is not a valid URL.");
        }
    }

    private static int defaultPort(String scheme) {
        if (scheme == null) {
            return -1;
        }
        return switch (scheme.toLowerCase()) {
            case "ldap" -> 389;
            case "ldaps" -> 636;
            case "http" -> 80;
            case "https" -> 443;
            case "postgresql" -> 5432;
            case "mysql", "mariadb" -> 3306;
            default -> -1;
        };
    }

    private static void require(String value, String what) {
        if (value == null || value.isBlank()) {
            throw new ConnectorTestException("No " + what + " is configured.");
        }
    }

    private static ConnectorTestException unreachable(String target, Exception e) {
        String reason = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
        return new ConnectorTestException("Could not reach " + target + ": " + reason);
    }
}
