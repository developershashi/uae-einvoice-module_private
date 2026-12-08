package com.airtel.africa.regulatory.uae.dto;

/**
 * Answer to a JFC callback. {@code result} is {@code UPDATED} (document known) or {@code IGNORED} (document
 * unknown to ESB); both are HTTP 200 so JFC treats the callback as delivered.
 */
public record CallbackAck(String correlationId, String result) {
}
