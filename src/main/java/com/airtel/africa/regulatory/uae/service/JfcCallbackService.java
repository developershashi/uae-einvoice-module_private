package com.airtel.africa.regulatory.uae.service;

import com.airtel.africa.regulatory.uae.model.CallbackResult;

/**
 * Status callback from JFC: {@code POST /v1/jfc/callback}. Checks the shared secret, applies the
 * reported status to the stored transaction and queues it for the source system. Repeated callbacks are
 * harmless; a callback for an unknown document is acknowledged, not rejected.
 */
public interface JfcCallbackService {

    /**
     * @param suppliedSecret value of the secret header, null when absent
     * @throws com.airtel.africa.regulatory.uae.exception.UaeException when the secret is wrong or the body is not usable
     */
    CallbackResult applyCallback(String correlationId, String suppliedSecret, String body);
}
