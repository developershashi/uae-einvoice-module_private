package com.airtel.africa.regulatory.uae.sync;

/** A status could not be delivered to the source system. */
public class NotificationFailure extends RuntimeException {

    private final boolean permanent;

    private NotificationFailure(String message, boolean permanent) {
        super(message);
        this.permanent = permanent;
    }

    /** Worth trying again later (source system down, row not there yet, timeout...). */
    public static NotificationFailure retryable(String message) {
        return new NotificationFailure(message, false);
    }

    /** Trying again will not help (the source system rejected the data); given up at once. */
    public static NotificationFailure permanent(String message) {
        return new NotificationFailure(message, true);
    }

    public boolean permanent() {
        return permanent;
    }
}
