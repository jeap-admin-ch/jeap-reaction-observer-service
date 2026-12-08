package ch.admin.bit.jeap.reaction.observer.mcp.tools;

import ch.admin.bit.jeap.mcp.McpToolException;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.LocalDate;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ToolParametersTest {

    @Test
    void blankOptionalValuesAreAbsent() {
        assertThat(ToolParameters.optional("system", "  ")).isNull();
        assertThat(ToolParameters.optional("system", " orders ")).isEqualTo("orders");
    }

    @Test
    void listsAreCommaSeparatedTrimmedAndWithoutDuplicates() {
        assertThat(ToolParameters.list("component", " a-service, b-service ,,a-service "))
                .containsExactly("a-service", "b-service");
        assertThat(ToolParameters.list("component", "a-service")).containsExactly("a-service");
        assertInvalid(() -> ToolParameters.list("component", " , "));
        assertThat(ToolParameters.list("component", null)).isNull();
        String tooMany = IntStream.rangeClosed(0, ToolParameters.MAX_VALUES).mapToObj(i -> "c" + i)
                .collect(Collectors.joining(","));
        assertInvalid(() -> ToolParameters.list("component", tooMany));
    }

    @Test
    void rejectsInvalidValues() {
        assertInvalid(() -> ToolParameters.required("stage", " "));
        assertInvalid(() -> ToolParameters.optional("system", "a\nb"));
        assertInvalid(() -> ToolParameters.optional("system", "x".repeat(ToolParameters.MAX_LENGTH + 1)));
        assertInvalid(() -> ToolParameters.limit(0, 10, 100));
        assertInvalid(() -> ToolParameters.offset(-1));
        assertInvalid(() -> ToolParameters.date("from", "01.12.2026"));
        assertInvalid(() -> ToolParameters.timestamp("from", "2026-12-01T08:00:00"));
        assertInvalid(() -> ToolParameters.choice("aggregation", null, CountQueries.Aggregation.class, null));
        assertInvalid(() -> ToolParameters.choice("aggregation", "avg", CountQueries.Aggregation.class, null));
        assertInvalid(() -> ReactionCountMcpTools.bucket("10m"));
    }

    @Test
    void parsesValues() {
        assertThat(ToolParameters.limit(null, 10, 100)).isEqualTo(10);
        assertThat(ToolParameters.date("from", "2026-12-01")).isEqualTo(LocalDate.of(2026, 12, 1));
        assertThat(ToolParameters.choice("aggregation", "median", CountQueries.Aggregation.class, null))
                .isEqualTo(CountQueries.Aggregation.MEDIAN);
        assertThat(ReactionCountMcpTools.bucket(null)).isEqualTo(Duration.ofMinutes(15));
        assertThat(ReactionCountMcpTools.bucket("1H")).isEqualTo(Duration.ofHours(1));
    }

    @Test
    void ids() {
        assertThat(Ids.parseReaction("R201")).hasValue(201);
        assertThat(Ids.parseReaction("201")).hasValue(201);
        assertThat(Ids.parseReaction("I201")).isEmpty();
        assertThat(Ids.parseInterface("i14")).hasValue(14);
        assertThat(Ids.parseInterface("14")).isEmpty();
    }

    @Test
    void stage() {
        McpStage stage = new McpStage(" prod ");
        assertThat(stage.name()).isEqualTo("PROD");
        stage.check("Prod");
        assertThatThrownBy(() -> stage.check("REF")).isInstanceOfSatisfying(McpToolException.class,
                e -> assertThat(e.getCode()).isEqualTo(ToolErrorCodes.STAGE_NOT_SERVED));
    }

    private static void assertInvalid(Runnable call) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(McpToolException.class,
                e -> assertThat(e.getCode()).isEqualTo(ToolErrorCodes.INVALID_PARAMETER));
    }
}
