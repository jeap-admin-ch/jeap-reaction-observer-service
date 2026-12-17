package ch.admin.bit.jeap.reaction.observer.web;

import org.springframework.test.context.TestPropertySource;

/**
 * Without Kafka, but with the complete configuration of jEAP Messaging an instance may keep from when it consumed
 * from Kafka, pointing at a broker and a schema registry that do not exist: nothing tries to connect to them.
 */
@TestPropertySource(properties = {
        "jeap.messaging.kafka.bootstrap-servers=localhost:1",
        "jeap.messaging.kafka.schema-registry-url=http://localhost:1",
        "jeap.messaging.kafka.username=user",
        "jeap.messaging.kafka.password=secret",
        "jeap.messaging.kafka.security-protocol=SASL_PLAINTEXT",
        "jeap.messaging.kafka.system-name=jeap",
        "jeap.messaging.kafka.error-topic-name=message-processing-failed"})
class WithoutKafkaWithMessagingConfigurationIT extends WithoutKafkaTestBase {
}
