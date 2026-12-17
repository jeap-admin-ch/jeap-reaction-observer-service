package ch.admin.bit.jeap.reaction.observer.web;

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

    private static final String DOCUMENT = "/api-docs/reaction-observer-service-ingestion-v1";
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
        schema.put("$ref", "#/components/schemas/ReactionReportV1");
        schema.set("components", document.get("components"));
        reportSchema = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12).getSchema(schema);
    }

    @Test
    void document_describesTheInputOfReportsOnly() {
        assertThat(document.get("info").get("version").asString()).isEqualTo("1.0.0");
        assertThat(document.get("paths").propertyNames()).containsExactly(REPORTS_PATH);

        JsonNode post = document.get("paths").get(REPORTS_PATH).get("post");
        assertThat(post.get("requestBody").get("content").get("application/json").get("schema").get("$ref").asString())
                .isEqualTo("#/components/schemas/ReactionReportV1");
        JsonNode responses = post.get("responses");
        assertThat(responses.propertyNames())
                .containsExactlyInAnyOrder("204", "400", "401", "403", "413", "429", "500", "503");
        assertThat(responses.get("429").get("headers").has(HttpHeaders.RETRY_AFTER)).isTrue();
        assertThat(responses.get("503").get("headers").has(HttpHeaders.RETRY_AFTER)).isTrue();
    }

    @Test
    void documentOfTheApiV1_doesNotDescribeTheInput() throws Exception {
        JsonNode v1 = JSON.readTree(mvc.perform(get("/api-docs/reaction-observer-service-api"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());

        assertThat(v1.get("paths").propertyNames()).noneMatch(path -> path.startsWith("/api/ingestion"));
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
