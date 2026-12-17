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

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@RequiredArgsConstructor
class ReactionRepositoryImpl implements ReactionRepository {

    private final JpaReactionRepository jpaReactionRepository;
    private final JpaActionRepository jpaActionRepository;
    private final JpaObservationPropertiesRepository jpaObservationPropertiesRepository;
    private final JpaInterfaceRepository jpaInterfaceRepository;
    private final ReactionInserter reactionInserter;

    @Transactional
    @Override
    public void save(Reaction reaction) {
        saveAll(List.of(reaction));
    }

    /**
     * Takes its locks in one order whatever the order of the given reactions, so that concurrent calls wait for each
     * other instead of deadlocking: first the known reactions it updates, then the interfaces of the unknown ones by
     * type and FQN, then the unknown reactions it creates. The reactions are processed by component and reaction id.
     * <p>
     * A deadlock remains possible in one case: a reaction another transaction creates in the meantime, which this
     * call then updates after it has created interfaces. PostgreSQL detects it and fails one of the transactions,
     * which can be repeated.
     */
    @Transactional
    @Override
    public void saveAll(List<Reaction> reactions) {
        List<Reaction> unknown = reactions.stream()
                .sorted(Comparator.comparing(Reaction::component).thenComparing(Reaction::reactionId))
                .filter(reaction -> !updateModelVersion(reaction))
                .toList();
        if (unknown.isEmpty()) {
            return;
        }
        Map<InterfaceKey, InterfaceEntity> interfaces = resolveInterfaces(unknown);
        unknown.forEach(reaction -> create(reaction, interfaces));
        // The reactions are inserted with JDBC and their actions by JPA: written now, a read of a reaction in the
        // same transaction finds its actions
        jpaActionRepository.flush();
    }

    private void create(Reaction reaction, Map<InterfaceKey, InterfaceEntity> interfaces) {
        Observation trigger = hasTrigger(reaction) ? reaction.trigger() : null;
        InterfaceEntity triggerInterface = trigger == null ? null : interfaces.get(InterfaceKey.of(trigger));
        Optional<Long> insertedId = reactionInserter.insertIfNotExists(reaction,
                trigger == null ? null : trigger.id(),
                triggerInterface == null ? null : triggerInterface.getId());
        if (insertedId.isEmpty()) {
            // Identified concurrently for the first time: the database made this transaction wait until the other
            // one committed the reaction, which is now known
            updateModelVersion(reaction);
            return;
        }

        Long reactionId = insertedId.get();
        saveProps(reactionId, trigger, true);
        ReactionEntity reactionEntity = jpaReactionRepository.getReferenceById(reactionId);
        for (Observation action : reaction.actions()) {
            ActionEntity actionEntity = jpaActionRepository.save(ActionEntity.builder()
                    .reaction(reactionEntity)
                    .actionId(action.id())
                    .actionInterface(interfaces.get(InterfaceKey.of(action)))
                    .build());
            saveProps(actionEntity.getId(), action, false);
        }
    }

    private boolean updateModelVersion(Reaction reaction) {
        return jpaReactionRepository.updateLastIdentifiedByModelVersion(
                reaction.component(), reaction.reactionId(), reaction.reactionModelVersion()) > 0;
    }

    private static boolean hasTrigger(Reaction reaction) {
        Observation trigger = reaction.trigger();
        return trigger != null && trigger.id() != null && trigger.type() != null && trigger.fqn() != null;
    }

    /** The interfaces of all triggers and actions, resolved in the order of their type and stored FQN. */
    private Map<InterfaceKey, InterfaceEntity> resolveInterfaces(List<Reaction> reactions) {
        Map<InterfaceKey, InterfaceEntity> interfaces = new HashMap<>();
        reactions.stream()
                .flatMap(reaction -> Stream.concat(
                        hasTrigger(reaction) ? Stream.of(reaction.trigger()) : Stream.empty(),
                        reaction.actions().stream()))
                .map(InterfaceKey::of)
                .distinct()
                .sorted(Comparator.comparing(InterfaceKey::type).thenComparing(InterfaceKey::fqn))
                .forEach(key -> interfaces.put(key, resolveInterface(key.type(), key.fqn())));
        return interfaces;
    }

    /** An interface by its type and the FQN as it is stored: with the topic of a message encoded into it. */
    private record InterfaceKey(String type, String fqn) {
        static InterfaceKey of(Observation observation) {
            String fqn = observation.fqn();
            if (MessageInterfaceFqn.isMessage(observation.type())) {
                String topic = observation.props() == null ? null : observation.props().get("topic");
                fqn = MessageInterfaceFqn.encode(topic, fqn);
            }
            return new InterfaceKey(observation.type(), fqn);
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
        return jpaReactionRepository.findByComponentAndReactionId(component, reactionId)
                .map(entity -> {
                    List<Observation> actions = entity.getActions().stream().map(
                            actionEntity -> new Observation(
                                    actionEntity.getActionId(),
                                    actionEntity.getActionInterface().getType(),
                                    observationFqn(actionEntity.getActionInterface()),
                                    loadProps(actionEntity.getId(), false)
                            )).collect(Collectors.toList());

                    Observation trigger = null;
                    if (entity.getTriggerInterface() != null) {
                        trigger = new Observation(
                                entity.getTriggerId(),
                                entity.getTriggerInterface().getType(),
                                observationFqn(entity.getTriggerInterface()),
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

    private InterfaceEntity resolveInterface(String type, String fqn) {
        return jpaInterfaceRepository.findByTypeAndFqn(type, fqn)
                .orElseGet(() -> {
                    jpaInterfaceRepository.insertIfNotExists(type, fqn);
                    return jpaInterfaceRepository.findByTypeAndFqn(type, fqn)
                            .orElseThrow(() -> new IllegalStateException(
                                    "Interface not found after insert: type=%s, fqn=%s".formatted(type, fqn)));
                });
    }

    private static String observationFqn(InterfaceEntity observed) {
        return MessageInterfaceFqn.isMessage(observed.getType())
                ? MessageInterfaceFqn.messageFqn(observed.getFqn()) : observed.getFqn();
    }

    @Override
    @Transactional
    public List<RegisteredReaction> findAllRegistered() {
        return jpaReactionRepository.findAllWithActions().stream()
                .map(ReactionRepositoryImpl::toRegisteredReaction)
                .toList();
    }

    private static RegisteredReaction toRegisteredReaction(ReactionEntity entity) {
        InterfaceEntity triggerInterface = entity.getTriggerInterface();
        RegisteredObservation trigger = triggerInterface == null
                ? null
                : toRegisteredObservation(entity.getTriggerId(), triggerInterface);
        List<RegisteredObservation> actions = entity.getActions().stream()
                .map(action -> toRegisteredObservation(action.getActionId(), action.getActionInterface()))
                .toList();
        return new RegisteredReaction(entity.getId(), entity.getSystem(), entity.getComponent(),
                entity.getLastIdentifiedByModelVersion(), trigger, actions);
    }

    private static RegisteredObservation toRegisteredObservation(String observationId, InterfaceEntity observed) {
        return new RegisteredObservation(observationId,
                new RegisteredInterface(observed.getId(), observed.getType(), observed.getFqn(),
                        MessageInterfaceFqn.isMessage(observed.getType()) ? MessageInterfaceFqn.topic(observed.getFqn()) : null));
    }
}
