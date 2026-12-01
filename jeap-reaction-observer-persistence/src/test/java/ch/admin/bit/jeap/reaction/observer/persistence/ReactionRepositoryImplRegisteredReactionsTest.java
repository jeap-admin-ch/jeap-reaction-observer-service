package ch.admin.bit.jeap.reaction.observer.persistence;

import ch.admin.bit.jeap.reaction.observer.domain.ReactionRepository;
import ch.admin.bit.jeap.reaction.observer.domain.ReactionObserverMetrics;
import ch.admin.bit.jeap.reaction.observer.domain.models.RegisteredInterface;
import ch.admin.bit.jeap.reaction.observer.domain.models.RegisteredObservation;
import ch.admin.bit.jeap.reaction.observer.domain.models.RegisteredReaction;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.ZonedDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ContextConfiguration(classes = PersistenceAutoConfiguration.class)
@MockitoBean(types = ReactionObserverMetrics.class)
class ReactionRepositoryImplRegisteredReactionsTest extends PostgresTestContainerBase {

    @Autowired
    private JpaReactionRepository jpaReactionRepository;

    @Autowired
    private JpaInterfaceRepository jpaInterfaceRepository;

    @Autowired
    private ReactionRepository reactionRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void findAllRegistered_aReactionWithATriggerOnly() {
        InterfaceEntity triggerInterface = jpaInterfaceRepository.save(new InterfaceEntity("EVENT", "trigger/only"));
        ReactionEntity reaction = jpaReactionRepository.save(ReactionEntity.builder()
                .system("systemT")
                .component("componentT")
                .reactionId("reactionTriggerOnly")
                .triggerId("t1")
                .triggerInterface(triggerInterface)
                .identifiedAt(ZonedDateTime.now())
                .lastIdentifiedByModelVersion(1)
                .build());

        assertThat(registeredReaction(reaction.getId())).isEqualTo(
                new RegisteredReaction(reaction.getId(), "systemT", "componentT", 1,
                        new RegisteredObservation("t1",
                                new RegisteredInterface(triggerInterface.getId(), "EVENT", "trigger/only")),
                        List.of()));
    }

    @Test
    void findAllRegistered_aReactionWithoutATrigger() {
        InterfaceEntity actionInterface = jpaInterfaceRepository.save(new InterfaceEntity("COMMAND", "action/only"));
        ReactionEntity reaction = ReactionEntity.builder()
                .system("systemA")
                .component("componentA")
                .reactionId("reactionActionOnly")
                .identifiedAt(ZonedDateTime.now())
                .lastIdentifiedByModelVersion(1)
                .build();
        reaction.addAction(ActionEntity.builder()
                .reaction(reaction)
                .actionId("a1")
                .actionInterface(actionInterface)
                .build());
        long reactionId = jpaReactionRepository.save(reaction).getId();

        RegisteredReaction registered = registeredReaction(reactionId);

        assertThat(registered).isEqualTo(new RegisteredReaction(reactionId, "systemA", "componentA", 1, null,
                List.of(new RegisteredObservation("a1",
                        new RegisteredInterface(actionInterface.getId(), "COMMAND", "action/only")))));
        assertThat(registered.hasTrigger()).isFalse();
    }

    /**
     * The interface of an observation is as it is stored, with its id: also the one of a type the service does not
     * know and the one with an FQN it cannot parse. What node each of them is in the graph is not decided here.
     */
    @Test
    void findAllRegistered_everyObservationWithItsIdAndTheInterfaceItRefersTo_whateverTheTypeOfTheInterface() {
        InterfaceEntity httpTrigger = jpaInterfaceRepository.save(
                new InterfaceEntity("http_request", "order-service POST /api/orders"));
        InterfaceEntity eventAction = jpaInterfaceRepository.save(new InterfaceEntity("event", "OrderCreated"));
        InterfaceEntity httpAction = jpaInterfaceRepository.save(
                new InterfaceEntity("http_request", "stock-service PUT /api/stock/{id}"));
        InterfaceEntity unknownTypeAction = jpaInterfaceRepository.save(new InterfaceEntity("scheduled", "nightly-job"));
        InterfaceEntity unparsableAction = jpaInterfaceRepository.save(
                new InterfaceEntity("http_request", "not-an-http-operation"));

        ReactionEntity reaction = ReactionEntity.builder()
                .system("systemH")
                .component("componentH")
                .reactionId("reactionWithHttp")
                .triggerId("http_request:order-service POST /api/orders")
                .triggerInterface(httpTrigger)
                .identifiedAt(ZonedDateTime.now())
                .lastIdentifiedByModelVersion(2)
                .build();
        // The same message on two topics: two actions with ids of their own that refer to one interface
        reaction.addAction(action(reaction, "event:OrderCreated&topic=x", eventAction));
        reaction.addAction(action(reaction, "event:OrderCreated&topic=y", eventAction));
        reaction.addAction(action(reaction, "http_request:stock-service PUT /api/stock/{id}", httpAction));
        reaction.addAction(action(reaction, "scheduled:nightly-job", unknownTypeAction));
        reaction.addAction(action(reaction, "http_request:not-an-http-operation", unparsableAction));
        long reactionId = jpaReactionRepository.save(reaction).getId();

        RegisteredReaction registered = registeredReaction(reactionId);

        assertThat(registered.system()).isEqualTo("systemH");
        assertThat(registered.component()).isEqualTo("componentH");
        assertThat(registered.lastIdentifiedByModelVersion()).isEqualTo(2);
        assertThat(registered.trigger()).isEqualTo(
                new RegisteredObservation("http_request:order-service POST /api/orders", interfaceOf(httpTrigger)));
        RegisteredInterface orderCreated = interfaceOf(eventAction);
        assertThat(registered.actions()).containsExactlyInAnyOrder(
                new RegisteredObservation("event:OrderCreated&topic=x", orderCreated),
                new RegisteredObservation("event:OrderCreated&topic=y", orderCreated),
                new RegisteredObservation("http_request:stock-service PUT /api/stock/{id}", interfaceOf(httpAction)),
                new RegisteredObservation("scheduled:nightly-job", interfaceOf(unknownTypeAction)),
                new RegisteredObservation("http_request:not-an-http-operation", interfaceOf(unparsableAction)));
        assertThat(orderCreated)
                .isEqualTo(new RegisteredInterface(eventAction.getId(), "event", "OrderCreated"));
        assertThat(registered.trigger().interfaceType()).isEqualTo("http_request");
    }

    /**
     * Stored with plain SQL in an order that is neither the one of the ids nor its reverse: without an order, the
     * database hands the rows out as they are stored or, from a hash join, the last one first.
     */
    @Test
    void findAllRegistered_theActionsOfAReactionInTheOrderOfTheirIds() {
        jdbcTemplate.update("insert into interface (id, type, fqn) values (990001, 'event', 'ordered/first')");
        jdbcTemplate.update("insert into interface (id, type, fqn) values (990002, 'event', 'ordered/second')");
        jdbcTemplate.update("""
                insert into reaction (id, system, component, reaction_id, identified_at,
                                      last_identified_by_model_version)
                values (990000, 'systemO', 'componentO', 'reactionOrdered', now(), 1)""");
        jdbcTemplate.update("""
                insert into action (id, reaction_id, action_id, interface_id)
                values (990020, 990000, 'second', 990002)""");
        jdbcTemplate.update("""
                insert into action (id, reaction_id, action_id, interface_id)
                values (990010, 990000, 'first', 990001)""");
        jdbcTemplate.update("""
                insert into action (id, reaction_id, action_id, interface_id)
                values (990030, 990000, 'third', 990001)""");

        assertThat(registeredReaction(990000).actions())
                .extracting(RegisteredObservation::observationId)
                .containsExactly("first", "second", "third");
    }

    /** Looked up by its id: the database is shared with the other tests of the module. */
    private RegisteredReaction registeredReaction(long id) {
        return reactionRepository.findAllRegistered().stream()
                .filter(reaction -> reaction.id() == id)
                .findFirst()
                .orElseThrow();
    }

    private static RegisteredInterface interfaceOf(InterfaceEntity stored) {
        return new RegisteredInterface(stored.getId(), stored.getType(), stored.getFqn());
    }

    private static ActionEntity action(ReactionEntity reaction, String actionId, InterfaceEntity actionInterface) {
        return ActionEntity.builder()
                .reaction(reaction)
                .actionId(actionId)
                .actionInterface(actionInterface)
                .build();
    }
}
