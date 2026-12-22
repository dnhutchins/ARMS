package edu.virginia.arms.service;

import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import edu.virginia.arms.exception.ConnectorTestException;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.ok;
import static com.github.tomakehurst.wiremock.client.WireMock.stubFor;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@WireMockTest
class ConnectivityProbeTest {

    @Test
    void smtpAcceptsAServerThatGreets() throws Exception {
        try (ServerSocket server = greeting("220 mail.test ESMTP\r\n")) {
            assertThatCode(() -> ConnectivityProbe.smtp("localhost", server.getLocalPort())).doesNotThrowAnyException();
        }
    }

    @Test
    void smtpRefusesAServerThatIsNotSmtp() throws Exception {
        try (ServerSocket server = greeting("HTTP/1.1 400 Bad Request\r\n")) {
            assertThatThrownBy(() -> ConnectivityProbe.smtp("localhost", server.getLocalPort()))
                    .isInstanceOf(ConnectorTestException.class).hasMessageContaining("did not greet");
        }
    }

    @Test
    void aClosedPortIsUnreachable() throws Exception {
        int port;
        try (ServerSocket server = new ServerSocket(0)) {
            port = server.getLocalPort();
        }
        assertThatThrownBy(() -> ConnectivityProbe.smtp("localhost", port))
                .isInstanceOf(ConnectorTestException.class).hasMessageContaining("Could not reach");
        assertThatThrownBy(() -> ConnectivityProbe.endpoint("ldap://localhost:" + port))
                .isInstanceOf(ConnectorTestException.class).hasMessageContaining("Could not reach");
    }

    @Test
    void endpointReadsHostAndPortFromLdapAndJdbcUrls() throws Exception {
        try (ServerSocket server = new ServerSocket(0)) {
            int port = server.getLocalPort();
            assertThatCode(() -> ConnectivityProbe.endpoint("ldap://localhost:" + port + "/dc=test")).doesNotThrowAnyException();
            assertThatCode(() -> ConnectivityProbe.endpoint("jdbc:postgresql://localhost:" + port + "/people")).doesNotThrowAnyException();
        }
        assertThatThrownBy(() -> ConnectivityProbe.endpoint("not a url"))
                .isInstanceOf(ConnectorTestException.class);
        assertThatThrownBy(() -> ConnectivityProbe.endpoint(" "))
                .isInstanceOf(ConnectorTestException.class).hasMessageContaining("No connection URL");
    }

    @Test
    void httpGetNeedsA2xx(WireMockRuntimeInfo wireMock) {
        stubFor(get("/metadata").willReturn(ok("<EntityDescriptor/>")));
        stubFor(get("/missing").willReturn(aResponse().withStatus(404)));

        assertThatCode(() -> ConnectivityProbe.httpGet(wireMock.getHttpBaseUrl() + "/metadata")).doesNotThrowAnyException();
        assertThatThrownBy(() -> ConnectivityProbe.httpGet(wireMock.getHttpBaseUrl() + "/missing"))
                .isInstanceOf(ConnectorTestException.class).hasMessageContaining("HTTP 404");
    }

    /** A server that sends one line to the first client and closes. */
    private static ServerSocket greeting(String line) throws IOException {
        ServerSocket server = new ServerSocket(0);
        Thread thread = new Thread(() -> {
            try (Socket client = server.accept()) {
                client.getOutputStream().write(line.getBytes(StandardCharsets.US_ASCII));
                client.getOutputStream().flush();
            } catch (IOException ignored) {
                // the test closed the server
            }
        });
        thread.setDaemon(true);
        thread.start();
        return server;
    }
}
