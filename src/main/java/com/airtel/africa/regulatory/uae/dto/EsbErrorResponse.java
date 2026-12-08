package com.airtel.africa.regulatory.uae.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/**
 * Error body of the ESB contract: {@code {correlationId, errors[{code, field, description}]}}.
 * Used only for errors raised by ESB itself; JFC errors are returned as JFC sent them.
 */
public record EsbErrorResponse(String correlationId, List<Error> errors) {

    /** One error. {@code field} is present only when the error is about a specific field. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Error(String code, String field, String description) {
    }
}
