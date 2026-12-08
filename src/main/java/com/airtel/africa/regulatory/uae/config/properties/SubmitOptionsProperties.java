package com.airtel.africa.regulatory.uae.config.properties;

import org.springframework.boot.context.properties.bind.DefaultValue;

/** Constant JFC submit query options (contract section 4.3). */
public record SubmitOptionsProperties(
        @DefaultValue("1") int saveXml,
        @DefaultValue("1") int submit,
        @DefaultValue("1") int getXmlQrCodeOnly,
        @DefaultValue("0") int getQrCodeOnly,
        @DefaultValue("0") int base64) {
}
