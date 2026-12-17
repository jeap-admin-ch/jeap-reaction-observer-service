package ch.admin.bit.jeap.reaction.observer.domain;

/**
 * Why a part of an entry of a reaction report received over HTTP was not stored, as the metric
 * {@link ReactionObserverMetrics#reportEntriesSkipped} counts it. A fixed set, so that the metric has a bounded
 * number of series.
 * <p>
 * A count of a reaction that is not known is not one of them: it is counted by
 * {@link ReactionObserverMetrics#unknownReactionCountsSkipped}, whatever the input it came by.
 */
public enum ReportEntrySkipReason {

    /** The definition breaks a rule of the contract, e.g. an observation without id or a value that is too long. */
    INVALID_DEFINITION("invalid_definition"),

    /**
     * The entry cannot be stored, e.g. because its reaction id is blank or too long, also together with the component
     * for the unique index on both.
     */
    INVALID_COUNT("invalid_count"),

    /** The count or the reaction model version is outside the range the service stores. */
    VALUE_OUT_OF_RANGE("value_out_of_range");

    private final String tag;

    ReportEntrySkipReason(String tag) {
        this.tag = tag;
    }

    /** The value of the tag {@code reason} of the metric. */
    public String tag() {
        return tag;
    }
}
