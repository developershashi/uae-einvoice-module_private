package com.airtel.africa.regulatory.uae.model;

import java.time.Instant;
import java.util.Map;
import java.util.Set;

/**
 * One status that must be delivered to a source system (ERP database or SV API). Carries everything a notifier may
 * need so the notifier never reads ESB's own database.
 *
 * @param jfcResponse the last JFC answer stored for the document, as JFC sent it (may be null)
 */
public record StatusSyncJob(String txnId, String sourceSystem, String legalEntityUnitCode, String documentNo,
                      String correlationId, TxnState state, String complianceStatus, String deliveryStatus,
                      String documentUuid, String error, String jfcResponse, int attemptNo, Instant updatedAt) {

    /** Names a notifier configuration may use as the source of a value (DB: {@code @name}, HTTP: {@code {{name}}}). */
    public static final Set<String> VALUE_NAMES = Set.of("documentNo", "legalEntityUnitCode", "documentUuid",
            "state", "complianceStatus", "deliveryStatus", "error", "correlationId", "eventTime", "jfcResponse");

    /**
     * Value of one of {@link #VALUE_NAMES}.
     *
     * @param stateValues optional rename of ESB states for the receiving system; unmapped states keep their name
     */
    public String value(String name, Map<TxnState, String> stateValues) {
        return switch (name) {
            case "documentNo" -> documentNo;
            case "legalEntityUnitCode" -> legalEntityUnitCode;
            case "documentUuid" -> documentUuid;
            case "state" -> state == null ? null : stateValues.getOrDefault(state, state.name());
            case "complianceStatus" -> complianceStatus;
            case "deliveryStatus" -> deliveryStatus;
            case "error" -> error;
            case "correlationId" -> correlationId;
            case "eventTime" -> updatedAt == null ? null : updatedAt.toString();
            case "jfcResponse" -> jfcResponse;
            default -> null;
        };
    }
}
