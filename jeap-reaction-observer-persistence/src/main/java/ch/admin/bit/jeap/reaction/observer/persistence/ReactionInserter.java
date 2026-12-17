package ch.admin.bit.jeap.reaction.observer.persistence;

import ch.admin.bit.jeap.reaction.observer.domain.models.Reaction;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.Optional;

/**
 * Creates a reaction row unless the reaction is known, without failing when another transaction creates the same
 * reaction at the same time.
 * <p>
 * PostgreSQL lets a concurrent insert of the same {@code (component, reaction_id)} wait until the other transaction
 * ends: if that one commits, this insert does nothing and returns no id, and the reaction is visible to the following
 * statements of this transaction (READ COMMITTED). If it rolls back, this insert creates the reaction.
 * <p>
 * Runs on the connection of the current JPA transaction. The id comes from {@code reaction_sequence} like the ids
 * Hibernate allocates: a value fetched with {@code nextval} is never handed out by Hibernate's pooled optimizer.
 */
@RequiredArgsConstructor
class ReactionInserter {

    private static final String INSERT = """
            INSERT INTO reaction (id, reaction_id, system, component, trigger_id, interface_id, identified_at,
                                  last_identified_by_model_version)
            VALUES (nextval('reaction_sequence'), ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT (component, reaction_id) DO NOTHING
            RETURNING id
            """;

    private final JdbcTemplate jdbcTemplate;

    /**
     * @return the id of the created reaction, empty if the reaction exists
     */
    Optional<Long> insertIfNotExists(Reaction reaction, String triggerId, Long triggerInterfaceId) {
        List<Long> ids = jdbcTemplate.queryForList(INSERT, Long.class,
                reaction.reactionId(), reaction.system(), reaction.component(), triggerId, triggerInterfaceId,
                reaction.identifiedAt().toOffsetDateTime(), reaction.reactionModelVersion());
        return ids.stream().findFirst();
    }
}
