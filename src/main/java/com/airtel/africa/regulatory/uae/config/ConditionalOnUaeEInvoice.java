package com.airtel.africa.regulatory.uae.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Activates a bean only when this deployment serves UAE e-invoicing
 * ({@code regulatory.authority.provider=UAE}). Same switch the other regulators use, so a deployment
 * that is not UAE never loads any UAE bean, table mapping or scheduler.
 */
@Target({ElementType.TYPE, ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
@Documented
@ConditionalOnProperty(prefix = "regulatory", name = "authority.provider", havingValue = "UAE")
public @interface ConditionalOnUaeEInvoice {
}
