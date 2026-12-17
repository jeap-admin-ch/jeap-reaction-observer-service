package ch.admin.bit.jeap.reaction.observer.web;

import ch.admin.bit.jeap.security.test.jws.JwsBuilderFactory;
import ch.admin.bit.jeap.security.test.jws.TestKeyProvider;
import ch.admin.bit.jeap.security.test.jws.TestKeyProviderConfigurationProperties;
import ch.admin.bit.jeap.security.test.resource.jwks.JwksEndpointMockBase;
import com.nimbusds.jose.jwk.JWKSet;
import com.sun.net.httpserver.HttpServer;
import org.springframework.core.io.DefaultResourceLoader;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

/**
 * A JWKS endpoint on a socket this class holds: the public half of the key {@link JwsBuilderFactory}
 * signs the test tokens with, served on the path the resource server is pointed at.
 */
public record JwksServer(HttpServer server, String uri) {

    public static JwksServer start() {
        try {
            TestKeyProvider keys = new TestKeyProvider(new TestKeyProviderConfigurationProperties(),
                    new DefaultResourceLoader());
            byte[] jwks = new JWKSet(keys.getAuthServerKey().toPublicJWK()).toString(true)
                    .getBytes(StandardCharsets.UTF_8);
            HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            server.createContext(JwksEndpointMockBase.getJwksPath(), exchange -> {
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, jwks.length);
                try (var body = exchange.getResponseBody()) {
                    body.write(jwks);
                }
            });
            server.start();
            String uri = "http://localhost:" + server.getAddress().getPort()
                         + JwksEndpointMockBase.getJwksPath();
            return new JwksServer(server, uri);
        } catch (IOException e) {
            throw new IllegalStateException("Could not start the JWKS endpoint of this test", e);
        }
    }

    public void stop() {
        server.stop(0);
    }
}
