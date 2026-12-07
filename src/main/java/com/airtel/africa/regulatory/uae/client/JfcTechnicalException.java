package com.airtel.africa.regulatory.uae.client;

/** JFC could not be reached (connect, TLS, read timeout, I/O). A technical failure: safe to retry. */
public class JfcTechnicalException extends RuntimeException {

    public JfcTechnicalException(String message, Throwable cause) {
        super(message, cause);
    }
}
