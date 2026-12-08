package com.airtel.africa.regulatory.uae.config.properties;

import org.springframework.util.StringUtils;

/** JFC credentials ({@code x-api-key}, {@code secret-user}, {@code secret-password}). */
public record CredentialsProperties(String apiKey, String secretUser, String secretPassword) {

    public boolean isComplete() {
        return StringUtils.hasText(apiKey) && StringUtils.hasText(secretUser)
                && StringUtils.hasText(secretPassword);
    }

    @Override
    public String toString() {
        return "Credentials[apiKey=****, secretUser=****, secretPassword=****]";
    }
}
