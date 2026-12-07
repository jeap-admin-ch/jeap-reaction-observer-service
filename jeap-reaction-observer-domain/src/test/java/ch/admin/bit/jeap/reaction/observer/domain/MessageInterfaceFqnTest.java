package ch.admin.bit.jeap.reaction.observer.domain;

import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

class MessageInterfaceFqnTest {
    @Test
    void rejectsMissingMessageFqnInsteadOfEncodingTheWordNull() {
        assertThatNullPointerException().isThrownBy(() -> MessageInterfaceFqn.encode("orders", null))
                .withMessage("messageFqn");
    }

    @Test
    void topicAndOriginalFqnRoundTripWithoutCollisions() {
        for (String topic : new String[]{"orders", "unknown", "", "a:b", "a%3Ab"}) {
            String fqn = MessageInterfaceFqn.encode(topic, "namespace:OrderCreated/eu");
            assertThat(MessageInterfaceFqn.topic(fqn)).isEqualTo(topic);
            assertThat(MessageInterfaceFqn.messageFqn(fqn)).isEqualTo("namespace:OrderCreated/eu");
        }
        assertThat(MessageInterfaceFqn.encode(null, "OrderCreated")).isEqualTo(":OrderCreated");
        assertThat(MessageInterfaceFqn.encode("a:b", "OrderCreated"))
                .isNotEqualTo(MessageInterfaceFqn.encode("a%3Ab", "OrderCreated"));
    }

    @Test
    void unknownTopicIsDifferentFromATopicNamedUnknown() {
        assertThat(MessageInterfaceFqn.encode("", "OrderCreated"))
                .isNotEqualTo(MessageInterfaceFqn.encode("unknown", "OrderCreated"));
        assertThat(MessageInterfaceFqn.topic("OrderCreated/eu")).isNull();
        assertThat(MessageInterfaceFqn.messageFqn("OrderCreated/eu")).isEqualTo("OrderCreated/eu");
    }
}
