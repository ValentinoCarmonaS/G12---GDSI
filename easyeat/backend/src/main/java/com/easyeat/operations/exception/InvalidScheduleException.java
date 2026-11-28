package com.easyeat.operations.exception;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;

/** INV-7: the opening time must be strictly before the closing time, and closing time cannot exceed 23:45. */
public class InvalidScheduleException extends RuntimeException {

    public static final LocalTime MAX_CLOSING_TIME = LocalTime.of(23, 45);
    private static final DateTimeFormatter HOUR_MINUTE = DateTimeFormatter.ofPattern("HH:mm");

    public InvalidScheduleException(LocalTime openingTime, LocalTime closingTime) {
        super(String.format("La hora de apertura (%s) debe ser estrictamente anterior a la hora de cierre (%s).",
                openingTime.format(HOUR_MINUTE), closingTime.format(HOUR_MINUTE)));
    }

    private InvalidScheduleException(String message) {
        super(message);
    }

    public static InvalidScheduleException closingAfterMaxAllowed(LocalTime closingTime) {
        return new InvalidScheduleException(String.format(
                "La hora de cierre (%s) no puede superar las %s (límite de la última franja operativa del día).",
                closingTime.format(HOUR_MINUTE), MAX_CLOSING_TIME.format(HOUR_MINUTE)));
    }
}
