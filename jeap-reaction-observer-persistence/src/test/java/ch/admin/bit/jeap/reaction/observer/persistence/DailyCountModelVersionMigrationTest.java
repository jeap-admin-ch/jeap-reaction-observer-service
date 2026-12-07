package ch.admin.bit.jeap.reaction.observer.persistence;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The migration that gives the daily counts their reaction model version (V1_9_0), run on existing data: the schema
 * is migrated up to the version before, filled, and then migrated on.
 */
class DailyCountModelVersionMigrationTest extends PostgresTestContainerBase {

    private static final String SCHEMA = "daily_count_model_version_migration";
    private static final String VERSION_BEFORE = "1.8.0";
    private static final LocalDate DAY = LocalDate.of(2026, 11, 1);

    private final DataSource dataSource = dataSourceOfSchema(SCHEMA);
    private final JdbcTemplate jdbcTemplate = new JdbcTemplate(dataSource);

    @BeforeEach
    void migrateToTheVersionBefore() {
        flyway().target(VERSION_BEFORE).load().migrate();
    }

    @AfterEach
    void dropSchema() {
        jdbcTemplate.execute("DROP SCHEMA IF EXISTS daily_count_model_version_migration CASCADE");
    }

    @Test
    void aComponentThatNeverReportedAModelVersionAbove1_getsModelVersion1ForItsCountedDays() {
        long reaction = insertReaction(10, "only-model-version-1", 1);
        long otherReaction = insertReaction(20, "only-model-version-1", 1);
        insertDailyCount(reaction, "only-model-version-1", DAY, 5);
        insertDailyCount(reaction, "only-model-version-1", DAY.plusDays(1), 0);
        insertDailyCount(otherReaction, "only-model-version-1", DAY, 1);

        migrate();

        assertThat(dailyCounts(reaction)).containsExactly(
                new DailyCount(DAY, 5, 1),
                // A day with a count of zero has no model version, as when it is aggregated
                new DailyCount(DAY.plusDays(1), 0, null));
        assertThat(dailyCounts(otherReaction)).containsExactly(new DailyCount(DAY, 1, 1));
    }

    @Test
    void aComponentWithAReactionLastIdentifiedByAModelVersionAbove1_keepsAllItsDaysWithoutModelVersion() {
        // The component has reported with model version 2, so any of its days may have been counted by it - also
        // those of a reaction that model version 1 identified last
        long lastIdentifiedByVersion1 = insertReaction(10, "upgraded", 1);
        long lastIdentifiedByVersion2 = insertReaction(20, "upgraded", 2);
        long ofAnotherComponent = insertReaction(30, "only-model-version-1", 1);
        insertDailyCount(lastIdentifiedByVersion1, "upgraded", DAY, 5);
        insertDailyCount(lastIdentifiedByVersion1, "upgraded", DAY.plusDays(1), 0);
        insertDailyCount(lastIdentifiedByVersion2, "upgraded", DAY, 7);
        insertDailyCount(ofAnotherComponent, "only-model-version-1", DAY, 3);

        migrate();

        assertThat(dailyCounts(lastIdentifiedByVersion1)).containsExactly(
                new DailyCount(DAY, 5, null), new DailyCount(DAY.plusDays(1), 0, null));
        assertThat(dailyCounts(lastIdentifiedByVersion2)).containsExactly(new DailyCount(DAY, 7, null));
        // The evidence is per component
        assertThat(dailyCounts(ofAnotherComponent)).containsExactly(new DailyCount(DAY, 3, 1));
    }

    @Test
    void aComponentWithASingleCountOfAModelVersionAbove1_keepsAllItsDaysWithoutModelVersion() {
        // Instances of both model versions run, and the one with model version 1 identified the reactions last: the
        // single counts that are not deleted yet still show that model version 2 counts
        long countedByVersion2 = insertReaction(10, "both-model-versions", 1);
        long otherReaction = insertReaction(20, "both-model-versions", 1);
        long ofAnotherComponent = insertReaction(30, "only-model-version-1", 1);
        insertDailyCount(countedByVersion2, "both-model-versions", DAY, 5);
        insertDailyCount(otherReaction, "both-model-versions", DAY, 7);
        insertDailyCount(ofAnotherComponent, "only-model-version-1", DAY, 3);
        insertSingleCount(100, countedByVersion2, DAY.plusDays(1), 1);
        insertSingleCount(110, countedByVersion2, DAY.plusDays(1), 2);
        insertSingleCount(120, ofAnotherComponent, DAY.plusDays(1), 1);

        migrate();

        assertThat(dailyCounts(countedByVersion2)).containsExactly(new DailyCount(DAY, 5, null));
        assertThat(dailyCounts(otherReaction)).containsExactly(new DailyCount(DAY, 7, null));
        // A single count of model version 1 is no trace, and the trace is per component
        assertThat(dailyCounts(ofAnotherComponent)).containsExactly(new DailyCount(DAY, 3, 1));
    }

    @Test
    void aComponentWithMessagesOnly_getsModelVersion1WhateverTheCaseOfTheirTypes() {
        long event = insertInterface(1, "EVENT");
        long command = insertInterface(2, "Command");
        long reaction = insertReaction(10, "messages-only", 1, event);
        insertAction(100, reaction, command);
        insertDailyCount(reaction, "messages-only", DAY, 5);

        migrate();

        assertThat(dailyCounts(reaction)).containsExactly(new DailyCount(DAY, 5, 1));
    }

    @Test
    void aComponentWithAnHttpAction_keepsAllItsDaysWithoutModelVersionAlthoughModelVersion1IdentifiedItsReactions() {
        // Only model version 2 observes an HTTP request, whatever model version is stored with the reaction: it is 1
        // for a reaction stored before the service recorded the model version
        long event = insertInterface(1, "event");
        long httpRequest = insertInterface(2, "http_request");
        long messagesOnly = insertReaction(10, "http-action", 1, event);
        long withHttpAction = insertReaction(20, "http-action", 1, event);
        long ofAnotherComponent = insertReaction(30, "only-model-version-1", 1, event);
        insertAction(100, messagesOnly, event);
        insertAction(200, withHttpAction, event);
        insertAction(210, withHttpAction, httpRequest);
        insertDailyCount(messagesOnly, "http-action", DAY, 5);
        insertDailyCount(withHttpAction, "http-action", DAY, 7);
        insertDailyCount(ofAnotherComponent, "only-model-version-1", DAY, 3);

        migrate();

        // Also the reaction of messages only: model version 2 may have counted it as a variant of its own
        assertThat(dailyCounts(messagesOnly)).containsExactly(new DailyCount(DAY, 5, null));
        assertThat(dailyCounts(withHttpAction)).containsExactly(new DailyCount(DAY, 7, null));
        assertThat(dailyCounts(ofAnotherComponent)).containsExactly(new DailyCount(DAY, 3, 1));
    }

    @Test
    void aComponentWithAnHttpTrigger_keepsAllItsDaysWithoutModelVersionAlthoughModelVersion1IdentifiedItsReactions() {
        long event = insertInterface(1, "event");
        long httpRequest = insertInterface(2, "http_request");
        long messagesOnly = insertReaction(10, "http-trigger", 1, event);
        long withHttpTrigger = insertReaction(20, "http-trigger", 1, httpRequest);
        long ofAnotherComponent = insertReaction(30, "only-model-version-1", 1, event);
        insertAction(100, messagesOnly, event);
        insertAction(200, withHttpTrigger, event);
        insertDailyCount(messagesOnly, "http-trigger", DAY, 5);
        insertDailyCount(withHttpTrigger, "http-trigger", DAY, 7);
        insertDailyCount(ofAnotherComponent, "only-model-version-1", DAY, 3);

        migrate();

        assertThat(dailyCounts(messagesOnly)).containsExactly(new DailyCount(DAY, 5, null));
        assertThat(dailyCounts(withHttpTrigger)).containsExactly(new DailyCount(DAY, 7, null));
        assertThat(dailyCounts(ofAnotherComponent)).containsExactly(new DailyCount(DAY, 3, 1));
    }

    private void migrate() {
        flyway().target("1.9.0").load().migrate();
    }

    private FluentConfiguration flyway() {
        return Flyway.configure()
                .dataSource(dataSource)
                .schemas(SCHEMA)
                .locations("classpath:db/migration/common");
    }

    /** @return the id of the reaction, which has no trigger */
    private long insertReaction(long id, String component, int lastIdentifiedByModelVersion) {
        return insertReaction(id, component, lastIdentifiedByModelVersion, null);
    }

    /** @return the id of the reaction */
    private long insertReaction(long id, String component, int lastIdentifiedByModelVersion, Long triggerInterface) {
        jdbcTemplate.update("""
                        insert into reaction (id, component, reaction_id, identified_at,
                                              last_identified_by_model_version, interface_id)
                        values (?, ?, ?, now(), ?, ?)""",
                id, component, "reaction-" + id, lastIdentifiedByModelVersion, triggerInterface);
        return id;
    }

    /** @return the id of the interface */
    private long insertInterface(long id, String type) {
        jdbcTemplate.update("insert into interface (id, type, fqn) values (?, ?, ?)", id, type, "fqn-" + id);
        return id;
    }

    private void insertAction(long id, long reaction, long actionInterface) {
        jdbcTemplate.update("insert into action (id, reaction_id, action_id, interface_id) values (?, ?, ?, ?)",
                id, reaction, "action-" + id, actionInterface);
    }

    private void insertDailyCount(long reactionFk, String component, LocalDate date, int count) {
        jdbcTemplate.update("insert into observed_reactions_aggregated (reaction_fk, component, date, count) "
                            + "values (?, ?, ?, ?)", reactionFk, component, date, count);
    }

    private void insertSingleCount(long id, long reactionFk, LocalDate date, int reactionModelVersion) {
        jdbcTemplate.update("""
                        insert into observed_reaction (id, reaction_fk, idempotence_id, timeframe_start, timeframe_end,
                                                       observation_date, count, reaction_model_version)
                        values (?, ?, ?, now(), now(), ?, 4, ?)""",
                id, reactionFk, "count-" + id, date, reactionModelVersion);
    }

    private record DailyCount(LocalDate date, int count, Integer reactionModelVersion) {
    }

    private List<DailyCount> dailyCounts(long reactionFk) {
        return jdbcTemplate.query("""
                        select date, count, reaction_model_version from observed_reactions_aggregated
                        where reaction_fk = ? order by date""",
                (row, _) -> new DailyCount(row.getObject("date", LocalDate.class), row.getInt("count"),
                        row.getObject("reaction_model_version", Integer.class)), reactionFk);
    }
}
