package com.airtel.africa.regulatory.uae.controller;

import com.airtel.africa.regulatory.uae.config.ConditionalOnUaeEInvoice;
import com.airtel.africa.regulatory.uae.config.properties.UaeEInvoiceProperties;
import com.airtel.africa.regulatory.uae.constants.UaeConstants;
import com.airtel.africa.regulatory.uae.dto.CallbackResponse;
import com.airtel.africa.regulatory.uae.model.CallbackResult;
import com.airtel.africa.regulatory.uae.service.JfcCallbackService;
import com.airtel.africa.regulatory.uae.util.WebSupport;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Receives document status callbacks from JFC. One endpoint for every event and every legal entity: the event
 * is read from the body, and ESB finds the source system from the stored transaction. The caller is JFC, not a
 * source system, so there is no {@code X-Source-System}; JFC is authenticated by the API gateway (OAuth token) and,
 * if a secret is configured, also by a shared secret header.
 *
 * <p>Exists only when {@code uae.einvoice.callback.enabled=true}. The path can be changed with
 * {@code uae.einvoice.callback.path}.
 */
@RestController
@ConditionalOnUaeEInvoice
@ConditionalOnProperty(prefix = "uae.einvoice.callback", name = "enabled", havingValue = "true")
@Tag(name = "UAE e-Invoicing callbacks")
public class JfcCallbackController {

    private final JfcCallbackService service;
    private final String secretHeader;

    public JfcCallbackController(JfcCallbackService service, UaeEInvoiceProperties properties) {
        this.service = service;
        this.secretHeader = properties.callback().secretHeader();
    }

    @Operation(summary = "Receive a document status callback from JFC",
            description = "Updates the stored compliance and delivery status of the document and queues it for "
                    + "the source system. Always answers 200 for an authenticated, well-formed callback.")
    @PostMapping(value = "${uae.einvoice.callback.path:" + UaeConstants.PATH_CALLBACK_DEFAULT + "}",
            produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<CallbackResponse> receive(@RequestBody(required = false) byte[] body,
                                               HttpServletRequest request) {
        String correlationId = WebSupport.correlationId(request);
        CallbackResult result = service.applyCallback(correlationId, request.getHeader(secretHeader),
                WebSupport.utf8(body));
        return ResponseEntity.ok(CallbackResponse.success(correlationId, result));
    }
}
