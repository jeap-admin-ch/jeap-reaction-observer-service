package ch.admin.bit.jeap.reaction.observer.web.ingestion;

import ch.admin.bit.jeap.reaction.observer.domain.ObservedReactionRepository;
import ch.admin.bit.jeap.reaction.observer.domain.ReactionRepository;
import org.springframework.transaction.annotation.Transactional;

/**
 * Stores what can be stored of a report, in one transaction: first the definitions, so that a count of a reaction
 * defined in the same report finds it, then the counts.
 * <p>
 * The definitions are stored also when the report is a repetition of a stored one: a repeated definition only
 * updates the reaction model version of its known reaction. The counts of a repetition are recognized by the
 * idempotence id before any reaction is looked up.
 * <p>
 * Nothing is caught here: a technical error rolls the whole report back, so that its reporter does not consider
 * it delivered and repeats it.
 */
public class ReactionReportStore {

    private final ReactionRepository reactionRepository;
    private final ObservedReactionRepository observedReactionRepository;

    public ReactionReportStore(ReactionRepository reactionRepository,
                               ObservedReactionRepository observedReactionRepository) {
        this.reactionRepository = reactionRepository;
        this.observedReactionRepository = observedReactionRepository;
    }

    @Transactional
    public void store(ValidatedReport report) {
        if (!report.definitions().isEmpty()) {
            reactionRepository.saveAll(report.definitions());
        }
        if (!report.counts().isEmpty()) {
            observedReactionRepository.saveAll(report.idempotenceId(), report.counts());
        }
    }
}
