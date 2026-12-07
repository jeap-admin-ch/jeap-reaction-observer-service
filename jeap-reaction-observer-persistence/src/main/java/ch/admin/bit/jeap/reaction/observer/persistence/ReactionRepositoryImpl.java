package ch.admin.bit.jeap.reaction.observer.persistence;

import ch.admin.bit.jeap.reaction.observer.domain.ReactionRepository;
import ch.admin.bit.jeap.reaction.observer.domain.MessageInterfaceFqn;
import ch.admin.bit.jeap.reaction.observer.domain.models.Observation;
import ch.admin.bit.jeap.reaction.observer.domain.models.Reaction;
import ch.admin.bit.jeap.reaction.observer.domain.models.RegisteredInterface;
import ch.admin.bit.jeap.reaction.observer.domain.models.RegisteredObservation;
import ch.admin.bit.jeap.reaction.observer.domain.models.RegisteredReaction;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

@RequiredArgsConstructor
class ReactionRepositoryImpl implements ReactionRepository {

    private final JpaReactionRepository jpaReactionRepository;
    private final JpaObservationPropertiesRepository jpaObservationPropertiesRepository;
    private final JpaInterfaceRepository jpaInterfaceRepository;
    private final JdbcTemplate jdbcTemplate;

    @Transactional
    @Override
    public void save(Reaction reaction) {
        // Held until commit: activation waits for legacy-mode writes and subsequent writes see the new state.
        boolean topicIdentityEnabled = topicIdentityEnabled();
        int updatedReactions = jpaReactionRepository.updateLastIdentifiedByModelVersion(
                reaction.component(), reaction.reactionId(), reaction.reactionModelVersion());
        if (updatedReactions > 0) {
            return;
        }

        Observation trigger = reaction.trigger();

        var builder = ReactionEntity.builder()
                .system(reaction.system())
                .component(reaction.component())
                .reactionId(reaction.reactionId())
                .identifiedAt(reaction.identifiedAt())
                .lastIdentifiedByModelVersion(reaction.reactionModelVersion());

        if (trigger != null && trigger.id() != null && trigger.type() != null && trigger.fqn() != null) {
            builder.triggerId(trigger.id());
            builder.triggerInterface(resolveInterface(trigger, topicIdentityEnabled));
        }

        ReactionEntity reactionEntity = builder.build();

        for (Observation action : reaction.actions()) {
            ActionEntity actionEntity = ActionEntity.builder()
                    .reaction(reactionEntity)
                    .actionId(action.id())
                    .actionInterface(resolveInterface(action, topicIdentityEnabled))
                    .build();
            reactionEntity.addAction(actionEntity);
        }

        Long reactionId = jpaReactionRepository.save(reactionEntity).getId();
        saveProps(reactionId, trigger, true);

        for (ActionEntity actionEntity : reactionEntity.getActions()) {
            reaction.actions().stream()
                    .filter(action -> action.id().equals(actionEntity.getActionId()))
                    .findFirst()
                    .ifPresent(action -> saveProps(actionEntity.getId(), action, false));
        }
    }


    private void saveProps(Long reactionId, Observation observation, boolean isTrigger) {
        if (observation == null || observation.props() == null || observation.props().isEmpty()) {
            return;
        }

        observation.props().forEach((key, value) -> {
            ObservationProperty.ObservationPropertyBuilder builder = ObservationProperty.builder()
                    .key(key)
                    .value(value);
            if (isTrigger) {
                builder.reactionTriggerFk(reactionId);
            } else {
                builder.actionFk(reactionId);
            }
            jpaObservationPropertiesRepository.save(builder.build());
        });
    }

    @Override
    @Transactional
    public Optional<Reaction> findByComponentAndReactionId(String component, String reactionId) {
        boolean enabled = topicIdentityEnabled();
        return jpaReactionRepository.findByComponentAndReactionId(component, reactionId)
                .map(entity -> {
                    List<Observation> actions = entity.getActions().stream().map(
                            actionEntity -> new Observation(
                                    actionEntity.getActionId(),
                                    actionEntity.getActionInterface().getType(),
                                    observationFqn(actionEntity.getActionInterface(), enabled),
                                    loadProps(actionEntity.getId(), false)
                            )).collect(Collectors.toList());

                    Observation trigger = null;
                    if (entity.getTriggerInterface() != null) {
                        trigger = new Observation(
                                entity.getTriggerId(),
                                entity.getTriggerInterface().getType(),
                                observationFqn(entity.getTriggerInterface(), enabled),
                                loadProps(entity.getId(), true)
                        );
                    }

                    return new Reaction(
                            entity.getSystem(),
                            entity.getComponent(),
                            entity.getReactionId(),
                            trigger,
                            actions,
                            entity.getIdentifiedAt(),
                            entity.getLastIdentifiedByModelVersion()
                    );
                });
    }


    private Map<String, String> loadProps(Long reactionId, boolean isTrigger) {
        if (isTrigger) {
            return jpaObservationPropertiesRepository.findByReactionTriggerFk(reactionId)
                    .collect(Collectors.toMap(ObservationProperty::getKey, ObservationProperty::getValue));
        } else {
            return jpaObservationPropertiesRepository.findByActionFk(reactionId)
                    .collect(Collectors.toMap(ObservationProperty::getKey, ObservationProperty::getValue));
        }
    }

    private InterfaceEntity resolveInterface(Observation observation, boolean topicIdentityEnabled) {
        String type = observation.type();
        String fqn = observation.fqn();
        if (topicIdentityEnabled && MessageInterfaceFqn.isMessage(type)) {
            String topic = observation.props() == null ? null : observation.props().get("topic");
            fqn = MessageInterfaceFqn.encode(topic, fqn);
        }
        return resolveInterface(type, fqn);
    }

    private InterfaceEntity resolveInterface(String type, String fqn) {
        return jpaInterfaceRepository.findByTypeAndFqn(type, fqn)
                .orElseGet(() -> {
                    jpaInterfaceRepository.insertIfNotExists(type, fqn);
                    return jpaInterfaceRepository.findByTypeAndFqn(type, fqn)
                            .orElseThrow(() -> new IllegalStateException(
                                    "Interface not found after insert: type=%s, fqn=%s".formatted(type, fqn)));
                });
    }

    private boolean topicIdentityEnabled() {
        return Boolean.TRUE.equals(jdbcTemplate.queryForObject(
                "SELECT enabled FROM topic_identity_state WHERE id = 1 FOR SHARE", Boolean.class));
    }

    private static String observationFqn(InterfaceEntity observed, boolean enabled) {
        return enabled && MessageInterfaceFqn.isMessage(observed.getType())
                ? MessageInterfaceFqn.messageFqn(observed.getFqn()) : observed.getFqn();
    }

    @Override
    @Transactional
    public List<RegisteredReaction> findAllRegistered() {
        boolean enabled = topicIdentityEnabled();
        return jpaReactionRepository.findAllWithActions().stream()
                .map(entity -> toRegisteredReaction(entity, enabled))
                .toList();
    }

    private static RegisteredReaction toRegisteredReaction(ReactionEntity entity, boolean enabled) {
        InterfaceEntity triggerInterface = entity.getTriggerInterface();
        RegisteredObservation trigger = triggerInterface == null
                ? null
                : toRegisteredObservation(entity.getTriggerId(), triggerInterface, enabled);
        List<RegisteredObservation> actions = entity.getActions().stream()
                .map(action -> toRegisteredObservation(action.getActionId(), action.getActionInterface(), enabled))
                .toList();
        return new RegisteredReaction(entity.getId(), entity.getSystem(), entity.getComponent(),
                entity.getLastIdentifiedByModelVersion(), trigger, actions);
    }

    private static RegisteredObservation toRegisteredObservation(String observationId, InterfaceEntity observed, boolean enabled) {
        return new RegisteredObservation(observationId,
                new RegisteredInterface(observed.getId(), observed.getType(), observed.getFqn(),
                        enabled && MessageInterfaceFqn.isMessage(observed.getType()) ? MessageInterfaceFqn.topic(observed.getFqn()) : null));
    }
}
