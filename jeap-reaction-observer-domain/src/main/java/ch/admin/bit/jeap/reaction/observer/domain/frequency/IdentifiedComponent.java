package ch.admin.bit.jeap.reaction.observer.domain.frequency;

/**
 * A component reactions were identified for.
 *
 * @param system    the system of its reactions; the highest name should they disagree
 * @param reactions the number of reactions identified for it
 */
public record IdentifiedComponent(String name, String system, long reactions) {
}
