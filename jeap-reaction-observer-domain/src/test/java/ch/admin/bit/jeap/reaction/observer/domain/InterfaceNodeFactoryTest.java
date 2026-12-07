package ch.admin.bit.jeap.reaction.observer.domain;

import ch.admin.bit.jeap.reaction.observer.domain.models.graph.GenericInterface;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.HttpOperation;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.Interface;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.Message;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.SemanticType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;

class InterfaceNodeFactoryTest {

    private final ReactionObserverMetrics metrics = mock(ReactionObserverMetrics.class);
    private final InterfaceNodeFactory factory = new InterfaceNodeFactory(metrics);

    @Test
    void create_event_isAMessage() {
        assertThat(factory.create(1, "event", "OrderCreated"))
                .isEqualTo(new Message(1, "OrderCreated", null, SemanticType.EVENT));
    }

    @Test
    void create_commandWithVariant_isAMessageWithTheVariant_ignoringTheCaseOfTheType() {
        assertThat(factory.create(2, "COMMAND", "ShipOrder/express"))
                .isEqualTo(new Message(2, "COMMAND", "ShipOrder/express", "ShipOrder", "express",
                        SemanticType.COMMAND));
    }

    @Test
    void create_messageWithFurtherSegments_isSplitAsBefore() {
        assertThat(factory.create(3, "event", "Type/variant/ignored"))
                .isEqualTo(new Message(3, "event", "Type/variant/ignored", "Type", "variant", SemanticType.EVENT));
    }

    @Test
    void create_topicPrefixedMessage_hasTheFqnWithoutThePrefix_andTheTopic() {
        assertThat(factory.create(4, "event", "orders%3Aeu:OrderCreated/eu", "orders:eu"))
                .isEqualTo(new Message(4, "event", "OrderCreated/eu", "OrderCreated", "eu", SemanticType.EVENT,
                        "orders:eu"));
        assertThat(factory.create(5, "event", ":OrderCreated", ""))
                .isEqualTo(new Message(5, "event", "OrderCreated", "OrderCreated", null, SemanticType.EVENT));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "/eu"})
    void create_unparsablePrefixedMessage_keepsOnlyTheReportedFqn(String fqn) {
        assertThat(factory.create(41, "event", "orders:" + fqn, "orders"))
                .isEqualTo(new GenericInterface(41, "event", fqn));
        verify(metrics).unparsableInterface("event");
    }

    @Test
    void create_everyKindOfInterface_keepsTheTypeAndFqnAsReported() {
        assertThat(factory.create(11, "event", "OrderCreated/eu"))
                .returns("event", Interface::type)
                .returns("OrderCreated/eu", Interface::fqn);
        assertThat(factory.create(12, "HTTP_REQUEST", "order-service GET /api/orders/{}"))
                .isInstanceOf(HttpOperation.class)
                .returns("HTTP_REQUEST", Interface::type)
                .returns("order-service GET /api/orders/{}", Interface::fqn);
        assertThat(factory.create(13, "scheduled", "nightly-job"))
                .returns("scheduled", Interface::type)
                .returns("nightly-job", Interface::fqn);
    }

    @Test
    void create_httpRequest_isAnHttpOperation_splitAtTheFirstTwoSpaces() {
        assertThat(factory.create(4, "http_request", "order-service GET /api/orders/{id} with space"))
                .isEqualTo(new HttpOperation(4, "order-service", "GET", "/api/orders/{id} with space"));
        verifyNoInteractions(metrics);
    }

    /**
     * An operation the caller named, because the called service did not: the provider starts with {@code //} and
     * is where the call went. It is split like any other operation, whatever follows the {@code //}.
     */
    @Test
    void create_httpRequestNamedByTheCaller_isAnHttpOperation_withWhereTheCallWentAsProvider() {
        assertThat(factory.create(14, "http_request", "//foo.bar.admin.ch POST /{*}"))
                .isEqualTo(new HttpOperation(14, "//foo.bar.admin.ch", "POST", "/{*}"));
        assertThat(factory.create(15, "http_request", "//foo.bar.admin.ch:8443/foo-service GET /{*}"))
                .isEqualTo(new HttpOperation(15, "//foo.bar.admin.ch:8443/foo-service", "GET", "/{*}"));
        verifyNoInteractions(metrics);
    }

    @Test
    void create_unknownType_isAGenericInterface_andNotCountedAsUnparsable() {
        assertThat(factory.create(5, "scheduled", "nightly-job"))
                .isEqualTo(new GenericInterface(5, "scheduled", "nightly-job"));
        verifyNoInteractions(metrics);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "order-service", "order-service GET", " GET /api", "order-service  /api", "",
            // A stray space right after METHOD or at the end must be rejected the same way as one before METHOD,
            // instead of leaking into the path as a leading or trailing space
            "order-service GET  /api/orders", "order-service GET /api/orders "})
    void create_unparsableHttpRequest_isAGenericInterface_andCounted(String fqn) {
        assertThat(factory.create(6, "http_request", fqn))
                .isEqualTo(new GenericInterface(6, "http_request", fqn));
        verify(metrics).unparsableInterface("http_request");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "/variant"})
    void create_unparsableMessage_isAGenericInterface_andCounted(String fqn) {
        assertThat(factory.create(7, "event", fqn))
                .isEqualTo(new GenericInterface(7, "event", fqn));
        verify(metrics).unparsableInterface("event");
    }

    /** The metrics have a counter for each of these types, and are never to be called with another one. */
    @Test
    void create_unparsable_isCountedForEveryTypeWithAParser() {
        long id = 20;
        for (String type : InterfaceNodeFactory.PARSED_TYPES) {
            assertThat(factory.create(id, type, null)).isEqualTo(new GenericInterface(id, type, null));
            verify(metrics).unparsableInterface(type);
            id++;
        }
        verifyNoMoreInteractions(metrics);
    }

    @Test
    void create_unparsable_isCountedOncePerInterface_notOnEveryGraphRefresh() {
        factory.create(8, "http_request", "garbage");
        factory.create(8, "http_request", "garbage");
        factory.create(9, "HTTP_REQUEST", "other-garbage");

        verify(metrics).unparsableInterface("http_request");
        verify(metrics).unparsableInterface("HTTP_REQUEST");
        verifyNoMoreInteractions(metrics);
    }

    @Test
    void create_nullType_isAGenericInterface() {
        assertThat(factory.create(10, null, "something"))
                .isEqualTo(new GenericInterface(10, null, "something"));
    }
}
