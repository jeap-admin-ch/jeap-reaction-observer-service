package ch.admin.bit.jeap.reaction.observer.persistence;

import ch.admin.bit.jeap.reaction.observer.domain.frequency.DailyReactionCount;
import ch.admin.bit.jeap.reaction.observer.domain.frequency.DayRange;
import ch.admin.bit.jeap.reaction.observer.domain.frequency.IdentifiedComponent;
import ch.admin.bit.jeap.reaction.observer.domain.frequency.ReactionFilter;
import ch.admin.bit.jeap.reaction.observer.domain.frequency.ReactionFrequencyRepository;
import ch.admin.bit.jeap.reaction.observer.domain.frequency.RecentReactionCount;
import lombok.AllArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Plain SQL over the counts. It runs in the transaction of its caller, so a caller that sets a transaction timeout
 * also bounds every statement here.
 */
@AllArgsConstructor
class ReactionFrequencyRepositoryImpl implements ReactionFrequencyRepository {

    private final JdbcTemplate jdbcTemplate;

    @Override
    public Optional<DayRange> aggregatedDays() {
        return jdbcTemplate.query("SELECT MIN(date) AS first_day, MAX(date) AS last_day FROM observed_reactions_aggregated",
                rs -> {
                    rs.next();
                    LocalDate first = rs.getObject("first_day", LocalDate.class);
                    LocalDate last = rs.getObject("last_day", LocalDate.class);
                    return first == null ? Optional.empty() : Optional.of(new DayRange(first, last));
                });
    }

    @Override
    public Set<LocalDate> aggregatedDates(LocalDate from, LocalDate to) {
        return new HashSet<>(jdbcTemplate.query(
                "SELECT DISTINCT date FROM observed_reactions_aggregated WHERE date BETWEEN ? AND ?",
                (rs, row) -> rs.getObject("date", LocalDate.class), from, to));
    }

    @Override
    public List<DailyReactionCount> dailyCounts(LocalDate from, LocalDate to, ReactionFilter filter) {
        List<Object> args = new ArrayList<>(List.of(from, to));
        String sql = """
                SELECT o.reaction_fk, r.component, r.system, o.date,
                       MAX(o.count) AS day_count,
                       MAX(o.reaction_model_version) FILTER (WHERE o.count > 0) AS model_version,
                       COUNT(*) AS row_count
                FROM observed_reactions_aggregated o
                JOIN reaction r ON r.id = o.reaction_fk
                WHERE o.date BETWEEN ? AND ?
                """ + conditions(filter, args) + """
                GROUP BY o.reaction_fk, r.component, r.system, o.date
                ORDER BY o.reaction_fk, o.date
                """;
        return jdbcTemplate.query(sql, (rs, row) -> new DailyReactionCount(
                rs.getLong("reaction_fk"),
                rs.getString("component"),
                rs.getString("system"),
                rs.getObject("date", LocalDate.class),
                rs.getLong("day_count"),
                rs.getObject("model_version", Integer.class),
                rs.getInt("row_count")), args.toArray());
    }

    @Override
    public Set<String> componentsReportedOnOrAfter(LocalDate date) {
        return new HashSet<>(jdbcTemplate.queryForList(
                "SELECT DISTINCT component FROM observed_reactions_aggregated WHERE date >= ?", String.class, date));
    }

    @Override
    public Map<Long, Instant> identifiedAt(Collection<Long> reactionIds) {
        Map<Long, Instant> result = new HashMap<>();
        if (reactionIds.isEmpty()) {
            return result;
        }
        jdbcTemplate.query("SELECT id, identified_at FROM reaction WHERE id = ANY(?)", rs -> {
            result.put(rs.getLong("id"), rs.getObject("identified_at", OffsetDateTime.class).toInstant());
        }, (Object) reactionIds.toArray(Long[]::new));
        return result;
    }

    @Override
    public List<IdentifiedComponent> identifiedComponents() {
        return jdbcTemplate.query("""
                        SELECT component, MAX(system) AS system, COUNT(*) AS reactions
                        FROM reaction GROUP BY component ORDER BY component
                        """,
                (rs, row) -> new IdentifiedComponent(rs.getString("component"), rs.getString("system"),
                        rs.getLong("reactions")));
    }

    @Override
    public Optional<LocalDate> firstRawCountDay() {
        return Optional.ofNullable(jdbcTemplate.queryForObject(
                "SELECT MIN(observation_date) FROM observed_reaction", LocalDate.class));
    }

    @Override
    public List<RecentReactionCount> recentCounts(Instant from, Instant to, Duration bucket, ReactionFilter filter) {
        OffsetDateTime origin = OffsetDateTime.ofInstant(from, ZoneOffset.UTC);
        List<Object> args = new ArrayList<>(List.of(bucket.toSeconds() + " seconds", origin, origin,
                OffsetDateTime.ofInstant(to, ZoneOffset.UTC)));
        String sql = """
                SELECT o.reaction_fk, r.component, r.system,
                       date_bin(CAST(? AS interval), o.timeframe_start, ?) AS bucket_start,
                       SUM(o.count) AS bucket_count,
                       COUNT(*) AS reports,
                       SUM(o.observations_with_unidentified_actions) AS with_unidentified,
                       MAX(o.timeframe_end) AS last_report_end,
                       MAX(o.timeframe_end) FILTER (WHERE o.count > 0) AS last_counted_end
                FROM observed_reaction o
                JOIN reaction r ON r.id = o.reaction_fk
                WHERE o.timeframe_start >= ? AND o.timeframe_start < ?
                """ + conditions(filter, args) + """
                GROUP BY o.reaction_fk, r.component, r.system, bucket_start
                ORDER BY o.reaction_fk, bucket_start
                """;
        return jdbcTemplate.query(sql, (rs, row) -> {
            OffsetDateTime lastCounted = rs.getObject("last_counted_end", OffsetDateTime.class);
            return new RecentReactionCount(
                    rs.getLong("reaction_fk"),
                    rs.getString("component"),
                    rs.getString("system"),
                    rs.getObject("bucket_start", OffsetDateTime.class).toInstant(),
                    rs.getLong("bucket_count"),
                    rs.getLong("reports"),
                    rs.getLong("with_unidentified"),
                    rs.getObject("last_report_end", OffsetDateTime.class).toInstant(),
                    lastCounted == null ? null : lastCounted.toInstant());
        }, args.toArray());
    }

    /** The conditions of the filter on the reaction {@code r}, each preceded by AND; appends their arguments. */
    private static String conditions(ReactionFilter filter, List<Object> args) {
        StringBuilder sql = new StringBuilder();
        if (filter.systems() != null) {
            // Both sides lowercased by the database, so that the comparison does not depend on its locale
            sql.append(" AND LOWER(r.system) IN (SELECT LOWER(s) FROM UNNEST(?::text[]) s)\n");
            args.add(filter.systems().toArray(String[]::new));
        }
        if (filter.components() != null) {
            sql.append(" AND r.component = ANY(?)\n");
            args.add(filter.components().toArray(String[]::new));
        }
        if (filter.reactionIds() != null) {
            sql.append(" AND r.id = ANY(?)\n");
            args.add(filter.reactionIds().toArray(Long[]::new));
        }
        if (filter.interfaceIds() != null) {
            sql.append(" AND (r.interface_id = ANY(?) OR EXISTS (SELECT 1 FROM action a"
                    + " WHERE a.reaction_id = r.id AND a.interface_id = ANY(?)))\n");
            Long[] ids = filter.interfaceIds().toArray(Long[]::new);
            args.add(ids);
            args.add(ids);
        }
        return sql.toString();
    }
}
