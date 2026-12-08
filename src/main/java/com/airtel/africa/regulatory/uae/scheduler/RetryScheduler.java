package com.airtel.africa.regulatory.uae.scheduler;

import com.airtel.africa.regulatory.uae.config.ConditionalOnUaeEInvoice;
import com.airtel.africa.regulatory.uae.config.properties.RetryProperties;
import com.airtel.africa.regulatory.uae.config.properties.UaeEInvoiceProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.springframework.stereotype.Component;

/** Runs {@link RetryProcessor} on the configured interval, only when retry is enabled. */
@Slf4j
@Component
@ConditionalOnUaeEInvoice
public class RetryScheduler implements SchedulingConfigurer {

    private final RetryProperties retry;
    private final RetryProcessor processor;

    public RetryScheduler(UaeEInvoiceProperties properties, RetryProcessor processor) {
        this.retry = properties.retry();
        this.processor = processor;
    }

    @Override
    public void configureTasks(ScheduledTaskRegistrar registrar) {
        if (!retry.enabled()) {
            log.warn("UAE e-invoice retry is DISABLED: technical failures will not be retried");
            return;
        }
        registrar.addFixedDelayTask(processor::retryDueSubmissions, retry.pollInterval());
        log.info("UAE e-invoice retry worker runs every {} (max {} attempts within {})", retry.pollInterval(),
                retry.maxAttempts(), retry.window());
    }
}
