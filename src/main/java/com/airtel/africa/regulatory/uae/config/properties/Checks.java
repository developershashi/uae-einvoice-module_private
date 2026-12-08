package com.airtel.africa.regulatory.uae.config.properties;

import java.time.Duration;

/** Small checks shared by the properties records. */
final class Checks {

    private Checks() {
    }

    /** True for a non-null, non-zero, non-negative duration. */
    static boolean positive(Duration d) {
        return d != null && !d.isZero() && !d.isNegative();
    }
}
