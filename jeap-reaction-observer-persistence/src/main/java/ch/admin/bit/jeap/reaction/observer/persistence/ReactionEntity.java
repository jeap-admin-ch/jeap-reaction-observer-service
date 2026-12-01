package ch.admin.bit.jeap.reaction.observer.persistence;

import jakarta.persistence.*;
import lombok.*;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static lombok.AccessLevel.PROTECTED;

@NoArgsConstructor(access = PROTECTED) // for JPA
@ToString
@Getter
@NamedEntityGraph(
        name = "Reaction.withActions",
        attributeNodes = @NamedAttributeNode("actions")
)
@Entity
@Table(name = "reaction")
class ReactionEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "reaction_sequence")
    @SequenceGenerator(name = "reaction_sequence", sequenceName = "reaction_sequence", allocationSize = 10)
    @Column(name = "id")
    private Long id;

    @Column(name = "reaction_id", length = 2048)
    private String reactionId;

    @Column(name = "system")
    private String system;

    @Column(name = "component")
    private String component;

    /**
     * The id of the trigger as the emitter computed it: its type and name, followed by a hash of its properties
     * where it has some, e.g. {@code event:OrderSubmitted}. The properties are part of the id only, so two triggers
     * of one interface can have two ids; two triggers are the same observation if they have the same id and the same
     * interface. A reaction has a trigger with its id and its interface, or no trigger and neither of them.
     */
    @Column(name = "trigger_id", length = 4096)
    private String triggerId;

    /** The interface the trigger was observed on, by its type and name: the node the reaction is triggered from. */
    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "interface_id")
    private InterfaceEntity triggerInterface;

    /** Read in the order of their ids, so that the actions of a reaction come in the same order with every read. */
    @OneToMany(cascade = CascadeType.ALL, orphanRemoval = true, mappedBy = "reaction")
    @OrderBy("id")
    private List<ActionEntity> actions = new ArrayList<>();

    @Column(name = "identified_at")
    private ZonedDateTime identifiedAt;

    @Column(name = "last_identified_by_model_version")
    private int lastIdentifiedByModelVersion;

    @Builder
    private ReactionEntity(@NonNull String reactionId, String system, @NonNull String component,
                           String triggerId, InterfaceEntity triggerInterface,
                           @NonNull ZonedDateTime identifiedAt, int lastIdentifiedByModelVersion) {
        if ((triggerId == null) != (triggerInterface == null)) {
            throw new IllegalArgumentException("A trigger has an id and an interface: both or none are to be given");
        }
        this.reactionId = reactionId;
        this.system = system;
        this.component = component;
        this.identifiedAt = identifiedAt;
        this.triggerId = triggerId;
        this.triggerInterface = triggerInterface;
        this.lastIdentifiedByModelVersion = lastIdentifiedByModelVersion;
    }

    public void addAction(ActionEntity action) {
        if (actions == null) {
            actions = new ArrayList<>();
        }
        action.setReaction(this);
        actions.add(action);
    }

    @Override
    public boolean equals(Object o) {
        if (o == null || getClass() != o.getClass()) return false;
        ReactionEntity that = (ReactionEntity) o;
        return Objects.equals(id, that.id);
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(id);
    }
}
