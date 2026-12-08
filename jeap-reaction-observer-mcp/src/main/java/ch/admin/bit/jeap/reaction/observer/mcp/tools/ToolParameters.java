package ch.admin.bit.jeap.reaction.observer.mcp.tools;

import ch.admin.bit.jeap.mcp.McpToolException;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

import static ch.admin.bit.jeap.reaction.observer.mcp.tools.ToolErrorCodes.INVALID_PARAMETER;

/**
 * Validation of the tool parameters. Values are trimmed; blank optional values count as absent.
 */
final class ToolParameters {

    /**
     * Bounds every text parameter. The FQN of an interface has no length limit of its own, so this leaves room for
     * long HTTP paths; an interface with an even longer FQN can still be passed by its id.
     */
    static final int MAX_LENGTH = 4096;

    /** Bounds the values of a comma-separated list parameter. */
    static final int MAX_VALUES = 50;

    private ToolParameters() {
    }

    static String required(String parameter, String value) {
        String trimmed = trimToNull(value);
        if (trimmed == null) {
            throw invalid("Parameter '%s' is required and must not be blank.".formatted(parameter));
        }
        return checked(parameter, trimmed);
    }

    static String optional(String parameter, String value) {
        String trimmed = trimToNull(value);
        return trimmed == null ? null : checked(parameter, trimmed);
    }

    /**
     * The values of a comma-separated list parameter, trimmed, without blanks and duplicates, in the order given; null
     * when the parameter is absent or names no value. Lets an agent ask about several components or reactions in one
     * call; a single value is a list of one.
     */
    static List<String> list(String parameter, String value) {
        String text = optional(parameter, value);
        if (text == null) {
            return null;
        }
        List<String> values = Arrays.stream(text.split(",")).map(String::strip).filter(v -> !v.isEmpty())
                .distinct().toList();
        if (values.isEmpty()) {
            // Text without a value is no filter at all; ignoring it would answer for the whole stage
            throw invalid("Parameter '%s' must name at least one value.".formatted(parameter));
        }
        if (values.size() > MAX_VALUES) {
            throw invalid("Parameter '%s' must not name more than %d values.".formatted(parameter, MAX_VALUES));
        }
        return values;
    }

    static long offset(Integer value) {
        if (value == null) {
            return 0;
        }
        if (value < 0) {
            throw invalid("Parameter 'offset' must not be negative.");
        }
        return value;
    }

    static int limit(Integer value, int defaultLimit, int maxLimit) {
        return range("limit", value, defaultLimit, 1, maxLimit);
    }

    static int range(String parameter, Integer value, int defaultValue, int min, int max) {
        if (value == null) {
            return defaultValue;
        }
        if (value < min || value > max) {
            throw invalid("Parameter '%s' must be between %d and %d.".formatted(parameter, min, max));
        }
        return value;
    }

    static boolean flag(Boolean value, boolean defaultValue) {
        return value == null ? defaultValue : value;
    }

    static LocalDate date(String parameter, String value) {
        String text = required(parameter, value);
        try {
            return LocalDate.parse(text);
        } catch (DateTimeParseException e) {
            throw invalid("Parameter '%s' must be a date like 2026-12-01.".formatted(parameter));
        }
    }

    static OffsetDateTime timestamp(String parameter, String value) {
        String text = optional(parameter, value);
        if (text == null) {
            return null;
        }
        try {
            return OffsetDateTime.parse(text);
        } catch (DateTimeParseException e) {
            throw invalid("Parameter '%s' must be a timestamp with offset like 2026-12-01T08:00:00+01:00."
                    .formatted(parameter));
        }
    }

    /** The constant of the enum named by the value, ignoring case; the default when the value is absent. */
    static <E extends Enum<E>> E choice(String parameter, String value, Class<E> type, E defaultValue) {
        String text = optional(parameter, value);
        if (text == null) {
            if (defaultValue == null) {
                throw invalid("Parameter '%s' is required, one of %s.".formatted(parameter, names(type)));
            }
            return defaultValue;
        }
        try {
            return Enum.valueOf(type, text.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw invalid("Parameter '%s' must be one of %s.".formatted(parameter, names(type)));
        }
    }

    static McpToolException invalid(String message) {
        return new McpToolException(INVALID_PARAMETER, message);
    }

    private static String names(Class<? extends Enum<?>> type) {
        return Arrays.stream(type.getEnumConstants()).map(Enum::name).collect(Collectors.joining(", "));
    }

    private static String checked(String parameter, String value) {
        if (value.length() > MAX_LENGTH) {
            throw invalid("Parameter '%s' must not be longer than %d characters.".formatted(parameter, MAX_LENGTH));
        }
        if (value.chars().anyMatch(Character::isISOControl)) {
            throw invalid("Parameter '%s' must not contain control characters.".formatted(parameter));
        }
        return value;
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.strip();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
