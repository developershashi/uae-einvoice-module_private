package com.airtel.africa.regulatory.uae.web;

import com.airtel.africa.regulatory.uae.config.ConditionalOnUaeEInvoice;
import com.airtel.africa.regulatory.uae.exception.UaeException;
import com.airtel.africa.regulatory.uae.service.CallerAuthorizer;
import com.airtel.africa.regulatory.uae.service.CallerContext;
import com.airtel.africa.regulatory.uae.service.InvoiceSubmissionService;
import com.airtel.africa.regulatory.uae.service.JfcQueryService;
import com.airtel.africa.regulatory.uae.service.ProxyResult;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;

/**
 * ESB UAE e-Invoicing API (contract v1.0). One vendor-neutral surface for every source system; the caller
 * is identified by {@code X-Source-System}. Authentication of the caller is done by the API gateway.
 *
 * <p>Bodies are read as raw bytes and decoded as UTF-8: the default String converter would decode
 * {@code application/json} without a charset as ISO-8859-1 and corrupt Arabic text.
 */
@RestController
@ConditionalOnUaeEInvoice
@Tag(name = "UAE e-Invoicing")
public class UaeEInvoiceController {

    private static final MediaType JSON_UTF8 = new MediaType("application", "json", StandardCharsets.UTF_8);

    private final CallerAuthorizer authorizer;
    private final InvoiceSubmissionService submissionService;
    private final JfcQueryService queryService;

    public UaeEInvoiceController(CallerAuthorizer authorizer, InvoiceSubmissionService submissionService,
                                 JfcQueryService queryService) {
        this.authorizer = authorizer;
        this.submissionService = submissionService;
        this.queryService = queryService;
    }

    @Operation(summary = "Submit an AR invoice, credit note or debit note",
            description = "Forwards to JFC POST /api/v1.2/eInvoice/ComplianceDeliveryV2")
    @PostMapping(value = "/v1/esb/ComplianceDeliveryV2", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<byte[]> submitInvoice(
            @RequestHeader(value = "X-Source-System", required = false) String sourceSystem,
            @RequestHeader(value = "X-Legal-Entity-Unit-Code", required = false) String legalEntityUnitCode,
            @RequestBody(required = false) byte[] body,
            HttpServletRequest request) {
        CallerContext ctx = authorizer.authorize(sourceSystem, legalEntityUnitCode, correlationId(request));
        return respond(submissionService.submit(ctx, utf8(body)));
    }

    @Operation(summary = "Get the compliance or delivery status of a submitted document",
            description = "Forwards to JFC POST /api/v1.2/eInvoice/ComplianceDelivery/document_submissions/event/{eventType}")
    @PostMapping(value = "/v1/esb/ComplianceDelivery/document_submissions/event/{eventType}",
            produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<byte[]> getInvoiceStatus(
            @PathVariable("eventType") String eventType,
            @RequestHeader(value = "X-Source-System", required = false) String sourceSystem,
            @RequestHeader(value = "X-Legal-Entity-Unit-Code", required = false) String legalEntityUnitCode,
            @RequestBody(required = false) byte[] body,
            HttpServletRequest request) {
        CallerContext ctx = authorizer.authorize(sourceSystem, legalEntityUnitCode, correlationId(request));
        return respond(queryService.status(ctx, eventType, utf8(body)));
    }

    @Operation(summary = "Retrieve purchase (supplier) invoices received by JFC",
            description = "Forwards to JFC GET /api/v1.2/eInvoice/ComplianceDelivery/received_documents/scope/{scope}")
    @GetMapping(value = "/v1/esb/ComplianceDelivery/received_documents/scope/{scope}",
            produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<byte[]> getReceivedDocuments(
            @PathVariable("scope") String scope,
            @RequestHeader(value = "X-Source-System", required = false) String sourceSystem,
            @RequestHeader(value = "X-Legal-Entity-Unit-Code", required = false) String legalEntityUnitCode,
            HttpServletRequest request) {
        CallerContext ctx = authorizer.authorize(sourceSystem, legalEntityUnitCode, correlationId(request));
        return respond(queryService.receivedDocuments(ctx, scope));
    }

    private static ResponseEntity<byte[]> respond(ProxyResult result) {
        return ResponseEntity.status(result.status()).contentType(JSON_UTF8)
                .body(result.body().getBytes(StandardCharsets.UTF_8));
    }

    private static String utf8(byte[] body) {
        if (body == null || body.length == 0) {
            throw UaeException.malformedJson();
        }
        return new String(body, StandardCharsets.UTF_8);
    }

    private static String correlationId(HttpServletRequest request) {
        Object id = request.getAttribute(CorrelationIdFilter.ATTRIBUTE);
        return id == null ? CorrelationIdFilter.resolve(null) : id.toString();
    }
}
