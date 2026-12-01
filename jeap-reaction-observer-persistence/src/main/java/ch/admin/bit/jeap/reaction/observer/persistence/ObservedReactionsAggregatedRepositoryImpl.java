package ch.admin.bit.jeap.reaction.observer.persistence;

import ch.admin.bit.jeap.reaction.observer.domain.ObservedReactionsAggregatedRepository;
import ch.admin.bit.jeap.reaction.observer.domain.models.ReactionStatistics;
import jakarta.transaction.Transactional;
import lombok.AllArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

@AllArgsConstructor
class ObservedReactionsAggregatedRepositoryImpl implements ObservedReactionsAggregatedRepository {

    private final JdbcTemplate jdbcTemplate;

    @Transactional
    @Override
    public void aggregateObservedReactionsForDay(LocalDate date) {
        // The reaction model version is taken here because it cannot be taken later: the single counts are deleted
        // once aggregated. Only from counts greater than zero - an emitter that reports a reaction with a count of
        // zero has not executed it, and must not make the day look as if its model version had.
        this.jdbcTemplate.update("""
                INSERT INTO observed_reactions_aggregated (reaction_fk, component, date, count, reaction_model_version)
                SELECT obsreaction.reaction_fk, r.component, obsreaction.observation_date, sum(obsreaction.count),
                       max(obsreaction.reaction_model_version) FILTER (WHERE obsreaction.count > 0)
                FROM observed_reaction obsreaction
                INNER JOIN reaction r on obsreaction.reaction_fk= r.id
                       WHERE obsreaction.observation_date = ?
                       GROUP BY obsreaction.reaction_fk, obsreaction.observation_date, r.component
                """, date);
    }

    @Transactional
    @Override
    public void deleteAggregatedDataOlderThan(LocalDate date) {
        this.jdbcTemplate.update("DELETE FROM observed_reactions_aggregated WHERE date < ?", date);
    }

    @Override
    public Map<Long, ReactionStatistics> getStatisticsPerReaction(LocalDate fromDate) {
        // Note: no "count > 0" filter on the rows on purpose - a reaction that was reported with a count of zero
        // still counts as present and must remain in the graph, and its median is over all its days.
        // What says "was executed" is filtered per value: the last day, and the model versions of the days counted.
        // A day can have more than one row (it can be aggregated again by hand), hence the highest model version
        // of the last day rather than any of them.
        String sql = """
                SELECT reaction_fk,
                       CAST(PERCENTILE_CONT(0.5) WITHIN GROUP (ORDER BY count) AS INTEGER) AS median,
                       MAX(date) FILTER (WHERE count > 0) AS last_observed,
                       MAX(reaction_model_version) AS max_model_version,
                       (ARRAY_AGG(reaction_model_version ORDER BY date DESC, reaction_model_version DESC NULLS LAST)
                           FILTER (WHERE count > 0))[1] AS last_model_version,
                       COALESCE(BOOL_AND(reaction_model_version IS NOT NULL) FILTER (WHERE count > 0), FALSE)
                           AS model_versions_known
                FROM observed_reactions_aggregated
                WHERE date >= ?
                GROUP BY reaction_fk
                """;

        return jdbcTemplate.query(sql, rs -> {
            Map<Long, ReactionStatistics> result = new HashMap<>();
            while (rs.next()) {
                result.put(rs.getLong("reaction_fk"), new ReactionStatistics(
                        rs.getInt("median"),
                        rs.getObject("last_observed", LocalDate.class),
                        rs.getObject("max_model_version", Integer.class),
                        rs.getObject("last_model_version", Integer.class),
                        rs.getBoolean("model_versions_known")));
            }
            return result;
        }, fromDate);
    }

    @Override
    public Map<String, LocalDate> getLastObservedReactionDatePerComponent() {
        return jdbcTemplate.query("SELECT component, MAX(date) AS max_date FROM observed_reactions_aggregated WHERE count > 0 GROUP BY component ORDER BY component", rs -> {
            Map<String, LocalDate> result = new LinkedHashMap<>();
            while (rs.next()) {
                result.put(rs.getString("component"), rs.getDate("max_date").toLocalDate());
            }
            return result;
        });
    }
}
