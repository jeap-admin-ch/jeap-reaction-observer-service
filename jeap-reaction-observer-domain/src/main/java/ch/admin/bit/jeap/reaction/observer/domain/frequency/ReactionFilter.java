package ch.admin.bit.jeap.reaction.observer.domain.frequency;

import java.util.Collection;
import java.util.List;

/**
 * Which reactions a count query is about. All given criteria must match; a null criterion does not restrict.
 *
 * @param system       the system, matched ignoring case
 * @param component    the component, matched exactly
 * @param reactionIds  the reactions
 * @param interfaceIds interfaces of which a reaction has to have one as its trigger or as one of its actions
 */
public record ReactionFilter(String system, String component, Collection<Long> reactionIds,
                             Collection<Long> interfaceIds) {

    public ReactionFilter {
        reactionIds = reactionIds == null ? null : List.copyOf(reactionIds);
        interfaceIds = interfaceIds == null ? null : List.copyOf(interfaceIds);
    }

    public static ReactionFilter all() {
        return new ReactionFilter(null, null, null, null);
    }
}
