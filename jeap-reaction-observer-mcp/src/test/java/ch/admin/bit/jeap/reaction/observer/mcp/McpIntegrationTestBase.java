package ch.admin.bit.jeap.reaction.observer.mcp;

import ch.admin.bit.jeap.mcp.test.McpTestClient;
import ch.admin.bit.jeap.mcp.test.McpTestSupportConfiguration;
import ch.admin.bit.jeap.messaging.annotations.JeapMessageConsumerContract;
import ch.admin.bit.jeap.messaging.kafka.test.KafkaIntegrationTestBase;
import ch.admin.bit.jeap.reaction.observer.event.identified.v2.ReactionIdentifiedEvent;
import ch.admin.bit.jeap.reaction.observer.event.observed.ReactionsObservedEvent;
import ch.admin.bit.jeap.reaction.observer.web.ReactionObserverApplication;
import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.client.transport.HttpClientStreamableHttpTransport;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/**
 * Runs the reaction observer with this module over real HTTP, the way an AI client uses it: with the MCP client and
 * the signed tokens of {@code jeap-spring-boot-mcp-starter-test}, against a real PostgreSQL and an embedded Kafka,
 * under a context path.
 * <p>
 * The port is fixed before the context starts because the resource server resolves its JWK set URI - the test JWKS
 * endpoint of the application itself - at startup. Each test class serves on a port of its own, registered with
 * {@link #serveOn}. The container is started once per test JVM and never stopped, because cached contexts outlive
 * any per-class lifecycle.
 */
@JeapMessageConsumerContract(value = ReactionIdentifiedEvent.TypeRef.class,
        appName = "reaction-observer-mcp-test", topic = "reaction-identified")
@JeapMessageConsumerContract(value = ReactionsObservedEvent.TypeRef.class,
        appName = "reaction-observer-mcp-test", topic = "reactions-observed")
@SpringBootTest(classes = ReactionObserverApplication.class, webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT)
@Import(McpTestSupportConfiguration.class)
abstract class McpIntegrationTestBase extends KafkaIntegrationTestBase {

    static final String CONTEXT_PATH = "/reaction-observer";
    static final String MCP_ENDPOINT = CONTEXT_PATH + "/mcp";

    private static final String TOOLS_LIST = """
            {"jsonrpc":"2.0","id":1,"method":"tools/list","params":{}}""";

    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");

    static {
        POSTGRES.start();
    }

    private final HttpClient http = HttpClient.newHttpClient();

    @Value("${local.server.port}")
    private int port;

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
    }

    /** To be called from a {@code @DynamicPropertySource} method of each test class, with a port of its own. */
    static void serveOn(DynamicPropertyRegistry registry, int port) {
        registry.add("server.port", () -> port);
        registry.add("jeap.security.oauth2.resourceserver.authorization-server.jwk-set-uri",
                () -> "http://localhost:" + port + CONTEXT_PATH + "/mcp-test-jwks/jwks.json");
    }

    String serverUrl() {
        return "http://localhost:" + port;
    }

    McpTestClient connect(String bearerToken) {
        return McpTestClient.connect(serverUrl(), MCP_ENDPOINT, bearerToken);
    }

    /** An MCP client sending no token at all, which {@link McpTestClient} cannot do. Close it after use. */
    McpSyncClient connectAnonymously() {
        var transport = HttpClientStreamableHttpTransport.builder(serverUrl()).endpoint(MCP_ENDPOINT).build();
        McpSyncClient client = McpClient.sync(transport)
                .requestTimeout(Duration.ofSeconds(20))
                .initializationTimeout(Duration.ofSeconds(20))
                .build();
        client.initialize();
        return client;
    }

    /** A raw JSON-RPC {@code tools/list}. */
    HttpResponse<String> postMcp(String authorization) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(serverUrl() + MCP_ENDPOINT))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json, text/event-stream")
                .POST(HttpRequest.BodyPublishers.ofString(TOOLS_LIST));
        return send(request, authorization);
    }

    HttpResponse<String> get(String path, String authorization) throws Exception {
        return send(HttpRequest.newBuilder(URI.create(serverUrl() + CONTEXT_PATH + path)).GET(), authorization);
    }

    private HttpResponse<String> send(HttpRequest.Builder request, String authorization) throws Exception {
        if (authorization != null) {
            request.header("Authorization", authorization);
        }
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
}
