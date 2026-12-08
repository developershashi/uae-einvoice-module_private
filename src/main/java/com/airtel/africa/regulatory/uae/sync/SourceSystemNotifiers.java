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
 * The notifier of every enabled source system, built once at start-up from {@code uae.einvoice.status-sync.sources}.
 * A new source system is a new configuration block, not new code. Nothing is created for a source that is off.
 */
@Slf4j
@Component
@ConditionalOnUaeEInvoice
public class SourceSystemNotifiers implements DisposableBean {

    private final Map<String, SourceSystemNotifier> notifiers = new HashMap<>();

    public SourceSystemNotifiers(UaeEInvoiceProperties properties) {
        StatusSyncProperties sync = properties.statusSync();
        sync.sources().forEach((name, source) -> {
            if (source.enabled()) {
                notifiers.put(name, create(name, source, sync.errorMaxLength()));
            }
        });
    }

    private static SourceSystemNotifier create(String name, SyncSourceProperties source, int errorMaxLength) {
        return source.type() == SyncSourceProperties.Type.DB
                ? new DatabaseSourceNotifier(name, source, errorMaxLength)
                : new HttpSourceNotifier(name, source, errorMaxLength);
    }

    public Optional<SourceSystemNotifier> findFor(String sourceSystem) {
        return Optional.ofNullable(notifiers.get(UaeEInvoiceProperties.normalise(sourceSystem)));
    }

    @Override
    public void destroy() {
        notifiers.values().forEach(notifier -> {
            if (notifier instanceof AutoCloseable closeable) {
                try {
                    closeable.close();
                } catch (Exception e) {
                    log.warn("Could not close a status notifier: {}", e.toString());
                }
            }
        });
    }
}
