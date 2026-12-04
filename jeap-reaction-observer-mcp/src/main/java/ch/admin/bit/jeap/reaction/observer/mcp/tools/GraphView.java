package ch.admin.bit.jeap.reaction.observer.mcp.tools;

import ch.admin.bit.jeap.reaction.observer.domain.CurrentReactionGraph;
import ch.admin.bit.jeap.reaction.observer.domain.GraphNavigator;
import ch.admin.bit.jeap.reaction.observer.domain.ReactionGraphSource;
import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.AtomicReference;

/**
 * The current graph with its navigator, which is built once per refresh of the graph rather than per call.
 */
@Component
class GraphView {

    private final ReactionGraphSource source;
    private final AtomicReference<Indexed> indexed = new AtomicReference<>();

    GraphView(ReactionGraphSource source) {
        this.source = source;
    }

    /** The current graph and its navigator. Read it once per call. */
    Indexed current() {
        CurrentReactionGraph current = source.current();
        Indexed cached = indexed.get();
        if (cached != null && cached.graph() == current) {
            return cached;
        }
        Indexed fresh = new Indexed(current, GraphNavigator.of(current.graph()));
        indexed.set(fresh);
        return fresh;
    }

    record Indexed(CurrentReactionGraph graph, GraphNavigator navigator) {
    }
}
