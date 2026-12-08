package com.airtel.africa.regulatory.uae.dto;

import com.airtel.africa.regulatory.uae.model.CallbackResult;
import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * The one body ESB returns to JFC for a callback, for success and for error alike.
 *
 * <pre>
 * success: {"correlationId":"..","status":"SUCCESS","code":"UPDATED","message":"..."}
 * error:   {"correlationId":"..","status":"ERROR","code":"ESB-401-002","message":"..","field":"documentUUID"}
 * </pre>
 *
 * @param correlationId trace id of this callback request
 * @param status        {@code SUCCESS} or {@code ERROR}
 * @param code          success: {@code UPDATED} (status applied) or {@code IGNORED} (document unknown to ESB);
 *                      error: the ESB error code
 * @param message       readable explanation
 * @param field         the offending field, only for an error about a specific field
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record CallbackResponse(String correlationId, String status, String code, String message, String field) {

    public static CallbackResponse success(String correlationId, CallbackResult result) {
        String message = result == CallbackResult.UPDATED
                ? "Callback received and document status updated"
                : "Callback received; document not found in ESB, nothing updated";
        return new CallbackResponse(correlationId, "SUCCESS", result.name(), message, null);
    }

    public static CallbackResponse error(String correlationId, String code, String message, String field) {
        return new CallbackResponse(correlationId, "ERROR", code, message, field);
    }
}
