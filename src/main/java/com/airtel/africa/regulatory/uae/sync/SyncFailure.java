package com.airtel.africa.regulatory.uae.sync;

/** A status could not be delivered to the source system. */
public class SyncFailure extends RuntimeException {

    private final boolean permanent;

    private SyncFailure(String message, boolean permanent) {
        super(message);
        this.permanent = permanent;
    }

    /** Worth trying again later (source system down, row not there yet, timeout...). */
    public static SyncFailure retryable(String message) {
        return new SyncFailure(message, false);
    }

    /** Trying again will not help (the source system rejected the data); given up at once. */
    public static SyncFailure permanent(String message) {
        return new SyncFailure(message, true);
    }

    public boolean permanent() {
        return permanent;
    }
}
