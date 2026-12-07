package com.airtel.africa.regulatory.uae.service;

/**
 * What ESB returns to the source system: the JFC HTTP status and body, unchanged.
 *
 * @param status HTTP status to return
 * @param body   JSON body to return (UTF-8)
 */
public record ProxyResult(int status, String body) {
}
