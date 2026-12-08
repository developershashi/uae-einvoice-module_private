# UAE E-Invoicing: Low Level Design (ESB to JFC Fatoora)

| | |
|---|---|
| Service | `regulatory-service` (module: `com.airtel.africa.regulatory.uae`) |
| Ticket / Branch | AAE-29851 / `feature/AAE-29851_uae_e_invoicing` |
| Stack | Java 21, Spring Boot 3.2.4, Postgres (JPA), kernel lib |
| Target | JFC Fatoora, Peppol, API v1.2 |
| Sources | ERP, SV |
| Switch | `regulatory.authority.provider=UAE` + profile `uae` (deploy on KE OpCo) |

---

## 1. Purpose

ESB receives an e-invoice JSON from a source system (ERP or SV), forwards it **unchanged** to JFC, stores the
state, retries technical failures, and returns JFC's response **unchanged**.

Out of scope: building or signing the invoice, tax rules, field validation (JFC does that).

## 2. Context

```
ERP / SV  -->  Kong (authN)  -->  ESB (this module)  -->  Proxy  -->  JFC Fatoora
                                    |    ^
                                    v    |
                                 Postgres (txn, audit)
                                    |
                                    +--> ERP's DB table / SV's API (status delivery, per source, off by default)
```

- Kong authenticates the caller. ESB only checks that the `X-Source-System` may use the `X-Legal-Entity-Unit-Code`.
- ESB adds JFC headers (`x-api-key`, `secret-user`, `secret-password`, `legalentityunitcode`). Secrets are set in the deployed `application-uae-uat.properties` (prod: `application-uae-prod.properties`) (never committed).

## 3. Design rules

1. **Isolated:** all UAE code lives in one package and activates only when provider = UAE. MWRA, NG, TRA are untouched.
2. **Passthrough:** body is handled as UTF-8 text and never mapped or changed. ESB reads `DocumentNo` and only checks that the fields in `uae.einvoice.request.mandatory-fields` are present; JFC does all other validation.
3. **Kernel first:** `UaeException extends BaseException`; JFC is called through kernel `proxiedRestClient` (proxy, TLS, timeouts).
4. **Retry only technical failures;** business rejects go back to the caller.
5. **Everything durable in Postgres:** restart loses nothing.

## 4. APIs (3 for sources, 1 for JFC callbacks)

| # | Method | Path | Purpose |
|---|---|---|---|
| 1 | POST | `/v1/jfc/ComplianceDeliveryV2` | Submit invoice |
| 2 | POST | `/v1/jfc/ComplianceDelivery/document_submissions/event/{eventType}` | Submit event (status/ack) |
| 3 | GET | `/v1/jfc/ComplianceDelivery/received_documents/scope/{scope}` | Query received documents |

Required headers: `X-Source-System` (ERP/SV), `X-Legal-Entity-Unit-Code`, optional `X-Correlation-Id` (generated if absent).

**JFC callback (JFC to ESB), off by default** (`uae.einvoice.callback.enabled=true`)

| Method | Path | Purpose |
|---|---|---|
| POST | `/v1/jfc/callback` | JFC reports a new compliance or delivery status of a document |

- One endpoint for all events and legal entities. Caller is JFC, so no `X-Source-System`. JFC is authenticated by the API gateway in front of ESB (OAuth bearer token, valid 180 s; gateway headers `ASP-OPCO`, `ASP-Consumer-Id`, `ASP-Consumer-Txn-Id`). The shared secret header `X-Callback-Secret` is optional: checked (constant time) only when `uae.einvoice.callback.secret` is set. ESB must be reachable only through the gateway when no secret is set.
- Flow: check secret if configured (else 401 `ESB-401-002`), read JSON, take `documentUUID` and the two status blocks (paths are config), `TxnStore.applyCallbackStatus` updates every row with that document id, status sync is queued, audit `CALLBACK_RECEIVED`, answer `200 {correlationId, status:SUCCESS, code:UPDATED, message}`; every callback answer (success and error) uses the one `CallbackResponse` body.
- Repeated callback: no change. Unknown document: `200` with `code=IGNORED`, audit `CALLBACK_UNKNOWN` (so JFC does not retry for ever). Missing document id: 400 `ESB-400-001`.
- Copy to ERP (DB update) or SV (HTTP call) runs later in the background worker, never inside the callback.
- Not built yet: the SV HTTP call (waiting for SV's endpoint details). A callback that arrives before ESB has stored the `documentUUID` of a just-submitted invoice is ignored; the submit response still carries its own status.
- Needs JFC to confirm: whether it sends callbacks, body format, how it authenticates, retry rule, source IPs.

## 5. Code structure

Everything is under `com.airtel.africa.regulatory.uae`. Layers call downwards only:
`controller -> service (interface) -> service.impl -> service.engine / persistence / client`.

| Package | Content | Job |
|---|---|---|
| `controller` | `UaeEInvoiceController`, `JfcCallbackController` | Routing only: read headers and body, call a service, return the answer |
| `service` | `InvoiceSubmissionService`, `JfcQueryService`, `JfcCallbackService`, `CallerAuthorizer` (interfaces) | What the module offers to the controllers |
| `service.impl` | `*Impl` of the four interfaces | Orchestration: authorize, registerSubmission, attemptSubmission, respond |
| `service.engine` | `SubmissionExecutor`, `OutcomeClassifier`, `RetryPolicy` | One JFC attempt, classify the answer, backoff rule |
| `scheduler` | `RetryScheduler`, `RetryProcessor` | Background retry worker |
| `client` | `JfcClient` (interface), `RestClientJfcClient`, `JfcTechnicalException` | Calls JFC through kernel `proxiedRestClient` |
| `persistence` | `TxnStore`, `AuditTrail` | All state changes, one short DB transaction each; audit rows |
| `persistence.entity` | `UaeTransaction`, `UaeAuditLog` | JPA entities (Lombok classes) |
| `persistence.repository` | `UaeTransactionRepository`, `UaeAuditLogRepository` | Spring Data repositories |
| `model` | `CallerContext`, `ProxyResult`, `Outcome`, `JfcResponse`, `Registration`, `RetryJob`, `ErpJob`, `Attempt`, `AttemptResult`, `CallbackResult`, `TxnState`, `StatusSyncState` | Internal value objects (records) and enums |
| `dto` | `EsbErrorResponse` (source APIs), `CallbackResponse` (callback, success and error) | JSON bodies ESB itself returns |
| `exception` | `UaeException`, `UaeExceptionHandler` | Errors raised by ESB and their JSON rendering |
| `filter` | `CorrelationIdFilter` | Sets and propagates `correlationId` (MDC) |
| `config` | `UaeEInvoiceConfig`, `ConditionalOnUaeEInvoice` | Bean wiring and the on/off switch |
| `config.properties` | `UaeEInvoiceProperties` + one `*Properties` record per section (`Jfc`, `Retry`, `Request`, `Callback`, `StatusSync`, `SyncSource`, ...) | Typed, validated configuration |
| `constants` | `UaeConstants`, `AuditEvent` | Header names, API paths, audit event names |
| `util` | `JsonSupport`, `WebSupport` | Small helpers, private to this module |
| `sync` | `StatusSyncWorker`, `SourceSystemNotifiers`, `SourceSystemNotifier` (`DatabaseSourceNotifier`, `HttpSourceNotifier`), `NotificationFailure` | Delivers status to ERP (DB) and SV (API) |

Why own `util` and not the shared `com.airtel.africa.regulatory.util`: the module stays isolated from the other
regulators; shared utilities can change for their needs and break UAE without anyone noticing.

Why records: immutable data with no boilerplate. Used for configuration, value objects and JSON bodies.
JPA entities are normal classes (Lombok) because JPA needs mutable, no-argument classes.

## 6. Submit flow

```
POST /ComplianceDeliveryV2
 1. CorrelationIdFilter           set correlationId
 2. CallerAuthorizer              source system allowed for legal entity? else 403
 3. Read Document.BasicInfo.DocumentNo   missing -> 400 ESB-400-001
 3b. Check request.mandatory-fields        first missing/blank field -> 400 ESB-400-001 (field = path)
 4. TxnStore.register()           insert row SUBMITTING
                                  exists + not allowed to resend -> 409
 5. SubmissionExecutor            call JFC (kernel client)
 6. OutcomeClassifier decides:
      JFC 2xx                     -> ACCEPTED   (store documentUUID)
      JFC business reject (4xx)   -> REJECTED   (no retry)
      technical failure           -> RETRY_PENDING (retry worker)
      ESB/JFC platform problem    -> ERROR      (no retry)
 7. Return JFC body and status unchanged
```

For technical failure on the first call the caller gets JFC's/ESB's `502/503` body; retry continues in background.

## 7. State machine (`TxnState`)

```
SUBMITTING --> ACCEPTED
           --> REJECTED                       (fix data, resend same DocumentNo)
           --> ERROR                          (resend allowed)
           --> RETRY_PENDING <--> RETRYING --> ACCEPTED / REJECTED / ERROR
                              --> DEAD        (retries exhausted)
```

In flight = `SUBMITTING`, `RETRYING` (a second submit is rejected with 409).

## 8. Retry

| Item | Value |
|---|---|
| Retried | IOException, timeout, HTTP 408/425/429/502/503/504, JFC Resend codes `W-50001`, `Y-60001`, `K-3000[1-8]`, `I-500-400` |
| Never retried | Validation or business reject |
| Attempts | `uae.einvoice.retry.max-attempts=4` (1 call + 3 retries) |
| Delay | 1m, then x5 (about 1m, 5m, 25m), +/-20% jitter, cap 30m |
| Window | 24h from first attempt |
| Worker | Poll every 15s, `FOR UPDATE SKIP LOCKED`, lease 10m (safe with many instances) |
| Exhausted | State `DEAD`, ERROR log, audit row |

**After DEAD** (manual today): set `state='RETRY_PENDING', attempt_count=0, next_attempt_at=now()` for that row, or set `state='ERROR'` and let the source resend.

**If our own Postgres is down:** no row exists, so no retry. Caller gets `503 ESB-503-001` and must resend.

## 9. Duplicate guard

Unique key `(legal_entity_unit_code, document_no)` plus `@Version` (race safe).

| Existing state | Check on (default) | Check off |
|---|---|---|
| REJECTED, ERROR | resend allowed | allowed |
| ACCEPTED, RETRY_PENDING, DEAD | 409 | allowed |
| SUBMITTING, RETRYING | 409 | 409 |

Flag: `uae.einvoice.duplicate.check-enabled` (open point with JFC).
A resend re-opens the same row (attempts reset, old result cleared); history stays in audit.

## 10. Database (Postgres, script `uae-einvoice-schema.sql`)

**Databases used**

| # | Database | Owner | Used for | Tables |
|---|---|---|---|---|
| 1 | Postgres (app main DB, `PostgresDBConfig`) | ESB | State, retry, dead-letter, audit | `uae_einvoice_txn`, `uae_einvoice_audit` |
| 2 | ERP's own DB (optional, off) | ERP team | Copy of JFC result | ERP's table, we only `UPDATE` |

Mongo, Redis, Kafka exist in the app but the UAE module does not use them.

**ER diagram**

```
 uae_einvoice_txn  (1 row per invoice)              uae_einvoice_audit  (many rows per invoice)
+---------------------------------------+          +------------------------------------+
| PK id                    varchar(36)  |<---------| id (PK)                bigint      |
| UK legal_entity_unit_code varchar(64) |   1 : N  | FK txn_id              varchar(36) |
| UK document_no           varchar(255) |          |    correlation_id      varchar(64) |
|    version               bigint       |          |    source_system       varchar(64) |
|    source_system         varchar(64)  |          |    legal_entity_unit_code          |
|    correlation_id        varchar(64)  |          |    event               varchar(32) |
|    state                 varchar(16)  |          |    http_status         integer     |
|    attempt_count         integer      |          |    detail              varchar(1000)|
|    first_attempt_at      timestamptz  |          |    payload             text        |
|    next_attempt_at       timestamptz  |          |    created_at          timestamptz |
|    last_http_status      integer      |          +------------------------------------+
|    last_error            varchar(1000)|
|    last_response         text         |          ERP's own table (external, optional)
|    request_payload       text         |          +------------------------------------+
|    document_uuid         varchar(64)  |  UPDATE  | <document_no col>   (key)          |
|    compliance_status     varchar(32)  |--------->| <legal_entity col>  (key, optional)|
|    delivery_status       varchar(32)  | by ERP   | <state col>, <compliance col>,     |
|    sync_state        varchar(12)  | sync     | <delivery col>, <uuid col>,        |
|    sync_attempts     integer      | worker   | <error col>, <updated_at col>      |
|    next_sync_at      timestamptz  |          +------------------------------------+
|    last_sync_error        varchar(500) |
|    created_at, updated_at timestamptz |
+---------------------------------------+
UK = unique together (legal_entity_unit_code + document_no)
```

The link `txn_id` is logical (no database FK), so audit rows are never blocked or deleted with the invoice row.

**`uae_einvoice_txn`** (one row per invoice)

| Group | Columns |
|---|---|
| Identity | `id`, `source_system`, `legal_entity_unit_code`, `document_no`, `correlation_id` |
| State | `state`, `attempt_count`, `first_attempt_at`, `next_attempt_at` |
| JFC result | `document_uuid`, `compliance_status`, `delivery_status`, `last_http_status`, `last_error`, `last_response` |
| Replay | `request_payload` (original request) |
| Status sync | `sync_state`, `sync_attempts`, `next_sync_at`, `last_sync_error` |
| Other | `version`, `created_at`, `updated_at` |

Constraints/indexes: unique `(legal_entity_unit_code, document_no)`; `(state, next_attempt_at)`; `(sync_state, next_sync_at)`; `(legal_entity_unit_code, document_uuid)`.

**`uae_einvoice_audit`** (append only): `txn_id`, `correlation_id`, `source_system`, `legal_entity_unit_code`, `event`, `http_status`, `detail`, `payload` (only if `audit.store-bodies=true`), `created_at`.

Tables are created by the script, or by Hibernate when `ddl-auto=update`.

## 11. Error response

```json
{ "correlationId": "...", "errors": [ { "code": "ESB-400-001", "field": "...", "description": "..." } ] }
```

| Code | HTTP | Meaning |
|---|---|---|
| ESB-400-001..005 | 400 | Bad or missing request data / header |
| ESB-401-001 | 401 | Unknown source system |
| ESB-401-002 | 401 | JFC callback: wrong or missing secret (only when a secret is configured) |
| ESB-403-001 | 403 | Source not allowed for this legal entity |
| ESB-409-001 | 409 | Duplicate / in flight |
| ESB-500-001 | 500 | Internal error |
| ESB-502-001/002 | 502 | JFC unreachable or bad response |
| ESB-503-001 | 503 | ESB database unavailable |

JFC's own responses are returned as received (not wrapped).

## 12. Status delivery to the source system (ERP database, SV API)

After JFC answers, and again whenever a callback changes the status, ESB tells the system that sent the invoice. The source is the stored `source_system` (value of `X-Source-System`). One worker serves all sources; what differs is configuration under `uae.einvoice.status-sync.sources.<SOURCE>` (a new source = a new block, no code). Each source has its own `enabled` (default false).

| Source | `type` | What happens | Classes |
|---|---|---|---|
| ERP | `DB` | `UPDATE <table> SET <cols> WHERE <invoice-no column> = ? [AND <entity column> = ?]` on the ERP Oracle staging table (`BTVL.ASI_UAE_AR_INV_HDR_STG`) | `DatabaseSourceNotifier` |
| SV | `HTTP` | `POST`/`PUT` to SV's URL; body from `body-template` with `{{documentNo}}`-style placeholders; optional credential header | `HttpSourceNotifier` |

Flow: `TxnStore.queueStatusSync` marks the row `sync_state=PENDING` (only if that source is enabled) -> `StatusSyncWorker` (every 10 s) claims a row (`SKIP LOCKED`, lease) -> `SourceSystemNotifiers.findFor()` -> `notifier.notifyStatus(job)` -> `markStatusSynced` / `scheduleStatusSyncRetry` / `markStatusSyncFailed`.

- **ERP column mapping** (`...ERP.columns.<COLUMN>=<source>`): `@name` is an ESB value (`documentNo`, `legalEntityUnitCode`, `documentUuid`, `state`, `complianceStatus`, `deliveryStatus`, `error`, `correlationId`, `eventTime`); anything else is a dotted path in the stored JFC response document (for example `eDelivery.errors`; objects/arrays are written as JSON text, a missing value as NULL). The shipped config maps all 19 `RES_*` columns of `JFC_JSON_to_ERP_staging_maping.xlsx`.
- Private Hikari pool `uae-sync-<SOURCE>` (not a Spring `DataSource`), lazy start, so ESB boots even if the ERP DB is down. Table and column names are validated by regex; values are bind parameters only.
- SV: values are JSON-escaped; `{{jfcResponse}}` inserts JFC's answer as is. HTTP statuses in `success-statuses` end the job; `permanent-failure-statuses` (default 400, 404, 409, 422) give up at once; anything else, and network errors, are retried. Plain client (no OpCo proxy), credential and body are never logged.
- Runs off the request path: a slow ERP DB or SV API never slows JFC calls or the callback answer.
- Retry (all sources): 20 attempts, 30 s x2 up to 15 min, then `FAILED` + ERROR log. 0 rows updated in the ERP table counts as a failed attempt (retried).
- Pending: the ERP column that identifies the row (`status-sync.sources.ERP.document-no-column`); ERP status values if they want codes instead of JFC text; SV URL, authentication, body.

## 13. Configuration (`application-uae-uat.properties`; production: `application-uae-prod.properties`)

One complete file per environment, no shared base file: `application-uae-uat.properties` holds every UAE setting for UAT (JFC staging URL and credentials, ERP UAT database and column mapping, SV, legal entities, retry, switches). Production gets its own `application-uae-prod.properties` (copy, then change the environment values).

| Key | Default | Note |
|---|---|---|
| `regulatory.authority.provider` | | Must be `UAE` |
| `uae.einvoice.jfc.base-url` | | JFC base URL |
| `uae.einvoice.jfc.api-path` | `/api/v1.2/eInvoice` | |
| `uae.einvoice.jfc.use-kernel-client` | `true` | `false` = dedicated client |
| JFC credentials | empty in repo, filled in the deployed file | `x-api-key`, `secret-user`, `secret-password` (per entity possible); never commit real values |
| `uae.einvoice.sources.*` | | Allowed source system and legal entity pairs |
| `uae.einvoice.callback.*` | off | Enable, optional secret header and secret, JSON paths of document id and statuses |
| `uae.einvoice.request.mandatory-fields` | `Document.BasicInfo.DocumentNo`, `Document.Seller.EndpointID`, `Document.Buyer.EndpointID` | Dotted JSON paths that must be present and not blank. Add more when JFC confirms them |
| `uae.einvoice.duplicate.check-enabled` | `true` | |
| `uae.einvoice.retry.*` | see section 8 | |
| `uae.einvoice.audit.store-bodies` | `true` | Bodies hold buyer/seller data; decide before go-live whether to keep true |
| `uae.einvoice.status-sync.*` | off | Section 12 (ERP database, SV API) |

Kernel settings that apply to the JFC call: `restclient.proxy.enabled` (+ `PROXY_URL`, `PROXY_PORT`), `resttemplate.timeout.enabled`, `restclient.connection.timeout`, `restclient.read.timeout` (ms, global).
Activate: `spring.profiles.active=<opco>,uae-uat` (UAE profile last so it wins over the OpCo profile; the service refuses to start while the JFC credentials are empty).

## 14. Logging

- SLF4J with `correlationId` in MDC on every line; one line per attempt: txn, legal entity, doc, attempt, outcome.
- ERROR level only for: `DEAD`, status sync `GAVE UP`, unexpected failures (alert on these).
- Never log secrets. Kernel's request/response logger prints bodies and headers, so **verify** masking of `x-api-key`, `secret-user`, `secret-password` and buyer/seller data, and keep `persist.logs.to.*.db=false`.

## 15. Security

- Auth at Kong; ESB authorizes source to legal entity only (config, optional).
- Secrets only in the deployed config, never committed, never in logs; `ErpDb.toString()` masks user and password.
- No SQL from input: ERP table/column names regex-validated, values bound.
- Redirects disabled on the dedicated client; JFC response never reflected into SQL or logs unmasked.

## 16. Test and verify checklist

1. App starts with provider UAE; log shows `JFC client = kernel proxiedRestClient`.
2. Valid invoice: 200, row `ACCEPTED`, `document_uuid` set.
3. Bad data: JFC reject returned as is, row `REJECTED`, then corrected resend works.
4. Same `DocumentNo` twice (check on): second call 409.
5. JFC down: row `RETRY_PENDING`, 3 retries, then `DEAD` + ERROR log.
6. Two instances: no row processed twice.
7. Logs: no secrets visible.

## 17. Open points

| # | Point | Owner |
|---|---|---|
| 1 | Duplicate rule: does JFC police duplicates itself? | JFC |
| 2 | JFC Resend codes confirmed as retryable | JFC |
| 3 | Service Accounting Code Scheme (contract inconsistent) | JFC |
| 4 | One JFC API key for all legal entities? | JFC |
| 5 | ERP: invoice-number column of the staging table, DB password, network ESB to 172.23.120.18:1524 | ERP team, DevOps |
| 6 | SV callback API (URL, body, auth, retry rules) | SV team |
| 7 | DEAD replay API and DEAD alert | ESB (not built) |
| 8 | KE OpCo proxy, certificate, kernel timeout and log masking | Platform |

## 18. Known limits

- JFC accepted but our DB write failed: caller gets JFC's answer, no retry.
- Lease expiry during a slow attempt can resend once; JFC may answer duplicate.
- Kernel timeouts are global; `resttemplate.timeout.enabled=false` means no timeout.
