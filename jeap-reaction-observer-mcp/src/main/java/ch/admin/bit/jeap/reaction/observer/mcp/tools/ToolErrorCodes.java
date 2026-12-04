package ch.admin.bit.jeap.reaction.observer.mcp.tools;

/**
 * Stable business error codes of the reaction observer MCP tools, returned in the {@code code} of a failed tool call.
 * The generic codes of the jEAP MCP starter ({@code TIMEOUT}, {@code CAPACITY_EXCEEDED}, {@code INTERNAL_ERROR}, ...)
 * can occur in addition.
 */
public final class ToolErrorCodes {

    /** A parameter is missing, blank, too long, malformed or out of range. */
    public static final String INVALID_PARAMETER = "INVALID_PARAMETER";
    /** No reaction was ever identified for this system. */
    public static final String SYSTEM_NOT_FOUND = "SYSTEM_NOT_FOUND";
    /** No reaction was ever identified for this component. */
    public static final String COMPONENT_NOT_FOUND = "COMPONENT_NOT_FOUND";
    /** The graph has no interface with this id, FQN or message type. */
    public static final String INTERFACE_NOT_FOUND = "INTERFACE_NOT_FOUND";
    /** The graph has no reaction with this id. */
    public static final String REACTION_NOT_FOUND = "REACTION_NOT_FOUND";
    /** This instance observes another stage. */
    public static final String STAGE_NOT_SERVED = "STAGE_NOT_SERVED";
    /** The window reaches outside the counts that are kept. */
    public static final String WINDOW_NOT_AVAILABLE = "WINDOW_NOT_AVAILABLE";
    /** The counts could not be read from the database; the call can be retried later. */
    public static final String SOURCE_UNAVAILABLE = "SOURCE_UNAVAILABLE";

    private ToolErrorCodes() {
    }
}
