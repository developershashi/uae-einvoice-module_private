# UAE E-Invoicing: Database Design

Postgres, schema `public`. Script: `src/main/resources/uae-einvoice-schema.sql`
(or Hibernate `ddl-auto=update`). Entities: `UaeTransaction`, `UaeAuditLog`.

## 1. Databases

| # | Database | Owner | Used for |
|---|---|---|---|
| 1 | Postgres (app main DB, `PostgresDBConfig`) | ESB | Tables `uae_einvoice_txn`, `uae_einvoice_audit` |
| 2 | ERP's own DB (optional, off by default) | ERP team | ESB only `UPDATE`s the ERP's status table (section 7) |

Mongo, Redis, Kafka exist in the app but the UAE module does not use them.

## 2. ER diagram

```
 uae_einvoice_txn  (1 row per invoice)               uae_einvoice_audit  (many rows per invoice)
+----------------------------------------+          +-------------------------------------+
| PK id                     varchar(36)  |<---------| PK id                  bigint (auto)|
| UK legal_entity_unit_code varchar(64)  |   1 : N  | FK txn_id              varchar(36)  |
| UK document_no            varchar(255) | (logical |    correlation_id      varchar(64)  |
|    version                bigint       |  link,   |    source_system       varchar(64)  |
|    source_system          varchar(64)  |  no DB   |    legal_entity_unit_code varchar(64)|
|    correlation_id         varchar(64)  |  FK)     |    event               varchar(32)  |
|    state                  varchar(16)  |          |    http_status         integer      |
|    attempt_count          integer      |          |    detail              varchar(1000)|
|    first_attempt_at       timestamptz  |          |    payload             text         |
|    next_attempt_at        timestamptz  |          |    created_at          timestamptz  |
|    last_http_status       integer      |          +-------------------------------------+
|    last_error             varchar(1000)|
|    last_response          text         |          ERP's own table (external, optional)
|    request_payload        text         |          +-------------------------------------+
|    document_uuid          varchar(64)  |  UPDATE  | <document_no col>      (key)        |
|    compliance_status      varchar(32)  |--------->| <legal_entity col>     (key, opt.)  |
|    delivery_status        varchar(32)  | by ERP   | <state col>  <compliance col>       |
|    sync_state         varchar(12)  | sync     | <delivery col>  <uuid col>          |
|    sync_attempts      integer      | worker   | <error col>  <updated_at col>       |
|    next_sync_at       timestamptz  |          +-------------------------------------+
|    last_sync_error         varchar(500) |
|    created_at             timestamptz  |
|    updated_at             timestamptz  |
+----------------------------------------+
UK = unique together (legal_entity_unit_code, document_no)
```

`txn_id` is a logical link only (no database foreign key): audit rows are never blocked, and an invoice that is
reopened or resent keeps its full history.

## 3. Table `uae_einvoice_txn`

One row per invoice (per legal entity + DocumentNo). Holds current state, the original request and the last JFC answer.
State `DEAD` is the dead-letter store, so there is no separate DLQ table.

| Column | Type | Null | Purpose |
|---|---|---|---|
| `id` | varchar(36) | NO | Primary key, random UUID |
| `version` | bigint | NO | Optimistic lock (`@Version`), blocks two parallel submits of the same document |
| `source_system` | varchar(64) | NO | `ERP` or `SV` (header `X-Source-System`) |
| `legal_entity_unit_code` | varchar(64) | NO | Header `X-Legal-Entity-Unit-Code`, part of the unique key |
| `document_no` | varchar(255) | NO | `Document.BasicInfo.DocumentNo`, part of the unique key |
| `correlation_id` | varchar(64) | yes | Request id for log tracing, latest attempt |
| `state` | varchar(16) | NO | See section 5 |
| `attempt_count` | integer | NO | Attempts made so far (first call counts as 1) |
| `first_attempt_at` | timestamptz | NO | Start of the retry window |
| `next_attempt_at` | timestamptz | yes | Next retry time, or lease expiry while an attempt runs; null when finished |
| `last_http_status` | integer | yes | Last JFC HTTP status (null if JFC was not reached) |
| `last_error` | varchar(1000) | yes | Short reason of the last failure (null when ACCEPTED) |
| `last_response` | text | yes | Last JFC response body, as received |
| `request_payload` | text | NO | Original request JSON, used for retry and replay |
| `document_uuid` | varchar(64) | yes | JFC `documentUUID` once accepted |
| `compliance_status` | varchar(32) | yes | JFC compliance status (from submit or status call) |
| `delivery_status` | varchar(32) | yes | JFC delivery status |
| `sync_state` | varchar(12) | yes | `PENDING`, `DONE`, `FAILED`; null = nothing to sync |
| `sync_attempts` | integer | NO, default 0 | Attempts to write to the ERP table |
| `next_sync_at` | timestamptz | yes | Next ERP write time, or lease expiry |
| `last_sync_error` | varchar(500) | yes | Last ERP write failure |
| `created_at` | timestamptz | NO | Row creation |
| `updated_at` | timestamptz | NO | Last change (also used as the data version for status sync) |

Constraints and indexes

| Name | Definition | Why |
|---|---|---|
| `uae_einvoice_txn_pkey` | PK (`id`) | |
| `uk_uae_einvoice_txn_entity_document_no` | UNIQUE (`legal_entity_unit_code`, `document_no`) | Duplicate guard |
| `ck_uae_txn_state` | CHECK state IN (SUBMITTING, ACCEPTED, REJECTED, RETRY_PENDING, RETRYING, ERROR, DEAD) | Only valid states |
| `ix_uae_txn_state_next_attempt` | (`state`, `next_attempt_at`) | Retry worker finds due rows |
| `ix_uae_txn_sync_state_next` | (`sync_state`, `next_sync_at`) | status-sync worker finds due rows |
| `ix_uae_txn_entity_document_uuid` | (`legal_entity_unit_code`, `document_uuid`) | Status call finds the row by JFC id |
| `ix_uae_txn_document_uuid` | (`document_uuid`) | JFC callback finds the row by JFC id alone |

## 4. Table `uae_einvoice_audit`

Append only: rows are inserted, never updated or deleted by the service.

| Column | Type | Null | Purpose |
|---|---|---|---|
| `id` | bigint, identity | NO | Primary key |
| `txn_id` | varchar(36) | yes | Link to `uae_einvoice_txn.id` (null for status/received calls and rejected requests) |
| `correlation_id` | varchar(64) | yes | Request id |
| `source_system` | varchar(64) | yes | ERP / SV |
| `legal_entity_unit_code` | varchar(64) | yes | Legal entity |
| `event` | varchar(32) | NO | See section 5 |
| `http_status` | integer | yes | HTTP status of that step |
| `detail` | varchar(1000) | yes | Short text, for example `attempt=2 next in PT5M` |
| `payload` | text | yes | Body, stored only when `uae.einvoice.audit.store-bodies=true` (code and properties default: true; holds buyer/seller data, see open points) |
| `created_at` | timestamptz | NO | Event time |

Indexes: `ix_uae_audit_txn_id` (`txn_id`), `ix_uae_audit_correlation_id` (`correlation_id`).

## 5. Allowed values

**`uae_einvoice_txn.state`**

| Value | Meaning | Final? |
|---|---|---|
| `SUBMITTING` | First attempt running | no |
| `ACCEPTED` | JFC accepted, `document_uuid` stored | yes |
| `REJECTED` | JFC business reject; fix data and resend | yes |
| `RETRY_PENDING` | Technical failure, waiting for next retry | no |
| `RETRYING` | A retry is running | no |
| `ERROR` | ESB/JFC platform problem or credential error, not retried; resend allowed | yes |
| `DEAD` | Retries exhausted, needs manual action | yes (manual) |

**`sync_state`:** `PENDING` (waiting or retry), `DONE`, `FAILED` (gave up).

**`uae_einvoice_audit.event`**

| Event | Written when |
|---|---|
| `SOURCE_REQUEST` | Request received from ERP/SV (also when refused, for example duplicate) |
| `JFC_EXCHANGE` | JFC answered (any HTTP status) |
| `JFC_UNREACHABLE` | JFC not reachable (timeout, network) |
| `RETRY_SCHEDULED` | A retry was planned |
| `DEAD_LETTERED` | Retry budget spent |
| `STATUS_CALL` | Event/status API called |
| `RECEIVED_CALL` | Received-documents API called (only response size is stored) |
| `CALLBACK_RECEIVED` | JFC callback applied to a known document |
| `CALLBACK_UNKNOWN` | JFC callback for a document ESB does not know |

## 6. Operations: what happens, when, on which table

| # | When | Operation | Table / columns |
|---|---|---|---|
| 1 | Submit API called | SELECT by (`legal_entity_unit_code`, `document_no`) | txn |
| 2 | Document is new | INSERT row: `state=SUBMITTING`, `attempt_count=1`, `first_attempt_at=now`, `next_attempt_at=now+lease`, `request_payload` | txn |
| 3 | Document exists and may be resent (REJECTED or ERROR; with duplicate check off: anything not in flight) | UPDATE (reopen): same as 2, old result and sync fields cleared; `@Version` check fails if another request got there first | txn |
| 4 | Document exists and may not be resent, or parallel submit | No change; caller gets 409 | audit INSERT only |
| 5 | Request accepted for processing | INSERT `SOURCE_REQUEST` (payload only if enabled) | audit |
| 6 | After every JFC call | INSERT `JFC_EXCHANGE` or `JFC_UNREACHABLE` | audit |
| 7 | JFC accepted | UPDATE `state=ACCEPTED`, `document_uuid`, `compliance_status`, `delivery_status`, `last_response`, `next_attempt_at=null`; queue status sync | txn |
| 8 | JFC rejected | UPDATE `state=REJECTED`, `last_error`, `last_response`, `next_attempt_at=null`; queue status sync | txn |
| 9 | Platform or credential error | UPDATE `state=ERROR`, same fields; queue status sync | txn |
| 10 | Technical failure, budget left | UPDATE `state=RETRY_PENDING`, `next_attempt_at=now+backoff`, `last_error`, `last_http_status`; INSERT `RETRY_SCHEDULED` | txn, audit |
| 11 | Retry worker, every 15 s | SELECT rows with `state IN (RETRY_PENDING, RETRYING, SUBMITTING)` and `next_attempt_at <= now`, `FOR UPDATE SKIP LOCKED`, one at a time; UPDATE `state=RETRYING`, `attempt_count+1`, `next_attempt_at=now+lease` (also picks up rows whose instance crashed, after lease 10 m) | txn |
| 12 | Retry fails again | Same as 10 | txn, audit |
| 13 | Retry budget spent (4 attempts or 24 h) | UPDATE `state=DEAD`, `next_attempt_at=null`; INSERT `DEAD_LETTERED`; queue status sync; ERROR log | txn, audit |
| 14 | Status/event API called | INSERT `STATUS_CALL`; then SELECT by (`legal_entity_unit_code`, `document_uuid`) and UPDATE `compliance_status`, `delivery_status`, `updated_at`; queue status sync (best effort) | audit, txn |
| 15 | Received-documents API called | INSERT `RECEIVED_CALL` (size only) | audit |
| 15b | JFC callback received | SELECT by `document_uuid`; UPDATE `compliance_status`, `delivery_status`, `updated_at` only when a value is new; queue status sync; INSERT `CALLBACK_RECEIVED` (or `CALLBACK_UNKNOWN`) | txn, audit |
| 16 | Status sync queued (7, 8, 9, 13, 14) | UPDATE `sync_state=PENDING`, `sync_attempts=0`, `next_sync_at=now`, `last_sync_error=null` (only when status sync is enabled for that source system) | txn |
| 17 | Status-sync worker, every 10 s | SELECT `sync_state='PENDING'` and `next_sync_at <= now`, `FOR UPDATE SKIP LOCKED`; UPDATE `sync_attempts+1`, `next_sync_at=now+lease` | txn |
| 18 | Status delivered | ERP: `UPDATE <ERP table> ... WHERE <doc no> = ?` in the ERP DB; SV: HTTP call to SV's URL; success: `sync_state=DONE` (only if `updated_at` unchanged meanwhile, otherwise stays PENDING to copy the newer status) | ERP table, txn |
| 19 | ERP write fails or 0 rows | UPDATE `next_sync_at=now+backoff`, `last_sync_error`; after 20 attempts `sync_state=FAILED` + ERROR log | txn |
| 20 | Manual (support), after fixing the cause | UPDATE DEAD row to `RETRY_PENDING` (section 8) | txn |

No DELETE or archive job exists. Rows stay forever (see section 9).

## 7. ERP's table (provided by ERP team, not created by us)

ESB runs one statement per sync, built from config (table and column names are validated; values are bind parameters):

```sql
UPDATE <table>
   SET <state-col> = ?, <compliance-col> = ?, <delivery-col> = ?, <uuid-col> = ?, <error-col> = ?,
       <updated-at-col> = CURRENT_TIMESTAMP
 WHERE <document-no-col> = ? [AND <legal-entity-col> = ?]
```

Only columns that are configured are set. Pending from ERP team: DB type and URL, table, columns, key, status values, DB user, network.

## 8. Support queries

```sql
-- Dead-lettered invoices
SELECT legal_entity_unit_code, document_no, attempt_count, last_http_status, last_error, updated_at
  FROM public.uae_einvoice_txn WHERE state = 'DEAD' ORDER BY updated_at;

-- Replay one dead invoice after JFC is healthy
UPDATE public.uae_einvoice_txn
   SET state = 'RETRY_PENDING', attempt_count = 0, next_attempt_at = now()
 WHERE state = 'DEAD' AND legal_entity_unit_code = '<ENTITY>' AND document_no = '<DOC_NO>';

-- Full history of one invoice
SELECT created_at, event, http_status, detail
  FROM public.uae_einvoice_audit
 WHERE txn_id = (SELECT id FROM public.uae_einvoice_txn
                  WHERE legal_entity_unit_code = '<ENTITY>' AND document_no = '<DOC_NO>')
 ORDER BY created_at;

-- Count by state
SELECT state, count(*) FROM public.uae_einvoice_txn GROUP BY state;

-- ERP copy that gave up
SELECT legal_entity_unit_code, document_no, sync_attempts, last_sync_error
  FROM public.uae_einvoice_txn WHERE sync_state = 'FAILED';
```

## 9. Open points

- **Retention:** no purge or archive. `request_payload`, `last_response` (and audit `payload` if enabled) grow with every invoice. Decide a retention period (for example archive after N months) and add a scheduled cleanup.
- **DEAD replay** is manual SQL today; an admin API with an audit row is recommended.
- Rename `erp_*` columns to generic names when the SV callback design is known.
