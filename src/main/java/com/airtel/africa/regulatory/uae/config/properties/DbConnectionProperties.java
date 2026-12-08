package com.airtel.africa.regulatory.uae.config.properties;

import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.StringUtils;

import java.time.Duration;

/** Connection to a source system's database. The password has no default and is never printed. */
public record DbConnectionProperties(
        String url,
        String username,
        String password,
        /** Optional; the driver is normally found from the URL. */
        String driverClassName,
        @DefaultValue("3") int maxPoolSize,
        @DefaultValue("5s") Duration connectTimeout,
        @DefaultValue("10s") Duration queryTimeout) {

    public boolean isComplete() {
        return StringUtils.hasText(url) && StringUtils.hasText(username) && StringUtils.hasText(password);
    }

    @Override
    public String toString() {
        return "Db[url=" + url + ", username=****, password=****]";
    }
}
