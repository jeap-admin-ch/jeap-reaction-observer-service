package ch.admin.bit.jeap.reaction.observer.domain.frequency;

import java.time.LocalDate;

/** A range of days, both inclusive. */
public record DayRange(LocalDate from, LocalDate to) {

    public boolean contains(LocalDate date) {
        return !date.isBefore(from) && !date.isAfter(to);
    }
}
