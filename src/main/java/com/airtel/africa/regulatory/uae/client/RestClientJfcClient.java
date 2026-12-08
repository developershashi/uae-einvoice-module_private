package com.airtel.africa.regulatory.uae.client;

import com.airtel.africa.regulatory.uae.config.ConditionalOnUaeEInvoice;
import com.airtel.africa.regulatory.uae.config.properties.CredentialsProperties;
import com.airtel.africa.regulatory.uae.config.properties.JfcProperties;
import com.airtel.africa.regulatory.uae.config.properties.SubmitOptionsProperties;
import com.airtel.africa.regulatory.uae.config.properties.UaeEInvoiceProperties;
import com.airtel.africa.regulatory.uae.model.JfcResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.StreamUtils;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * {@link JfcClient} on Spring's {@link RestClient}. Adds the JFC credentials and headers, never logs a
 * secret or a body, and treats only I/O failures as exceptions: every HTTP status is returned to the caller.
 * Bodies are sent and read as UTF-8 bytes (the default String converter would use ISO-8859-1).
 */
@Slf4j
@Component
@ConditionalOnUaeEInvoice
public class RestClientJfcClient implements JfcClient {

    private static final String SUBMIT_PATH = "/ComplianceDeliveryV2";
    private static final String STATUS_PATH = "/ComplianceDelivery/document_submissions/event/{eventType}";
    private static final String RECEIVED_PATH = "/ComplianceDelivery/received_documents/scope/{scope}";

    private final RestClient restClient;
    private final JfcProperties jfc;

    public RestClientJfcClient(@Qualifier("jfcRestClient") RestClient jfcRestClient, UaeEInvoiceProperties properties) {
        this.restClient = jfcRestClient;
        this.jfc = properties.jfc();
    }

    @Override
    public JfcResponse submitInvoice(String legalEntityUnitCode, String jsonBody) {
        SubmitOptionsProperties o = jfc.submitOptions();
        return call("POST", SUBMIT_PATH, legalEntityUnitCode, () -> restClient.post()
                .uri(uriBuilder -> uriBuilder.path(jfc.apiPath() + SUBMIT_PATH)
                        .queryParam("saveXML", o.saveXml())
                        .queryParam("submit", o.submit())
                        .queryParam("getXMLQRCodeOnly", o.getXmlQrCodeOnly())
                        .queryParam("getQRCodeOnly", o.getQrCodeOnly())
                        .queryParam("base64", o.base64())
                        .build())
                .headers(jfcHeaders(legalEntityUnitCode))
                .body(jsonBody.getBytes(StandardCharsets.UTF_8)));
    }

    @Override
    public JfcResponse queryDocumentStatus(String legalEntityUnitCode, String eventType, String jsonBody) {
        return call("POST", STATUS_PATH, legalEntityUnitCode, () -> restClient.post()
                .uri(jfc.apiPath() + STATUS_PATH, eventType)
                .headers(jfcHeaders(legalEntityUnitCode))
                .body(jsonBody.getBytes(StandardCharsets.UTF_8)));
    }

    @Override
    public JfcResponse fetchReceivedDocuments(String legalEntityUnitCode, String scope) {
        return call("GET", RECEIVED_PATH, legalEntityUnitCode, () -> restClient.get()
                .uri(jfc.apiPath() + RECEIVED_PATH, scope)
                .headers(jfcHeaders(legalEntityUnitCode)));
    }

    private JfcResponse call(String method, String pathTemplate, String legalEntityUnitCode,
                             Supplier<RestClient.RequestHeadersSpec<?>> request) {
        long start = System.nanoTime();
        try {
            JfcResponse response = request.get().exchange((req, res) -> new JfcResponse(
                    res.getStatusCode().value(),
                    StreamUtils.copyToString(res.getBody(), StandardCharsets.UTF_8),
                    elapsedMs(start)));
            log.info("JFC call {} {} legalEntity={} status={} latencyMs={}", method, pathTemplate,
                    legalEntityUnitCode, response.status(), response.latencyMs());
            return response;
        } catch (ResourceAccessException e) {
            log.warn("JFC call {} {} legalEntity={} failed after {} ms: {}", method, pathTemplate,
                    legalEntityUnitCode, elapsedMs(start), rootMessage(e));
            throw new JfcTechnicalException("JFC unreachable: " + rootMessage(e), e);
        }
    }

    private Consumer<HttpHeaders> jfcHeaders(String legalEntityUnitCode) {
        CredentialsProperties c = jfc.entityCredentials().getOrDefault(legalEntityUnitCode, jfc.credentials());
        return h -> {
            h.set("x-api-key", c.apiKey());
            h.set("secret-user", c.secretUser());
            h.set("secret-password", c.secretPassword());
            h.set("legalentityunitcode", legalEntityUnitCode);
            h.set("content_type", MediaType.APPLICATION_JSON_VALUE);
            h.set(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE);
            h.set("content_format", "raw");
            h.set(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE);
        };
    }

    private static long elapsedMs(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000L;
    }

    private static String rootMessage(Throwable t) {
        Throwable root = t;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        return root.getClass().getSimpleName() + (root.getMessage() == null ? "" : ": " + root.getMessage());
    }
}
