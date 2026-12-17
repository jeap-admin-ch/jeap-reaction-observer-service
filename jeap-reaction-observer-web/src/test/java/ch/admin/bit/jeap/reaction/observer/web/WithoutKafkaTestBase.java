package ch.admin.bit.jeap.reaction.observer.web;

import ch.admin.bit.jeap.reaction.observer.web.service.ScheduledTasksService;
import ch.admin.bit.jeap.security.resource.token.JeapAuthenticationContext;
import ch.admin.bit.jeap.security.test.jws.JwsBuilder;
import ch.admin.bit.jeap.security.test.jws.JwsBuilderFactory;
import ch.admin.bit.jeap.security.test.resource.configuration.JeapOAuth2IntegrationTestResourceConfiguration;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.health.actuate.endpoint.HealthEndpoint;
import org.springframework.boot.health.contributor.Status;
import org.springframework.boot.health.registry.HealthContributorRegistry;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.client.RestClient;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * The service as an instance without Kafka runs it: the Kafka module and jEAP Messaging are on the classpath, as in
 * the service instance, and {@code jeap.reaction.observer.service.kafka.enabled=false} switches them off. Served by a
 * real servlet container and authenticated with real bearer tokens, so that what is under test is what a reporter
 * and a reader see.
 * <p>
 * The subclasses differ in the configuration of jEAP Messaging the instance has: none at all, or a complete one
 * pointing at a broker and a schema registry that do not exist.
 */
@SpringBootTest(classes = ReactionObserverApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "jeap.reaction.observer.service.kafka.enabled=false",
                "spring.autoconfigure.exclude=" +
                "ch.admin.bit.jeap.security.test.resource.configuration.PermitAllWebSecurityConfiguration"})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(JeapOAuth2IntegrationTestResourceConfiguration.class)
@Testcontainers
abstract class WithoutKafkaTestBase {

    private static final String CONTEXT_PATH = "/test";
    private static final String SYSTEM_NAME = "reactionobserver";
    private static final List<String> KAFKA_PACKAGES = List.of(
            "org.apache.kafka.", "org.springframework.kafka.", "io.confluent.",
            "ch.admin.bit.jeap.messaging.", "ch.admin.bit.jeap.reaction.observer.kafka.");

    @Container
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine")
            .withDatabaseName("testdb")
            .withUsername("test")
            .withPassword("test");

    /** Shared by the subclasses and their contexts, so it is not stopped after a class: it ends with the JVM. */
    private static final JwksServer JWKS = JwksServer.start();

    /**
     * The Kafka client threads that were already running before the context of a class started, e.g. those of a
     * cached context of another test class with Kafka in the same JVM.
     */
    private static Set<Thread> threadsBefore;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
        registry.add("spring.application.name", () -> CONTEXT_PATH.substring(1));
        registry.add("jeap.security.oauth2.resourceserver.authorization-server.issuer", () -> JwsBuilder.DEFAULT_ISSUER);
        registry.add("jeap.security.oauth2.resourceserver.authorization-server.jwk-set-uri", JWKS::uri);
        registry.add("jeap.security.oauth2.resourceserver.system-name", () -> SYSTEM_NAME);
    }

    @BeforeAll
    static void recordThreadsBeforeTheContextStarts() {
        threadsBefore = Set.copyOf(Thread.getAllStackTraces().keySet());
    }

    @LocalServerPort
    private int port;
    @Autowired
    private ConfigurableApplicationContext context;
    @Autowired
    private HealthEndpoint healthEndpoint;
    @Autowired
    private HealthContributorRegistry healthContributorRegistry;
    @Autowired
    private ScheduledTasksService scheduledTasksService;
    @Autowired
    private JwsBuilderFactory jwsBuilderFactory;

    private RestClient restClient;

    @BeforeEach
    void setUp() {
        restClient = RestClient.builder().baseUrl("http://localhost:" + port + CONTEXT_PATH).build();
    }

    @Test
    void context_hasNoBeanOfKafkaOrJeapMessaging() {
        List<String> kafkaBeans = Arrays.stream(context.getBeanDefinitionNames())
                .filter(name -> isKafka(context.getBeanFactory().getType(name, false)))
                .toList();

        assertThat(kafkaBeans).isEmpty();
    }

    @Test
    void service_startsNoKafkaClientThread() {
        await().during(Duration.ofSeconds(3)).atMost(Duration.ofSeconds(10))
                .until(() -> kafkaThreads().isEmpty());
    }

    @Test
    void health_isUpWithoutAKafkaComponent() {
        assertThat(healthEndpoint.health().getStatus()).isEqualTo(Status.UP);
        assertThat(healthContributorRegistry.stream())
                .noneMatch(entry -> entry.name().toLowerCase().contains("kafka")
                                    || isKafka(entry.contributor().getClass()));
    }

    @Test
    void report_withoutToken_isUnauthorized() {
        ResponseEntity<String> response = exchange(HttpMethod.PUT,
                HttpIngestionTestBase.reportPath(ExampleReports.newReportId()), null,
                ExampleReports.load(ExampleReports.FULL));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(response.getHeaders().getFirst(HttpHeaders.WWW_AUTHENTICATE)).contains("Bearer");
    }

    /** The error answers carry the trace id of the request, served by a real servlet container with its tracing. */
    @Test
    void errorAnswers_carryTheTraceId() {
        ResponseEntity<String> notFound = exchange(HttpMethod.GET, "/api/does-not-exist",
                bearer(HttpIngestionTestBase.READ_ROLE), null);
        assertThat(notFound.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(notFound.getBody()).containsPattern("\"traceId\":\"[0-9a-f]{32}\"");

        ResponseEntity<String> forbidden = exchange(HttpMethod.PUT,
                HttpIngestionTestBase.reportPath(ExampleReports.newReportId()),
                bearer(HttpIngestionTestBase.READ_ROLE), ExampleReports.load(ExampleReports.FULL));
        assertThat(forbidden.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(forbidden.getBody()).containsPattern("\"traceId\":\"[0-9a-f]{32}\"");
    }

    /**
     * What an instance without Kafka is for: reactions reported over HTTP are aggregated and served by every API.
     * The reports are of yesterday, a day that can be aggregated as a whole.
     */
    @Test
    void reportedReactions_areAggregatedAndServedByTheApis() {
        LocalDate yesterday = LocalDate.now(ZoneOffset.UTC).minusDays(1);
        OffsetDateTime start = yesterday.atTime(12, 0).atOffset(ZoneOffset.UTC);
        for (String example : ExampleReports.FULLY_VALID) {
            if (ExampleReports.ACROSS_MIDNIGHT.equals(example)) {
                continue;
            }
            ResponseEntity<String> response = exchange(HttpMethod.PUT,
                    HttpIngestionTestBase.reportPath(ExampleReports.newReportId()),
                    bearer(HttpIngestionTestBase.REPORT_ROLE),
                    ExampleReports.withTimeframe(example, start, start.plusMinutes(5)));
            assertThat(response.getStatusCode()).describedAs(example).isEqualTo(HttpStatus.NO_CONTENT);
        }

        ResponseEntity<String> aggregation = exchange(HttpMethod.GET, "/api/management/aggregate-data/" + yesterday,
                bearer(HttpIngestionTestBase.WRITE_ROLE), null);
        assertThat(aggregation.getBody()).isEqualTo("Data aggregation completed");
        scheduledTasksService.refreshReactionGraphInternal();

        String read = bearer(HttpIngestionTestBase.READ_ROLE);
        String component = ExampleReports.COMPONENT;
        assertThat(ok("/api/v2/graphs/components/" + component, read)).contains("JmeRosOrderSubmittedEvent");
        assertThat(ok("/api/graphs/components/" + component, read)).contains("JmeRosOrderSubmittedEvent");
        assertThat(ok("/api/v2/graphs/components", read)).contains(component);
        assertThat(ok("/api/graphs/components", read)).contains(component);
        assertThat(ok("/api/components/names", read)).contains(component);
        assertThat(ok("/api/statistics/last-observation-date", read)).contains(component);
    }

    private static boolean isKafka(Class<?> type) {
        return type != null && KAFKA_PACKAGES.stream().anyMatch(type.getName()::startsWith);
    }

    private static List<String> kafkaThreads() {
        return Thread.getAllStackTraces().keySet().stream()
                .filter(Thread::isAlive)
                .filter(thread -> !threadsBefore.contains(thread))
                .map(Thread::getName)
                .filter(name -> name.toLowerCase().contains("kafka") || name.contains("admin-client")
                                || name.contains("-consumer-") || name.contains("-producer-"))
                .toList();
    }

    private String ok(String path, String authorization) {
        ResponseEntity<String> response = exchange(HttpMethod.GET, path, authorization, null);
        assertThat(response.getStatusCode()).describedAs(path).isEqualTo(HttpStatus.OK);
        return Objects.requireNonNull(response.getBody());
    }

    private ResponseEntity<String> exchange(HttpMethod method, String path, String authorization, String json) {
        RestClient.RequestBodySpec request = restClient.method(method).uri(path);
        if (authorization != null) {
            request.header(HttpHeaders.AUTHORIZATION, authorization);
        }
        if (json != null) {
            request.contentType(MediaType.APPLICATION_JSON).body(json);
        }
        return request.exchange((req, response) -> ResponseEntity.status(response.getStatusCode())
                .headers(response.getHeaders())
                .body(new String(response.getBody().readAllBytes(), StandardCharsets.UTF_8)));
    }

    private String bearer(String... userRoles) {
        return "Bearer " + jwsBuilderFactory
                .createValidForFixedLongPeriodBuilder("test-reporter", JeapAuthenticationContext.SYS)
                .withUserRoles(userRoles)
                .build()
                .serialize();
    }
}
