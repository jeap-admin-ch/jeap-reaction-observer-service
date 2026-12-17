package ch.admin.bit.jeap.reaction.observer.web;

import ch.admin.bit.jeap.security.resource.token.JeapAuthenticationToken;
import ch.admin.bit.jeap.security.test.resource.JeapAuthenticationTestTokenBuilder;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * The service with the HTTP input only, as an instance without Kafka runs it: the Kafka input is disabled, and no
 * broker, schema registry or jEAP Messaging configuration is there. The Kafka module is on the classpath of the
 * tests, as it is in the service instance, so the tests also show that the property switches it off.
 */
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK, properties = {
        "jeap.reaction.observer.service.kafka.enabled=false",
        "jeap.reaction.observer.service.ingestion.max-report-size=64KB",
        "jeap.reaction.observer.service.ingestion.max-concurrent-reports=2",
        "jeap.reaction.observer.service.ingestion.retry-after=3s",
        // The test starter's permit-all chain would otherwise take every request ahead of the API's own chain.
        "spring.autoconfigure.exclude=ch.admin.bit.jeap.security.test.resource.configuration.PermitAllWebSecurityConfiguration"})
@AutoConfigureMockMvc
@Testcontainers
public abstract class HttpIngestionTestBase {

    public static final String REPORTS_PATH = "/ingestion-api/reaction-reports";
    public static final String REPORT_ROLE = "reactionobserver_@reactions_#report";
    public static final String READ_ROLE = "reactionobserver_@reactions_#read";
    public static final String WRITE_ROLE = "reactionobserver_@reactions_#write";

    @Container
    private static final PostgreSQLContainer postgresContainer = new PostgreSQLContainer("postgres:17-alpine")
            .withDatabaseName("testdb")
            .withUsername("test")
            .withPassword("test");

    @Autowired
    protected MockMvc mvc;
    @Autowired
    protected JdbcTemplate jdbcTemplate;
    @Autowired
    private Flyway flyway;

    @DynamicPropertySource
    static void registerPgProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgresContainer::getJdbcUrl);
        registry.add("spring.datasource.username", postgresContainer::getUsername);
        registry.add("spring.datasource.password", postgresContainer::getPassword);
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
    }

    @BeforeEach
    void resetDatabase() {
        flyway.clean();
        flyway.migrate();
    }

    public static String reportPath(String reportId) {
        return REPORTS_PATH + "/" + reportId;
    }

    /** Reports under a new report id. */
    protected ResultActions report(String json, String... roles) throws Exception {
        return reportWithId(ExampleReports.newReportId(), json, roles);
    }

    protected ResultActions reportWithId(String reportId, String json, String... roles) throws Exception {
        return mvc.perform(put(reportPath(reportId))
                .contentType(MediaType.APPLICATION_JSON)
                .content(json)
                .with(authentication(token(roles))));
    }

    /** Reports the example under its report id: a second call is a repetition. */
    protected ResultActions reportExample(String example) throws Exception {
        return reportWithId(ExampleReports.reportId(example), ExampleReports.load(example), REPORT_ROLE);
    }

    protected static JeapAuthenticationToken token(String... roles) {
        return JeapAuthenticationTestTokenBuilder.create().withUserRoles(roles).build();
    }

    protected int count(String sql, Object... args) {
        Integer count = jdbcTemplate.queryForObject(sql, Integer.class, args);
        return count == null ? 0 : count;
    }

    protected int reactions() {
        return count("select count(*) from reaction");
    }

    protected int reactionsWithId(String reactionId) {
        return count("select count(*) from reaction where reaction_id = ?", reactionId);
    }

    protected int countRowsOfReport(String reportId) {
        return count("select count(*) from observed_reaction where idempotence_id = ?", "http_" + reportId);
    }

    protected int countedOfReport(String reportId) {
        return count("select coalesce(sum(count), 0) from observed_reaction where idempotence_id = ?", "http_" + reportId);
    }
}
