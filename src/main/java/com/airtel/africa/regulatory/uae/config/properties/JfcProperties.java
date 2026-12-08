package com.airtel.africa.regulatory.uae.config.properties;

import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.Assert;
import org.springframework.util.StringUtils;

import java.net.URI;
import java.time.Duration;
import java.util.Map;

/** JFC Fatoora connection settings. */
public record JfcProperties(
        String baseUrl,
        @DefaultValue("/api/v1.2/eInvoice") String apiPath,
        @DefaultValue("5s") Duration connectTimeout,
        @DefaultValue("30s") Duration readTimeout,
        String proxyHost,
        Integer proxyPort,
        @DefaultValue CredentialsProperties credentials,
        Map<String, CredentialsProperties> entityCredentials,
        @DefaultValue SubmitOptionsProperties submitOptions,
        /**
         * true (default): use the platform's own proxied RestClient from kernel ("proxiedRestClient"),
         * so proxy, TLS and logging come from the OpCo's standard setup. false: use a dedicated client
         * built here from connect-timeout, read-timeout and proxy-host/port.
         */
        @DefaultValue("true") boolean useKernelClient) {

    public JfcProperties {
        Assert.hasText(baseUrl, "uae.einvoice.jfc.base-url must be set");
        URI uri = URI.create(baseUrl.trim());
        Assert.isTrue(uri.getScheme() != null && uri.getHost() != null
                        && (uri.getScheme().equals("https") || uri.getScheme().equals("http")),
                "uae.einvoice.jfc.base-url must be an http(s) URL");
        baseUrl = baseUrl.trim().replaceAll("/+$", "");
        Assert.isTrue(apiPath.startsWith("/"), "uae.einvoice.jfc.api-path must start with '/'");
        apiPath = apiPath.replaceAll("/+$", "");
        Assert.isTrue(Checks.positive(connectTimeout) && Checks.positive(readTimeout),
                "uae.einvoice.jfc timeouts must be positive");
        Assert.isTrue(proxyHost == null || proxyHost.isBlank() || proxyPort != null,
                "uae.einvoice.jfc.proxy-port is required with proxy-host");
        Assert.isTrue(credentials.isComplete(),
                "uae.einvoice.jfc.credentials (api-key, secret-user, secret-password) must be set");
        entityCredentials = entityCredentials == null ? Map.of() : Map.copyOf(entityCredentials);
        entityCredentials.forEach((entity, c) -> Assert.isTrue(c.isComplete(),
                "uae.einvoice.jfc.entity-credentials." + entity + " is incomplete"));
    }

    /** True when an outbound proxy is configured. */
    public boolean hasProxy() {
        return StringUtils.hasText(proxyHost);
    }
}
