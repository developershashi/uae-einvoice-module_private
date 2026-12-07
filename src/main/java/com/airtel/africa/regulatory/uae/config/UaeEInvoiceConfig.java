package com.airtel.africa.regulatory.uae.config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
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

    /** Dedicated HTTP client for JFC; independent of every other RestTemplate in the application. */
    @Bean
    public RestClient jfcRestClient(UaeEInvoiceProperties properties) {
        UaeEInvoiceProperties.Jfc jfc = properties.jfc();
        HttpClient.Builder http = HttpClient.newBuilder()
                .connectTimeout(jfc.connectTimeout())
                .followRedirects(HttpClient.Redirect.NEVER);
        if (jfc.hasProxy()) {
            http.proxy(ProxySelector.of(new InetSocketAddress(jfc.proxyHost(), jfc.proxyPort())));
            log.info("JFC calls go through proxy {}:{}", jfc.proxyHost(), jfc.proxyPort());
        }
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http.build());
        factory.setReadTimeout(jfc.readTimeout());
        log.info("JFC client ready: baseUrl={} apiPath={} connectTimeout={} readTimeout={} entityCredentialSets={}",
                jfc.baseUrl(), jfc.apiPath(), jfc.connectTimeout(), jfc.readTimeout(),
                jfc.entityCredentials().size());
        if (properties.sources().isEmpty()) {
            log.warn("No source systems configured under uae.einvoice.sources: every call will be rejected with 401");
        }
        return RestClient.builder().baseUrl(jfc.baseUrl()).requestFactory(factory).build();
    }
}
