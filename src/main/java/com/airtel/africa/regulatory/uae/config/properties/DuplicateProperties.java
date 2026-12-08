package com.airtel.africa.regulatory.uae.config.properties;

import org.springframework.boot.context.properties.bind.DefaultValue;

/** ESB-side duplicate protection on (legalEntityUnitCode, DocumentNo). */
public record DuplicateProperties(@DefaultValue("true") boolean checkEnabled) {
}
