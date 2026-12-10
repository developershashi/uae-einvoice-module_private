package com.airtel.africa.regulatory.uae.service.engine;

import com.airtel.africa.regulatory.uae.config.ConditionalOnUaeEInvoice;
import com.airtel.africa.regulatory.uae.config.properties.RetryProperties;
import com.airtel.africa.regulatory.uae.config.properties.UaeEInvoiceProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.DoubleSupplier;

/**
 * Exponential back-off with jitter, bounded by a maximum number of attempts and by a total time window
 * counted from the first attempt. Returns no delay when the budget is spent, which means dead-letter.
 */
@Component
@ConditionalOnUaeEInvoice
public class RetryPolicy {

    private final RetryProperties config;
    private final DoubleSupplier unitRandom;

    @Autowired
    public RetryPolicy(UaeEInvoiceProperties properties) {
        this(properties.retry(), () -> ThreadLocalRandom.current().nextDouble());
    }

    RetryPolicy(RetryProperties config, DoubleSupplier unitRandom) {
        this.config = config;
        this.unitRandom = unitRandom;
    }

    /**
     * @param attemptsMade   attempts already made, including the one that just failed (&gt;= 1)
     * @param firstAttemptAt when the first attempt started
     * @param now            current time
     * @return delay before the next attempt, or empty when no further attempt is allowed
     */
    public Optional<Duration> delayBeforeNextAttempt(int attemptsMade, Instant firstAttemptAt, Instant now) {
        if (!config.enabled() || attemptsMade >= config.maxAttempts()) {
            return Optional.empty();
        }
        double exp = config.initialDelay().toMillis() * Math.pow(config.multiplier(), Math.max(0, attemptsMade - 1));
        double capped = Math.min(exp, config.maxDelay().toMillis());
        double jitter = 1.0 + (unitRandom.getAsDouble() * 2.0 - 1.0) * config.jitter();
        Duration delay = Duration.ofMillis(Math.max(1L, Math.round(capped * jitter)));
        if (now.plus(delay).isAfter(firstAttemptAt.plus(config.window()))) {
            return Optional.empty();
        }
        return Optional.of(delay);
    }
}
