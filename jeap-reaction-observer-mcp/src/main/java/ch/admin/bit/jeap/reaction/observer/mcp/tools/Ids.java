package ch.admin.bit.jeap.reaction.observer.mcp.tools;

import java.util.OptionalLong;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The ids of reactions and interfaces as the tools and the API v2 show them: a prefix for the kind and the number,
 * e.g. {@code R201} and {@code I14}.
 */
final class Ids {

    private static final Pattern REACTION = Pattern.compile("[Rr]?(\\d{1,18})");
    private static final Pattern INTERFACE = Pattern.compile("[Ii](\\d{1,18})");

    private Ids() {
    }

    static String reaction(long id) {
        return "R" + id;
    }

    static String anInterface(long id) {
        return "I" + id;
    }

    /** The number of a reaction id, given as {@code R201} or {@code 201}. */
    static OptionalLong parseReaction(String text) {
        return number(REACTION.matcher(text));
    }

    /** The number of an interface id, given as {@code I14}. */
    static OptionalLong parseInterface(String text) {
        return number(INTERFACE.matcher(text));
    }

    private static OptionalLong number(Matcher matcher) {
        return matcher.matches() ? OptionalLong.of(Long.parseLong(matcher.group(1))) : OptionalLong.empty();
    }
}
