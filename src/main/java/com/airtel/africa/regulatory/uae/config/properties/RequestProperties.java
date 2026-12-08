package com.airtel.africa.regulatory.uae.config.properties;

import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.Assert;

import java.util.List;

/**
 * Checks ESB makes on an incoming invoice before it is stored and sent to JFC. The body itself is never
 * mapped or changed: ESB only looks whether each listed field is present and not blank.
 *
 * @param mandatoryFields dotted JSON paths that must be present, for example
 *                        {@code Document.Seller.EndpointID}. Empty list = no field check.
 *                        {@code Document.BasicInfo.DocumentNo} is always required (it is the document key).
 */
public record RequestProperties(
        @DefaultValue({"Document.BasicInfo.DocumentNo", "Document.Seller.EndpointID",
                "Document.Buyer.EndpointID"}) List<String> mandatoryFields) {

    private static final java.util.regex.Pattern PATH =
            java.util.regex.Pattern.compile("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)*");

    public RequestProperties {
        mandatoryFields = mandatoryFields == null ? List.of() : mandatoryFields.stream()
                .map(String::trim).filter(s -> !s.isEmpty()).distinct().toList();
        mandatoryFields.forEach(path -> Assert.isTrue(PATH.matcher(path).matches(),
                "uae.einvoice.request.mandatory-fields: '" + path
                        + "' must be a dotted path such as Document.Seller.EndpointID"));
    }
}
