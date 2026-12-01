package ch.admin.bit.jeap.reaction.observer.domain;

import ch.admin.bit.jeap.reaction.observer.domain.models.Reaction;
import ch.admin.bit.jeap.reaction.observer.domain.models.RegisteredReaction;

import java.util.List;
import java.util.Optional;

public interface ReactionRepository {

    /**
     * Saves an identified reaction to the repository (idempotent operation). A reaction that is already known keeps
     * its structure and identification timestamp, only its reaction model version is replaced by the reported one.
     * <p>
     * When a reaction is identified for the first time concurrently, one caller creates it and the others fail when
     * their transaction commits. Repeating a failed call finds the reaction.
     */
    void save(Reaction reaction);

    /**
     * The identified reaction as it is stored, with the reaction model version of its last identification. The
     * graph is not built from it but from {@link #findAllRegistered()}.
     */
    Optional<Reaction> findByComponentAndReactionId(String component, String reactionId);

    /**
     * Every registered reaction with its trigger and its actions, whether or not it was reported lately: what the
     * graph is built from.
     */
    List<RegisteredReaction> findAllRegistered();
}
