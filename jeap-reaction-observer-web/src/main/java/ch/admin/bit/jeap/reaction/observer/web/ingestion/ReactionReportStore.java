package ch.admin.bit.jeap.reaction.observer.web.ingestion;

import ch.admin.bit.jeap.reaction.observer.domain.ObservedReactionRepository;
import ch.admin.bit.jeap.reaction.observer.domain.ReactionReportRepository;
import ch.admin.bit.jeap.reaction.observer.domain.ReactionRepository;
import org.springframework.transaction.annotation.Transactional;

/**
 * Stores what can be stored of a report, in one transaction: first the report id, then the definitions, so that a
 * count of a reaction defined in the same report finds it, then the counts.
 * <p>
 * The report id is recorded first and decides whether anything else is stored: a repetition of a stored report
 * stores nothing again, and a report with the id of a stored one but other content is refused
 * ({@link ConflictingReportException}). A repetition that arrives while the first attempt is still being stored
 * waits for it at the report id, also on another instance, and is a repetition once it has committed.
 * <p>
 * Nothing is caught here: a technical error rolls the whole report back, the report id included, so that its
 * reporter does not consider it delivered and repeats it.
 */
class ReactionReportStore {

    private final ReactionReportRepository reactionReportRepository;
    private final ReactionRepository reactionRepository;
    private final ObservedReactionRepository observedReactionRepository;

    ReactionReportStore(ReactionReportRepository reactionReportRepository,
                               ReactionRepository reactionRepository,
                               ObservedReactionRepository observedReactionRepository) {
        this.reactionReportRepository = reactionReportRepository;
        this.reactionRepository = reactionRepository;
        this.observedReactionRepository = observedReactionRepository;
    }

    /**
     * @return whether the report was new and is stored now; false for a repetition of a stored report
     * @throws ConflictingReportException if a report with the id of this one but other content is stored
     */
    @Transactional
    boolean store(ValidatedReport report) {
        return switch (reactionReportRepository.register(report.reportId(), report.component(), report.contentHash(),
                report.receivedAt())) {
            case REPETITION -> false;
            case CONFLICT -> throw new ConflictingReportException(report.reportId());
            case NEW -> {
                if (!report.definitions().isEmpty()) {
                    reactionRepository.saveAll(report.definitions());
                }
                if (!report.counts().isEmpty()) {
                    observedReactionRepository.saveAll(report.idempotenceId(), report.counts());
                }
                yield true;
            }
        };
    }
}
