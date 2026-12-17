package ch.admin.bit.jeap.reaction.observer.persistence;

import ch.admin.bit.jeap.reaction.observer.domain.ReactionReportRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Records the reports with {@code INSERT ... ON CONFLICT DO NOTHING} on the primary key: of two attempts with the
 * same report id, the second waits for the transaction of the first and inserts nothing if it commits. A check for
 * the id followed by an insert would let both see no row and store the counts twice.
 */
class ReactionReportRepositoryImpl implements ReactionReportRepository {

    private final JdbcTemplate jdbcTemplate;

    ReactionReportRepositoryImpl(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Registration register(UUID reportId, String component, String contentHash, ZonedDateTime receivedAt) {
        List<UUID> inserted = jdbcTemplate.queryForList("""
                        INSERT INTO reaction_report (report_id, component, content_hash, received_at)
                        VALUES (?, ?, ?, ?)
                        ON CONFLICT (report_id) DO NOTHING
                        RETURNING report_id
                        """, UUID.class, reportId, component, contentHash, Timestamp.from(receivedAt.toInstant()));
        if (!inserted.isEmpty()) {
            return Registration.NEW;
        }
        // A new statement sees the row the other transaction committed while this one waited
        String recordedHash = jdbcTemplate.queryForObject(
                "SELECT content_hash FROM reaction_report WHERE report_id = ?", String.class, reportId);
        return contentHash.equals(recordedHash) ? Registration.REPETITION : Registration.CONFLICT;
    }

    /** Outside any transaction, each batch commits on its own, as the housekeeping of the observed reactions. */
    @Override
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public long deleteReceivedBefore(ZonedDateTime before, int batchSize, int maxDeletions) {
        if (batchSize < 1 || maxDeletions < 1) {
            throw new IllegalArgumentException("batchSize and maxDeletions must be at least 1, got %d and %d"
                    .formatted(batchSize, maxDeletions));
        }
        Timestamp beforeTimestamp = Timestamp.from(before.toInstant());
        long deleted = 0;
        int limit;
        int deletedInBatch;
        do {
            limit = (int) Math.min(batchSize, maxDeletions - deleted);
            deletedInBatch = jdbcTemplate.update("""
                    DELETE FROM reaction_report
                    WHERE report_id IN (SELECT report_id FROM reaction_report WHERE received_at < ? LIMIT ?)
                    """, beforeTimestamp, limit);
            deleted += deletedInBatch;
        } while (deletedInBatch == limit && deleted < maxDeletions);
        return deleted;
    }
}
