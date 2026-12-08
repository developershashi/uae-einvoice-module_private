# UAE e-Invoicing - add to regulatory-service

1. Copy the files from this repo into the same paths of regulatory-service (src/main/...).
   - NEW  src/main/java/com/airtel/africa/regulatory/uae/**   (33 files)
   - NEW  src/main/resources/config/application-uae-uat.properties  (all UAE settings for UAT; prod gets application-uae-prod.properties)
   - NEW  src/main/resources/uae-einvoice-schema.sql
   - CHANGE one existing file by hand: see the last section of this README
2. No new pom dependency needed (web, data-jpa, lombok, kernel, Java 21 already there).
3. Create tables: run uae-einvoice-schema.sql on the Postgres of the KE OpCo
   (or rely on spring.jpa.hibernate.ddl-auto=update in UAT only).
4. Run with: spring.profiles.active=<opco>,uae-uat   (for example ke-uat,uae-uat)
   All settings are in config/application-uae-uat.properties. Fill in the empty "FILL IN" values in the
   deployed copy (JFC x-Api-Key, Secret User, Secret Password; later the ERP DB password and key column,
   the SV URL). Do not commit real secrets.
5. Endpoints (headers X-Source-System, X-Legal-Entity-Unit-Code, optional X-Correlation-Id):
   POST /v1/jfc/ComplianceDeliveryV2
   POST /v1/jfc/ComplianceDelivery/document_submissions/event/{eventType}
   GET  /v1/jfc/ComplianceDelivery/received_documents/scope/{scope}

## The one change to an existing file (apply by hand)
File: src/main/java/com/airtel/africa/regulatory/config/PostgresDBConfig.java

1) add a field next to the other @Value fields:
    @Value("${regulatory.authority.provider:}")
    private String authorityProvider;

2) in entityManagerFactory() replace
    em.setPackagesToScan("com.airtel.africa.regulatory.entity");
   with
    if ("UAE".equals(authorityProvider)) {
        em.setPackagesToScan("com.airtel.africa.regulatory.entity",
                "com.airtel.africa.regulatory.uae.persistence");
    } else {
        em.setPackagesToScan("com.airtel.africa.regulatory.entity");
    }
