package com.airtel.africa.regulatory.uae.model;

import com.airtel.africa.regulatory.uae.util.JsonSupport;

/**
 * Raw JFC answer: HTTP status and the unmodified body. Any status is returned, never thrown, so the caller
 * decides what a 4xx or 5xx means.
 *
 * @param status    HTTP status code
 * @param body      response body decoded as UTF-8 (empty string when none)
 * @param latencyMs time taken by the call
 */
public record JfcResponse(int status, String body, long latencyMs) {

    public boolean isSuccessful() {
        return status >= 200 && status < 300;
    }

    /**
     * A failure whose body is not JSON was not written by JFC (for example the HTML block page of a web gateway),
     * so the request never reached JFC and is safe to send again unchanged.
     */
    public boolean cameFromIntermediary() {
        return !isSuccessful() && body != null && !body.isBlank() && !JsonSupport.isJson(body);
    }
}
