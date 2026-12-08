package com.airtel.africa.regulatory.uae.sync;

import com.airtel.africa.regulatory.uae.model.SyncJob;

/** Delivers the status of one document to one kind of source system (database table or HTTP API). */
public interface StatusSink {

    /**
     * Delivers the status.
     *
     * @throws SyncFailure when it could not be delivered; {@link SyncFailure#permanent()} says whether trying
     *                     again can help
     */
    void deliver(SyncJob job);
}
