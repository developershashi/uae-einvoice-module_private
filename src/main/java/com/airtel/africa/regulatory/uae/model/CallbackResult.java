package com.airtel.africa.regulatory.uae.model;

/** Result of one JFC callback. */
public enum CallbackResult {
    /** The document is known; its status was applied (or was already current). */
    UPDATED,
    /** No transaction has this document id. */
    IGNORED
}
