package com.airtel.africa.regulatory.uae.sync;

import com.airtel.africa.regulatory.uae.model.StatusSyncJob;

/**
 * Tells one kind of source system the status of a document: by updating a row in its database
 * ({@link DatabaseSourceNotifier}, used for ERP) or by calling its HTTP API ({@link HttpSourceNotifier}, used for SV).
 */
public interface SourceSystemNotifier {

    /**
     * Sends the status to the source system.
     *
     * @throws NotificationFailure when it could not be delivered; {@link NotificationFailure#permanent()} says
     *                             whether trying again can help
     */
    void notifyStatus(StatusSyncJob job);
}
