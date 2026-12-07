package ch.admin.bit.jeap.reaction.observer.persistence;

import ch.admin.bit.jeap.reaction.observer.domain.ReactionObserverMetrics;
import ch.admin.bit.jeap.reaction.observer.domain.models.Observation;
import ch.admin.bit.jeap.reaction.observer.domain.models.Reaction;
import ch.admin.bit.jeap.reaction.observer.domain.ReactionRepository;
import jakarta.persistence.EntityManager;
import lombok.extern.slf4j.Slf4j;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.time.ZonedDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ContextConfiguration(classes = PersistenceAutoConfiguration.class)
@MockitoBean(types = ReactionObserverMetrics.class)
@Slf4j
class ReactionRepositoryImplTest extends PostgresTestContainerBase {

    @Autowired
    private ReactionRepository reactionRepository;

    @Autowired
    private JpaReactionRepository jpaReactionRepository;

    @Autowired
    private JpaObservationPropertiesRepository jpaObservationPropertiesRepository;

    @MockitoSpyBean
    private JpaInterfaceRepository jpaInterfaceRepository;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private org.springframework.jdbc.core.JdbcTemplate jdbcTemplate;

    private void activateTopics() {
        jdbcTemplate.update("UPDATE topic_identity_state SET enabled = true WHERE id = 1");
    }

    @Test
    void preparationKeepsTheLegacyIdentityUntilDatabaseActivation() {
        jdbcTemplate.update("UPDATE topic_identity_state SET enabled=false WHERE id=1");
        for (String topic : List.of("topic-a", "topic-b")) {
            reactionRepository.save(new Reaction("system", "preparation", topic,
                    new Observation(topic, "event", "Shared/variant", Map.of("topic", topic)),
                    List.of(), ZonedDateTime.now()));
        }
        entityManager.flush();
        assertThat(jpaInterfaceRepository.findAll()).singleElement()
                .satisfies(i -> assertThat(i.getFqn()).isEqualTo("Shared/variant"));
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM interface WHERE type='event' AND fqn='Shared/variant'", Integer.class))
                .isEqualTo(1);
    }

    @Test
    void messageInterfacesAreSharedOnlyWithinTheSameTopic() {
        activateTopics();
        for (String type : List.of("event", "command", "EVENT")) {
            Observation topicA = new Observation("a", type, "Shared/variant", Map.of("topic", "topic-a"));
            Observation topicB = new Observation("b", type, "Shared/variant", Map.of("topic", "topic-b"));
            Observation legacy = new Observation("legacy", type, "Shared/variant", Map.of());
            reactionRepository.save(new Reaction("system", type, "producer", null,
                    List.of(topicA, topicB, legacy), ZonedDateTime.now()));
            reactionRepository.save(new Reaction("system", type, "consumer", topicA,
                    List.of(topicB), ZonedDateTime.now()));
            entityManager.flush();
            entityManager.clear();

            var producer = jpaReactionRepository.findByComponentAndReactionId(type, "producer").orElseThrow();
            var consumer = jpaReactionRepository.findByComponentAndReactionId(type, "consumer").orElseThrow();
            assertThat(producer.getActions()).extracting(a -> a.getActionInterface().getId()).doesNotHaveDuplicates();
            assertThat(producer.getActions()).filteredOn(a -> a.getActionInterface().getFqn().equals("topic-a:Shared/variant"))
                    .singleElement().satisfies(a -> assertThat(a.getActionInterface()).isEqualTo(consumer.getTriggerInterface()));
            assertThat(consumer.getActions().getFirst().getActionInterface()).isNotEqualTo(consumer.getTriggerInterface());
            assertThat(reactionRepository.findByComponentAndReactionId(type, "consumer").orElseThrow().trigger())
                    .isEqualTo(topicA);
        }
    }

    @Test
    void absentAndEmptyTopicsShareOnlyTheUnknownTopicInterface() {
        activateTopics();
        List<Observation> observations = List.of(
                new Observation("null-props", "event", "Shared", null),
                new Observation("no-topic", "event", "Shared", Map.of()),
                new Observation("empty-topic", "event", "Shared", Map.of("topic", "")),
                new Observation("known-topic", "event", "Shared", Map.of("topic", "topic-a")));
        for (Observation observation : observations) {
            reactionRepository.save(new Reaction("system", "legacy", observation.id(), observation,
                    List.of(), ZonedDateTime.now()));
        }
        assertThat(jpaInterfaceRepository.findAll()).extracting(InterfaceEntity::getFqn)
                .containsExactlyInAnyOrder(":Shared", "topic-a:Shared");
    }

    @Test
    void nonMessageTopicsDoNotChangeInterfaceIdentity() {
        activateTopics();
        for (String topic : List.of("topic-a", "topic-b")) {
            reactionRepository.save(new Reaction("system", "component", topic,
                    new Observation(topic, "http_request", "service GET /", Map.of("topic", topic)),
                    List.of(), ZonedDateTime.now()));
        }
        assertThat(jpaInterfaceRepository.findAll()).singleElement()
                .satisfies(i -> assertThat(i.getFqn()).isEqualTo("service GET /"));
    }

    @Test
    void save_storesTheReactionModelVersionOfANewReaction() {
        Observation action = new Observation("a1", "actionType", "actionFqn", Map.of());
        var identifiedReaction = new Reaction("system0", "componentV", "reactionV", null, List.of(action), ZonedDateTime.now(), 2);

        reactionRepository.save(identifiedReaction);

        Optional<ReactionEntity> entity = jpaReactionRepository.findByComponentAndReactionId("componentV", "reactionV");
        assertThat(entity).isPresent();
        assertThat(entity.get().getLastIdentifiedByModelVersion()).isEqualTo(2);
    }

    @Test
    void save_whenTheReactionIsKnown_thenOnlyTheReactionModelVersionIsReplaced() {
        // given: a known reaction
        ZonedDateTime identifiedAt = ZonedDateTime.parse("2026-01-01T10:00:00Z");
        Observation trigger = new Observation("t1", "triggerType", "triggerFqn", Map.of());
        Observation action = new Observation("a1", "actionType", "actionFqn", Map.of());
        reactionRepository.save(new Reaction("system0", "componentK", "reactionK", trigger, List.of(action), identifiedAt, 1));

        // when: it is identified again, with a newer reaction model version and everything else differing
        Observation otherAction = new Observation("a2", "otherType", "otherFqn", Map.of());
        reactionRepository.save(new Reaction("system1", "componentK", "reactionK", null, List.of(otherAction), identifiedAt.plusDays(1), 2));

        // then: only the reaction model version has changed
        entityManager.clear();
        Reaction reaction = reactionRepository.findByComponentAndReactionId("componentK", "reactionK").orElseThrow();
        assertThat(reaction.reactionModelVersion()).isEqualTo(2);
        assertThat(reaction.system()).isEqualTo("system0");
        assertThat(reaction.trigger()).isEqualTo(trigger);
        assertThat(reaction.actions()).containsExactly(action);
        assertThat(reaction.identifiedAt()).isEqualTo(identifiedAt);
    }

    @Test
    void save_noProps() {
        Observation trigger = new Observation("t1", "triggerType", "triggerFqn", Map.of());
        Observation action = new Observation("a1", "actionType", "actionFqn", Map.of());
        var identifiedReaction = new Reaction("system0", "component0", "reaction0", trigger, List.of(action), ZonedDateTime.now());

        reactionRepository.save(identifiedReaction);

        var foundReaction = reactionRepository.findByComponentAndReactionId("component0", "reaction0");
        assertThat(foundReaction)
                .isPresent();
        Reaction reaction = foundReaction.get();
        assertThat(reaction)
                .isEqualTo(identifiedReaction);
    }

    @Test
    void save_multipleActions() {
        Observation trigger = new Observation("t1", "triggerType", "triggerFqn", Map.of());
        Observation action1 = new Observation("a1", "actionType", "actionFqn", Map.of());
        Observation action2 = new Observation("a2", "actionType", "actionFqn", Map.of());
        var identifiedReaction = new Reaction("system0","component0", "reaction1", trigger, List.of(action1, action2), ZonedDateTime.now());

        reactionRepository.save(identifiedReaction);

        var foundReaction = reactionRepository.findByComponentAndReactionId("component0", "reaction1");
        assertThat(foundReaction)
                .isPresent();
        Reaction reaction = foundReaction.get();
        assertThat(reaction)
                .isEqualTo(identifiedReaction);
        assertThat(reaction.actions())
                .hasSize(2)
                .containsExactlyInAnyOrder(action1, action2);
    }

    @Test
    void save_withProps() {
        Observation trigger = new Observation("t1", "triggerType", "triggerFqn", Map.of("key1", "value2"));
        Observation action = new Observation("a1", "actionType", "actionFqn", Map.of("key2", "value2"));
        var identifiedReaction = new Reaction("system0","component1", "reaction1", trigger, List.of(action), ZonedDateTime.now());

        reactionRepository.save(identifiedReaction);

        var foundReaction = reactionRepository.findByComponentAndReactionId("component1", "reaction1");
        assertThat(foundReaction)
                .isPresent();
        Reaction reaction = foundReaction.get();
        assertThat(reaction)
                .isEqualTo(identifiedReaction);
    }

    @Test
    void save_actionOnly() {
        Observation trigger = null;
        Observation action = new Observation("a1", "actionOnlyType", "actionFqn", Map.of("key2", "value2"));
        var identifiedReaction = new Reaction("system0","component2", "reactionActionOnly", trigger, List.of(action), ZonedDateTime.now());

        reactionRepository.save(identifiedReaction);

        var foundReaction = reactionRepository.findByComponentAndReactionId("component2", "reactionActionOnly");
        assertThat(foundReaction)
                .isPresent();
        Reaction reaction = foundReaction.get();
        assertThat(reaction)
                .isEqualTo(identifiedReaction);
    }

    @Test
    void save_triggerOnly() {
        Observation trigger = new Observation("t1", "triggerOnlyType", "triggerFqn", Map.of("key1", "value2"));
        List<Observation> actions = Collections.emptyList();
        var identifiedReaction = new Reaction("system0","component3", "reactionTriggerOnly", trigger, actions, ZonedDateTime.now());

        reactionRepository.save(identifiedReaction);

        var foundReaction = reactionRepository.findByComponentAndReactionId("component3", "reactionTriggerOnly");
        assertThat(foundReaction)
                .isPresent();
        Reaction reaction = foundReaction.get();
        assertThat(reaction)
                .isEqualTo(identifiedReaction);
    }

    @Test
    void save_isIdempotent() {
        Observation trigger = new Observation("t1", "triggerType", "triggerFqn", Map.of());
        Observation action = new Observation("a1", "actionType", "actionFqn", Map.of());
        var identifiedReaction = new Reaction("system0","component4", "reaction1", trigger, List.of(action), ZonedDateTime.now());

        reactionRepository.save(identifiedReaction);
        reactionRepository.save(identifiedReaction);
        reactionRepository.save(identifiedReaction);

        var foundReaction = reactionRepository.findByComponentAndReactionId("component4", "reaction1");
        assertThat(foundReaction)
                .isPresent();
        Reaction reaction = foundReaction.get();
        assertThat(reaction)
                .isEqualTo(identifiedReaction);
    }

    @Test
    void save_triggerId_isSaved() {
        Observation trigger = new Observation("t1", "triggerType", "triggerFqn", Map.of());
        var identifiedReaction = new Reaction("system0","component5", "reaction1", trigger, List.of(), ZonedDateTime.now());

        reactionRepository.save(identifiedReaction);

        Optional<ReactionEntity> entity = jpaReactionRepository.findByComponentAndReactionId("component5", "reaction1");
        assertThat(entity).isPresent();
        assertThat(entity.get().getTriggerId()).isEqualTo("t1");
    }

    @Test
    void save_actionId_isSaved() {
        Observation action = new Observation("a1", "actionType", "actionFqn", Map.of());
        var identifiedReaction = new Reaction("system0","component0", "#action0", null, List.of(action), ZonedDateTime.now());

        reactionRepository.save(identifiedReaction);

        Optional<ReactionEntity> entity = jpaReactionRepository.findByComponentAndReactionId("component0", "#action0");
        assertThat(entity).isPresent();
        assertThat(entity.get().getActions().getFirst().getActionId()).isEqualTo("a1");
    }

    @Test
    void save_triggerAndActionIds_areSaved() {
        Observation trigger = new Observation("t1", "triggerType", "triggerFqn", Map.of());
        Observation action = new Observation("a1", "actionType", "actionFqn", Map.of());
        var identifiedReaction = new Reaction("system0","component0", "reaction3", trigger, List.of(action), ZonedDateTime.now());

        reactionRepository.save(identifiedReaction);

        Optional<ReactionEntity> entity = jpaReactionRepository.findByComponentAndReactionId("component0", "reaction3");
        assertThat(entity).isPresent();
        assertThat(entity.get().getActions().getFirst().getActionId()).isEqualTo("a1");
        assertThat(entity.get().getTriggerId()).isEqualTo("t1");
    }

    @Test
    void save_reusesExistingInterface() {
        Observation trigger1 = new Observation("t1", "sharedType", "sharedFqn", Map.of());
        Observation action1 = new Observation("a1", "sharedType", "sharedFqn", Map.of());
        Reaction reaction1 = new Reaction("system0", "componentX", "reactionX1", trigger1, List.of(action1), ZonedDateTime.now());

        Observation trigger2 = new Observation("t2", "sharedType", "sharedFqn", Map.of());
        Observation action2 = new Observation("a2", "sharedType", "sharedFqn", Map.of());
        Reaction reaction2 = new Reaction("system0", "componentX", "reactionX2", trigger2, List.of(action2), ZonedDateTime.now());

        reactionRepository.save(reaction1);
        reactionRepository.save(reaction2);

        List<InterfaceEntity> interfaces = jpaInterfaceRepository.findAll();
        assertThat(interfaces)
                .hasSize(1)
                .first()
                .satisfies(i -> {
                    assertThat(i.getType()).isEqualTo("sharedType");
                    assertThat(i.getFqn()).isEqualTo("sharedFqn");
                });
    }

    @Test
    void save_createsInterfaceEntity() {
        Observation trigger = new Observation("t1", "newType", "newFqn", Map.of());
        Observation action = new Observation("a1", "newType", "newFqn", Map.of());
        Reaction reaction = new Reaction("system0", "componentY", "reactionY", trigger, List.of(action), ZonedDateTime.now());

        reactionRepository.save(reaction);

        Optional<InterfaceEntity> interfaceEntity = jpaInterfaceRepository.findByTypeAndFqn("newType", "newFqn");
        assertThat(interfaceEntity).isPresent();
    }

    @Test
    void save_doesNotDuplicateInterface() {
        Observation trigger = new Observation("t1", "dupType", "dupFqn", Map.of());
        Observation action = new Observation("a1", "dupType", "dupFqn", Map.of());
        Reaction reaction = new Reaction("system0", "componentD", "reactionD", trigger, List.of(action), ZonedDateTime.now());

        reactionRepository.save(reaction);
        reactionRepository.save(reaction); // idempotent
        List<InterfaceEntity> interfaces = jpaInterfaceRepository.findAll();
        assertThat(interfaces).hasSize(1);
    }

    @Test
    void save_triggerWithNullFields_skipsInterfaceResolution() {
        // trigger has null type and fqn — the guard condition
        // "trigger.type() != null && trigger.fqn() != null" must prevent interface resolution
        Observation triggerWithNullType = new Observation("t1", null, null, Map.of());
        Reaction reaction = new Reaction("system0", "componentNull", "reactionNullTrigger",
                triggerWithNullType, List.of(), ZonedDateTime.now());

        reactionRepository.save(reaction);

        // no interface must have been looked up or inserted
        verify(jpaInterfaceRepository, never()).findByTypeAndFqn(anyString(), anyString());
        verify(jpaInterfaceRepository, never()).insertIfNotExists(anyString(), anyString());

        // reaction is saved but has no triggerInterface
        Optional<ReactionEntity> entity = jpaReactionRepository.findByComponentAndReactionId("componentNull", "reactionNullTrigger");
        assertThat(entity).isPresent();
        assertThat(entity.get().getTriggerInterface()).isNull();
    }

    @Test
    void save_nullObservation_skipsProps() {
        // trigger is null → saveProps(reactionId, null, true) must be a no-op
        Observation action = new Observation("a1", "actionType", "actionFqn", Map.of());
        Reaction reaction = new Reaction("system0", "componentNullObs", "reactionNullObs",
                null, List.of(action), ZonedDateTime.now());

        // must not throw
        reactionRepository.save(reaction);

        Optional<ReactionEntity> entity = jpaReactionRepository.findByComponentAndReactionId("componentNullObs", "reactionNullObs");
        assertThat(entity).isPresent();
        assertThat(entity.get().getTriggerInterface()).isNull();
    }

    @Test
    void save_emptyProps_skipsProps() {
        // both trigger and action have empty props → saveProps must be a no-op (no ObservationProperty rows)
        Observation trigger = new Observation("t1", "triggerType", "triggerFqn", Map.of());
        Observation action = new Observation("a1", "actionType", "actionFqn", Map.of());
        Reaction reaction = new Reaction("system0", "componentEmptyProps", "reactionEmptyProps",
                trigger, List.of(action), ZonedDateTime.now());

        reactionRepository.save(reaction);

        Optional<ReactionEntity> entity = jpaReactionRepository.findByComponentAndReactionId("componentEmptyProps", "reactionEmptyProps");
        assertThat(entity).isPresent();
        // no props must have been stored
        assertThat(entity.get().getId()).isNotNull();
        long propCount = jpaObservationPropertiesRepository
                .findByReactionTriggerFk(entity.get().getId()).count();
        assertThat(propCount).isZero();
    }

    @Test
    void resolveInterface_throwsIllegalStateException_whenInterfaceNotFoundAfterInsert() {
        // Simulate insertIfNotExists succeeding silently but findByTypeAndFqn returning empty
        // (e.g. a bug or race condition where the row disappeared after insert)
        doNothing().when(jpaInterfaceRepository).insertIfNotExists(anyString(), anyString());

        Observation trigger = new Observation("t1", "ghostType", "ghostFqn", Map.of());
        Reaction reaction = new Reaction("system0", "componentGhost", "reactionGhost",
                trigger, List.of(), ZonedDateTime.now());

        assertThatThrownBy(() -> reactionRepository.save(reaction))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Interface not found after insert")
                .hasMessageContaining("ghostType")
                .hasMessageContaining("ghostFqn");
    }

    @Test
    void save_httpRequestAndUnknownObservationTypes_withLongFqns() {
        // An FQN of 1000 characters, beyond the former 255, and an id that is longer still: the id embeds the FQN
        String longPattern = "/api/" + "x".repeat(1000 - "order-service GET /api/".length());
        String longFqn = "order-service GET " + longPattern;
        assertThat(longFqn).hasSize(1000);
        Observation httpTrigger = new Observation("http_request:" + longFqn.replace(":", "%3A") + ":with%3Aencoded%3Acolons",
                "http_request", longFqn, Map.of());
        Observation httpAction = new Observation("http_request:stock-service PUT /api/stock/{id}", "http_request",
                "stock-service PUT /api/stock/{id}", Map.of());
        Observation unknownTypeAction = new Observation("scheduled:nightly-job", "scheduled", "nightly-job", Map.of());
        Observation eventAction = new Observation("event:OrderCreated", "event", "OrderCreated", Map.of());
        var identifiedReaction = new Reaction("system0", "component0", "reactionWithHttp", httpTrigger,
                List.of(httpAction, unknownTypeAction, eventAction), ZonedDateTime.now());

        reactionRepository.save(identifiedReaction);

        assertThat(reactionRepository.findByComponentAndReactionId("component0", "reactionWithHttp"))
                .contains(identifiedReaction);
    }

    @Test
    void save_reactionTriggeredByAnHttpRequest_withTheLongestReactionId() {
        // An FQN of 512 characters, the longest the library reports, with every character encoded as three in the id
        String longestFqn = ":".repeat(512);
        String longestTriggerId = "http_request:" + "%3A".repeat(512);
        Observation httpTrigger = new Observation(longestTriggerId, "http_request", longestFqn, Map.of());
        Observation eventAction = new Observation("event:OrderCreated", "event", "OrderCreated", Map.of());
        // The id of a reaction with a trigger and actions: the id of the trigger, "#" and the MD5 hash of the action ids
        String longestReactionId = longestTriggerId + "#" + "0123456789abcdef".repeat(2);
        assertThat(longestReactionId).hasSize(1582);
        var withActions = new Reaction("system0", "component0", longestReactionId, httpTrigger,
                List.of(eventAction), ZonedDateTime.now());
        // The id of a reaction with a trigger only is the id of the trigger
        var triggerOnly = new Reaction("system0", "component0", longestTriggerId, httpTrigger,
                List.of(), ZonedDateTime.now());

        reactionRepository.save(withActions);
        reactionRepository.save(triggerOnly);

        // then: both are read from the database with their ids unchanged
        entityManager.flush();
        entityManager.clear();
        Reaction storedWithActions = reactionRepository
                .findByComponentAndReactionId("component0", longestReactionId).orElseThrow();
        assertThat(storedWithActions.reactionId()).isEqualTo(longestReactionId);
        assertThat(storedWithActions.trigger()).isEqualTo(httpTrigger);
        assertThat(storedWithActions.actions()).containsExactly(eventAction);
        Reaction storedTriggerOnly = reactionRepository
                .findByComponentAndReactionId("component0", longestTriggerId).orElseThrow();
        assertThat(storedTriggerOnly.reactionId()).isEqualTo(longestTriggerId);
        assertThat(storedTriggerOnly.trigger()).isEqualTo(httpTrigger);
        assertThat(storedTriggerOnly.actions()).isEmpty();
    }

    /**
     * Component and reaction id together have to fit into one entry of the unique index on both, which PostgreSQL
     * limits to about 2700 bytes. PostgreSQL compresses long values of an index: an id of repeated characters fits
     * whatever its length, so this id is one that does not compress.
     */
    @Test
    void save_longestReactionIdThatDoesNotCompress_withALongComponentName_fitsTheUniqueIndex() {
        String longComponent = incompressibleText(1000, 1);
        String longestTriggerId = "http_request:" + incompressibleText(3 * 512, 2);
        String longestReactionId = longestTriggerId + "#" + incompressibleText(32, 3);
        assertThat(longestReactionId).hasSize(1582);
        Observation httpTrigger = new Observation(longestTriggerId, "http_request", "order-service POST /api/orders", Map.of());
        Observation eventAction = new Observation("event:OrderCreated", "event", "OrderCreated", Map.of());

        reactionRepository.save(new Reaction("system0", longComponent, longestReactionId, httpTrigger,
                List.of(eventAction), ZonedDateTime.now()));

        entityManager.flush();
        entityManager.clear();
        assertThat(reactionRepository.findByComponentAndReactionId(longComponent, longestReactionId))
                .map(Reaction::reactionId).contains(longestReactionId);
    }

    /**
     * @return letters and digits without a pattern a compression could use, the same for the same seed
     */
    private static String incompressibleText(int length, long seed) {
        String alphabet = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789";
        StringBuilder text = new StringBuilder(length);
        long state = seed;
        for (int i = 0; i < length; i++) {
            // A linear congruential generator: deterministic, and good enough to leave nothing to compress
            state = state * 6364136223846793005L + 1442695040888963407L;
            text.append(alphabet.charAt((int) ((state >>> 33) % alphabet.length())));
        }
        return text.toString();
    }
}
