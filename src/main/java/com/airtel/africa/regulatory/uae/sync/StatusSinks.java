package com.airtel.africa.regulatory.uae.sync;

import com.airtel.africa.regulatory.uae.config.ConditionalOnUaeEInvoice;
import com.airtel.africa.regulatory.uae.config.properties.StatusSyncProperties;
import com.airtel.africa.regulatory.uae.config.properties.SyncSourceProperties;
import com.airtel.africa.regulatory.uae.config.properties.UaeEInvoiceProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * The sink of every enabled source system, built once at start-up from {@code uae.einvoice.status-sync.sources}.
 * A new source system is a new configuration block, not new code. Nothing is created for a source that is off.
 */
@Slf4j
@Component
@ConditionalOnUaeEInvoice
public class StatusSinks implements DisposableBean {

    private final Map<String, StatusSink> sinks = new HashMap<>();

    public StatusSinks(UaeEInvoiceProperties properties) {
        StatusSyncProperties sync = properties.statusSync();
        sync.sources().forEach((name, source) -> {
            if (source.enabled()) {
                sinks.put(name, create(name, source, sync.errorMaxLength()));
            }
        });
    }

    private static StatusSink create(String name, SyncSourceProperties source, int errorMaxLength) {
        return source.type() == SyncSourceProperties.Type.DB
                ? new DbStatusSink(name, source, errorMaxLength)
                : new HttpStatusSink(name, source, errorMaxLength);
    }

    public Optional<StatusSink> forSource(String sourceSystem) {
        return Optional.ofNullable(sinks.get(UaeEInvoiceProperties.normalise(sourceSystem)));
    }

    @Override
    public void destroy() {
        sinks.values().forEach(sink -> {
            if (sink instanceof AutoCloseable closeable) {
                try {
                    closeable.close();
                } catch (Exception e) {
                    log.warn("Could not close a status sink: {}", e.toString());
                }
            }
        });
    }
}
