package com.airtel.africa.regulatory.uae.model;

/**
 * Result of an attempt.
 *
 * @param response       JFC answer, null when JFC was not reached
 * @param retryScheduled true when a retry was scheduled
 * @param deadLettered   true when the document was dead-lettered
 */
public record AttemptResult(Outcome outcome, JfcResponse response, boolean retryScheduled, boolean deadLettered) {
}
