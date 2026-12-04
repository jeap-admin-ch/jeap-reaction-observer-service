package ch.admin.bit.jeap.reaction.observer.domain;

import ch.admin.bit.jeap.reaction.observer.domain.models.graph.Graph;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * The reaction graph an instance currently answers from, with when it was built and from which day on it holds the
 * reactions.
 *
 * @param graph       the full graph, with every kind of interface node
 * @param refreshedAt when the graph was built, or null before the first refresh
 * @param windowFrom  the first day of the statistics window the graph was built for, or null before the first
 *                    refresh
 */
public record CurrentReactionGraph(Graph graph, Instant refreshedAt, LocalDate windowFrom) {

    public static CurrentReactionGraph empty() {
        return new CurrentReactionGraph(new Graph(List.of(), List.of()), null, null);
    }
}
