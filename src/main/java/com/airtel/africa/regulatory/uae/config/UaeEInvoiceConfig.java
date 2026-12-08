package com.airtel.africa.regulatory.uae.config;

import com.airtel.africa.regulatory.uae.config.properties.JfcProperties;
import com.airtel.africa.regulatory.uae.config.properties.UaeEInvoiceProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.web.client.RestClient;

import java.net.InetSocketAddress;
import java.net.ProxySelector;
import java.net.http.HttpClient;
import java.time.Clock;

/**
 * Wiring for the UAE module. Everything here is active only for a UAE deployment
 * ({@link ConditionalOnUaeEInvoice}). Repositories are registered on the application's primary
 * {@code entityManagerFactory}; the entities are added to its scan by {@code PostgresDBConfig}.
 */
@Slf4j
@Configuration(proxyBeanMethods = false)
@ConditionalOnUaeEInvoice
@EnableConfigurationProperties(UaeEInvoiceProperties.class)
@EnableScheduling
@EnableJpaRepositories(basePackages = "com.airtel.africa.regulatory.uae.persistence",
        entityManagerFactoryRef = "entityManagerFactory", transactionManagerRef = "transactionManager")
public class UaeEInvoiceConfig {

    /** Clock used by the module so time-dependent logic is testable. */
    @Bean
    public Clock uaeEInvoiceClock() {
        return Clock.systemUTC();
    }

    /**
     * HTTP client for JFC. By default it is the platform's {@code proxiedRestClient} from kernel (same proxy,
     * TLS and timeout setup as every other outbound call of this service), given JFC's base URL. With
     * {@code uae.einvoice.jfc.use-kernel-client=false} a dedicated client is built instead.
     */
    @Bean
    public RestClient jfcRestClient(UaeEInvoiceProperties properties,
                                    @Qualifier("proxiedRestClient") ObjectProvider<RestClient> kernelProxiedClient) {
        JfcProperties jfc = properties.jfc();
        if (properties.sources().isEmpty()) {
            log.warn("No source systems configured under uae.einvoice.sources: every call will be rejected with 401");
        }
        if (jfc.useKernelClient()) {
            RestClient kernel = kernelProxiedClient.getIfAvailable();
            if (kernel == null) {
                throw new IllegalStateException("uae.einvoice.jfc.use-kernel-client=true but kernel's "
                        + "'proxiedRestClient' bean is not available; fix the kernel setup or set it to false");
            }
            log.info("JFC client = kernel proxiedRestClient: baseUrl={} apiPath={} entityCredentialSets={}. "
                            + "Timeouts and proxy come from kernel (restclient.* / resttemplate.timeout.enabled); "
                            + "uae.einvoice.jfc connect/read timeouts and proxy-* are not used",
                    jfc.baseUrl(), jfc.apiPath(), jfc.entityCredentials().size());
            return kernel.mutate().baseUrl(jfc.baseUrl()).build();
        }
        HttpClient.Builder http = HttpClient.newBuilder()
                .connectTimeout(jfc.connectTimeout())
                .followRedirects(HttpClient.Redirect.NEVER);
        if (jfc.hasProxy()) {
            http.proxy(ProxySelector.of(new InetSocketAddress(jfc.proxyHost(), jfc.proxyPort())));
            log.info("JFC calls go through proxy {}:{}", jfc.proxyHost(), jfc.proxyPort());
        }
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http.build());
        factory.setReadTimeout(jfc.readTimeout());
        log.info("JFC client = dedicated: baseUrl={} apiPath={} connectTimeout={} readTimeout={} entityCredentialSets={}",
                jfc.baseUrl(), jfc.apiPath(), jfc.connectTimeout(), jfc.readTimeout(),
                jfc.entityCredentials().size());
        return RestClient.builder().baseUrl(jfc.baseUrl()).requestFactory(factory).build();
    }
}
