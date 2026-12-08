package com.airtel.africa.regulatory.uae.config.properties;

import org.springframework.boot.context.properties.bind.DefaultValue;

/** Audit trail settings. */
public record AuditProperties(@DefaultValue("true") boolean storeBodies) {
}
