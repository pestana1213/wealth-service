package com.finance.wealth_service.recurring.actions;

import com.finance.wealth_service.exception.ConflictException;
import com.finance.wealth_service.exception.InvalidRequestException;
import com.finance.wealth_service.recurring.entity.Recurring;
import com.finance.wealth_service.recurring.entity.RecurringMode;

import java.time.LocalDate;

final class DueOccurrence {

    private DueOccurrence() {
    }

    /** The oldest pending occurrence, which a confirm or skip without a date applies to. */
    static LocalDate of(Recurring recurring, LocalDate today) {
        requireConfirmMode(recurring);
        LocalDate next = recurring.getNextOn();
        if (next == null)
            throw new ConflictException("This recurring has finished");
        if (next.isAfter(today))
            throw new ConflictException("The next occurrence, on " + next + ", is not due yet");
        return next;
    }

    /**
     * The occurrence a request named, checked to be the one to handle now. Occurrences are
     * handled in order, so it must be the oldest pending one. Callers first look for an
     * occurrence already handled, which is answered as a repeat rather than refused here.
     */
    static LocalDate named(Recurring recurring, LocalDate occurrence, LocalDate today) {
        requireConfirmMode(recurring);
        if (!recurring.isOccurrence(occurrence))
            throw new InvalidRequestException(occurrence + " is not an occurrence of this recurring");
        if (occurrence.isAfter(today))
            throw new InvalidRequestException("The occurrence on " + occurrence + " is not due yet");
        LocalDate next = recurring.getNextOn();
        if (next == null || occurrence.isBefore(next))
            throw new ConflictException("The occurrence on " + occurrence + " is no longer pending");
        if (occurrence.isAfter(next))
            throw new ConflictException("The occurrence on " + next + " must be handled first");
        return occurrence;
    }

    private static void requireConfirmMode(Recurring recurring) {
        if (recurring.getMode() != RecurringMode.CONFIRM)
            throw new ConflictException("This recurring is recorded automatically");
    }
}
