package ch.admin.bit.jeap.reaction.observer.web.ingestion;

import ch.admin.bit.jeap.reaction.observer.web.HttpIngestionTestBase;
import ch.admin.bit.jeap.reaction.observer.web.ExampleReports;
import com.networknt.schema.Error;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The contract of the HTTP input is the OpenAPI document the service generates from its code. This test holds the
 * document to the example payloads the reporters test with: a report that is valid against the schema is never
 * rejected, and the examples the service rejects are not valid against it either.
 * <p>
 * Swagger is open here, as on an instance that publishes its documentation; with the default status the document
 * is protected.
 */
@TestPropertySource(properties = "jeap.swagger.status=open")
class ReactionReportContractIT extends HttpIngestionTestBase {

    private static final String DOCUMENT = "/api-docs/reaction-observer-service-ingestion-api";
    private static final String REPORT_PATH = REPORTS_PATH + "/{reportId}";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private JsonNode document;
    private Schema reportSchema;

    @BeforeEach
    void fetchTheDocument() throws Exception {
        document = JSON.readTree(mvc.perform(get(DOCUMENT))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        // The schema of the request body, with the components it refers to
        ObjectNode schema = JSON.createObjectNode();
        schema.put("$schema", "https://json-schema.org/draft/2020-12/schema");
        schema.put("$ref", "#/components/schemas/ReactionReport");
        schema.set("components", document.get("components"));
        reportSchema = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12).getSchema(schema);
    }

    @Test
    void document_describesTheIngestionApiOnly() {
        assertThat(document.get("info").get("version").asString()).isEqualTo("1.0.0");
        assertThat(document.get("paths").propertyNames()).containsExactly(REPORT_PATH);
        assertThat(document.get("paths").get(REPORT_PATH).propertyNames()).containsExactly("put");

        JsonNode put = document.get("paths").get(REPORT_PATH).get("put");
        JsonNode reportId = put.get("parameters").get(0);
        assertThat(reportId.get("in").asString()).isEqualTo("path");
        assertThat(reportId.get("schema").get("format").asString()).isEqualTo("uuid");
        assertThat(ExampleReports.newReportId()).matches(reportId.get("schema").get("pattern").asString());
        assertThat("5f0c6c1e-3c2b-4c39-9f43-0b1f1b0b6d1a").doesNotMatch(reportId.get("schema").get("pattern").asString());
        assertThat(document.get("components").get("schemas").get("ReactionReport").get("properties").has("reportId"))
                .isFalse();
        assertThat(put.get("requestBody").get("content").get("application/json").get("schema").get("$ref").asString())
                .isEqualTo("#/components/schemas/ReactionReport");
        JsonNode responses = put.get("responses");
        assertThat(responses.propertyNames())
                .containsExactlyInAnyOrder("204", "400", "401", "403", "409", "413", "429", "500", "503");
        assertThat(responses.get("429").get("headers").has(HttpHeaders.RETRY_AFTER)).isTrue();
        assertThat(responses.get("503").get("headers").has(HttpHeaders.RETRY_AFTER)).isTrue();
    }

    @Test
    void documentOfTheReadApi_doesNotDescribeTheIngestionApi() throws Exception {
        JsonNode readApi = JSON.readTree(mvc.perform(get("/api-docs/reaction-observer-service-api"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());

        assertThat(readApi.get("paths").propertyNames()).noneMatch(path -> path.startsWith(REPORTS_PATH));
        assertThat(readApi.get("components").get("schemas").has("ReactionReport")).isFalse();
    }

    @Test
    void examplesThatAreStored_areValidAgainstTheSchema_andAnswered204() throws Exception {
        List<String> examples = new ArrayList<>(ExampleReports.FULLY_VALID);
        examples.addAll(ExampleReports.PARTLY_SKIPPED);
        for (String example : examples) {
            assertThat(errors(example)).describedAs(example).isEmpty();
            reportExample(example).andExpect(status().isNoContent());
        }
    }

    @Test
    void examplesThatAreRejected_areInvalidAgainstTheSchema_andAnswered400() throws Exception {
        for (String example : ExampleReports.REJECTED) {
            assertThat(errors(example)).describedAs(example).isNotEmpty();
            reportExample(example).andExpect(status().isBadRequest());
        }
    }

    private List<Error> errors(String example) {
        return reportSchema.validate(ExampleReports.tree(example),
                context -> context.executionConfig(config -> config.formatAssertionsEnabled(true)));
    }
}
