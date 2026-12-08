package com.airtel.africa.regulatory.uae.config.properties;

import org.springframework.boot.context.properties.bind.DefaultValue;

import java.util.Set;

/** A configured source system and the legal entity units it may use ({@code *} = any). */
public record SourceProperties(@DefaultValue Set<String> legalEntities) {

    public SourceProperties {
        legalEntities = Set.copyOf(legalEntities);
    }

    public boolean allows(String legalEntityUnitCode) {
        return legalEntities.contains("*") || legalEntities.contains(legalEntityUnitCode);
    }
}
