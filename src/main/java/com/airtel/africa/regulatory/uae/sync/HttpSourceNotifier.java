package com.airtel.africa.regulatory.uae.sync;

import com.airtel.africa.regulatory.uae.config.properties.SyncSourceProperties;
import com.airtel.africa.regulatory.uae.model.StatusSyncJob;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpMethod;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.net.URI;
import java.util.regex.Matcher;

/**
 * Calls a source system's HTTP API with the status of a document (for example SV's callback URL). URL, method,
 * credential header and body come from configuration only. The credential is never logged and neither is the
 * body. This client is deliberately plain (no OpCo proxy): the source systems are internal.
 */
@Slf4j
public class HttpSourceNotifier implements SourceSystemNotifier {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final SyncSourceProperties config;
    private final RestClient client;
    private final URI url;
    private final HttpMethod method;
    private final int errorMaxLength;

    public HttpSourceNotifier(String sourceName, SyncSourceProperties config, int errorMaxLength) {
        this.config = config;
        this.errorMaxLength = errorMaxLength;
        this.url = URI.create(config.url());
        this.method = HttpMethod.valueOf(config.method().toUpperCase());
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout((int) config.connectTimeout().toMillis());
        factory.setReadTimeout((int) config.readTimeout().toMillis());
        this.client = RestClient.builder().requestFactory(factory).build();
        log.info("Status sync '{}' (HTTP) ready: {} {}", sourceName, method, url);
    }

    @Override
    public void notifyStatus(StatusSyncJob job) {
        String body = buildRequestBody(job);
        int status;
        try {
            status = client.method(method).uri(url)
                    .headers(h -> {
                        h.set("Content-Type", config.contentType());
                        if (StringUtils.hasText(config.authHeader())) {
                            h.set(config.authHeader(), config.authValue());
                        }
                    })
                    .body(body)
                    .exchange((request, response) -> response.getStatusCode().value());
        } catch (RestClientException e) {
            throw NotificationFailure.retryable("Source API not reachable: " + e.getClass().getSimpleName() + ": "
                    + e.getMessage());
        }
        if (config.successStatuses().contains(status)) {
            return;
        }
        String reason = "Source API answered HTTP " + status;
        throw config.permanentFailureStatuses().contains(status) ? NotificationFailure.permanent(reason)
                : NotificationFailure.retryable(reason);
    }

    /** Fills the placeholders; values are JSON-escaped, {@code jfcResponse} is inserted as is (null if none). */
    String buildRequestBody(StatusSyncJob job) {
        Matcher m = SyncSourceProperties.PLACEHOLDER.matcher(config.bodyTemplate());
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            String name = m.group(1);
            String value = job.value(name, config.stateValues());
            String text;
            if ("jfcResponse".equals(name)) {
                text = value == null || value.isBlank() ? "null" : value;
            } else {
                text = escapeForJson("error".equals(name) ? truncateError(value) : value);
            }
            m.appendReplacement(out, Matcher.quoteReplacement(text));
        }
        m.appendTail(out);
        return out.toString();
    }

    private static String escapeForJson(String value) {
        if (value == null) {
            return "";
        }
        try {
            String quoted = MAPPER.writeValueAsString(value);
            return quoted.substring(1, quoted.length() - 1);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private String truncateError(String value) {
        return value == null || value.length() <= errorMaxLength ? value : value.substring(0, errorMaxLength);
    }
}
