package com.airtel.africa.regulatory.uae.erp;

import com.airtel.africa.regulatory.uae.config.ConditionalOnUaeEInvoice;
import com.airtel.africa.regulatory.uae.config.properties.UaeEInvoiceProperties;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Active only for a UAE deployment that switches {@code uae.einvoice.erp-sync.enabled} on. */
@Configuration(proxyBeanMethods = false)
@ConditionalOnUaeEInvoice
@ConditionalOnProperty(prefix = "uae.einvoice.erp-sync", name = "enabled", havingValue = "true")
public class ErpSyncConfig {

    @Bean(destroyMethod = "close")
    public ErpStatusWriter erpStatusWriter(UaeEInvoiceProperties properties) {
        return new ErpStatusWriter(properties.erpSync());
    }
}
