package ch.admin.bit.jeap.reaction.observer.web;


import ch.admin.bit.jeap.reaction.observer.domain.CurrentReactionGraph;
import ch.admin.bit.jeap.reaction.observer.domain.ReactionGraphSource;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.Graph;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * The graph this instance answers from, and the fingerprints of its subgraphs.
 * <p>
 * <b>Per JVM, not shared.</b> Every instance refreshes its own - see
 * {@code ScheduledTasksService#scheduledRefreshReactionGraph}, which is deliberately not locked.
 */
@Component
@RequiredArgsConstructor
public class GraphHolder implements ReactionGraphSource {

    private final GraphSnapshotFactory snapshotFactory;

    /**
     * Volatile because it is written by the scheduler's thread and read by every request thread. The snapshot
     * itself is immutable, so a reader sees one whole graph or the previous one, never a mixture.
     * <p>
     * Built from an empty graph rather than left as {@link GraphSnapshot#empty()}, so that the indexes an
     * instance serves before its first refresh are real - empty - payloads rather than nothing.
     */
    private volatile GraphSnapshot snapshot;

    @PostConstruct
    void init() {
        this.snapshot = snapshotFactory.of(new Graph(List.of(), List.of()));
    }

    /** The graph the API v1 serves, with message nodes only - see {@link GraphSnapshot#graph()}. */
    public Graph getGraph() {
        return snapshot.graph();
    }

    /** The internal model, with every kind of interface node - see {@link GraphSnapshot#fullGraph()}. */
    public Graph getFullGraph() {
        return snapshot.fullGraph();
    }

    /**
     * The graph with when it was built and the first day of its window, for the readers besides the REST API.
     * Replaced together with the snapshot, as one object of its own, so a reader sees one graph.
     */
    private volatile CurrentReactionGraph current = CurrentReactionGraph.empty();

    /** Replaces the graph, and with it every fingerprint derived from it. */
    public void setGraph(Graph graph) {
        setGraph(graph, null);
    }

    /**
     * Replaces the graph built for the statistics window starting on {@code windowFrom}, and with it every
     * fingerprint derived from it.
     */
    public void setGraph(Graph graph, LocalDate windowFrom) {
        this.snapshot = snapshotFactory.of(graph);
        this.current = new CurrentReactionGraph(snapshot.fullGraph(), Instant.now(), windowFrom);
    }

    @Override
    public CurrentReactionGraph current() {
        return current;
    }

    public GraphSnapshot getSnapshot() {
        return snapshot;
    }
}
