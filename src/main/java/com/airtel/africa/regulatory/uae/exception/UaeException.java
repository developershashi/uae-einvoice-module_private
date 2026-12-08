package com.airtel.africa.regulatory.uae.exception;

import com.airtel.africa.regulatory.uae.constants.UaeConstants;
import com.simpragma.ms.kernel.exception.BaseException;
import org.springframework.http.HttpStatus;

/**
 * Error raised by ESB itself (not by JFC). Rendered as the contract's error body
 * {@code {correlationId, errors[{code, field, description}]}} by the UAE exception handler.
 *
 * <p>Extends the platform's {@link BaseException} (kernel) so it is recognised like every other
 * regulator error (status, short error text, ESB status code, message). Inside the UAE controller the
 * scoped handler renders the contract format; anywhere else kernel's own handler would render it.
 */
public class UaeException extends BaseException {

    private final HttpStatus status;
    private final String code;
    private final String field;

    private UaeException(HttpStatus status, String code, String field, String description) {
        super(status.value(), code, status.getReasonPhrase(), description);
        this.status = status;
        this.code = code;
        this.field = field;
    }

    /** The description only, without the "Exception code: ..." prefix kernel adds. */
    @Override
    public String getMessage() {
        return getMsg();
    }

    public HttpStatus status() {
        return status;
    }

    public String code() {
        return code;
    }

    public String field() {
        return field;
    }

    /** Mandatory field missing or empty. */
    public static UaeException missingField(String field) {
        return new UaeException(HttpStatus.BAD_REQUEST, "ESB-400-001", field, "Mandatory field is missing");
    }

    /** Body is not a well-formed JSON object. */
    public static UaeException malformedJson() {
        return new UaeException(HttpStatus.BAD_REQUEST, "ESB-400-002", null,
                "Request body is not a well-formed JSON object");
    }

    /** Path or query parameter has an unsupported value. */
    public static UaeException invalidParameter(String name, String description) {
        return new UaeException(HttpStatus.BAD_REQUEST, "ESB-400-003", name, description);
    }

    /** Required request header absent. */
    public static UaeException missingHeader(String header) {
        return new UaeException(HttpStatus.BAD_REQUEST, "ESB-400-004", header, "Mandatory header is missing");
    }

    /** Field value not acceptable (for example too long). */
    public static UaeException invalidField(String field, String description) {
        return new UaeException(HttpStatus.BAD_REQUEST, "ESB-400-005", field, description);
    }

    /** Source system is not onboarded in ESB. */
    public static UaeException unknownSource(String sourceSystem) {
        return new UaeException(HttpStatus.UNAUTHORIZED, "ESB-401-001", UaeConstants.HEADER_SOURCE_SYSTEM,
                "Source system '" + sourceSystem + "' is not registered in ESB");
    }

    /** JFC callback without a valid shared secret. The reason is deliberately not revealed. */
    public static UaeException callbackUnauthorized() {
        return new UaeException(HttpStatus.UNAUTHORIZED, "ESB-401-002", null, "Callback authentication failed");
    }

    /** Source system may not use the legal entity unit. */
    public static UaeException legalEntityNotAllowed(String sourceSystem, String legalEntityUnitCode) {
        return new UaeException(HttpStatus.FORBIDDEN, "ESB-403-001", UaeConstants.HEADER_LEGAL_ENTITY,
                "Source system '" + sourceSystem + "' is not allowed to use legal entity unit '"
                        + legalEntityUnitCode + "'");
    }

    /** Document already accepted for this legal entity unit. */
    public static UaeException duplicate(String documentNo) {
        return new UaeException(HttpStatus.CONFLICT, "ESB-409-001", "Document.BasicInfo.DocumentNo",
                "A document with DocumentNo '" + documentNo
                        + "' was already accepted for this legal entity unit. Use the status API.");
    }

    /** JFC returned something ESB cannot treat as a result. */
    public static UaeException upstreamFault(String description) {
        return new UaeException(HttpStatus.BAD_GATEWAY, "ESB-502-001", null, description);
    }

    /** JFC rejected the credentials held by ESB (an ESB configuration problem, not the caller's). */
    public static UaeException upstreamCredentials() {
        return new UaeException(HttpStatus.BAD_GATEWAY, "ESB-502-002", null,
                "ESB could not authenticate with JFC. The ESB team has been alerted");
    }

    /** JFC unreachable or temporarily failing. */
    public static UaeException upstreamUnavailable(String description) {
        return new UaeException(HttpStatus.SERVICE_UNAVAILABLE, "ESB-503-001", null, description);
    }

    /** Unexpected ESB failure. */
    public static UaeException internal() {
        return new UaeException(HttpStatus.INTERNAL_SERVER_ERROR, "ESB-500-001", null,
                "Unexpected error. Quote the correlation id to the ESB team");
    }
}
