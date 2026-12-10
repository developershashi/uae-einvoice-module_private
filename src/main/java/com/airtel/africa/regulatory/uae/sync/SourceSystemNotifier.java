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

    /**
     * Sends the status for a document ESB has no stored record of, finding the source system's row by the JFC
     * document id instead of the DocumentNo. Only a source configured for it supports this.
     *
     * @throws NotificationFailure permanent when unsupported or the source has no such row; retryable when the
     *                             source system could not be reached
     */
    default void notifyByDocumentUuid(StatusSyncJob job) {
        throw NotificationFailure.permanent("This source system cannot be updated by JFC document id");
    }
}
