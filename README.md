# UAE e-Invoicing - add to regulatory-service

1. Copy the files from this repo into the same paths of regulatory-service (src/main/...).
   - NEW  src/main/java/com/airtel/africa/regulatory/uae/**   (33 files)
   - NEW  src/main/resources/config/application-uae.properties
   - NEW  src/main/resources/uae-einvoice-schema.sql
   - CHANGE one existing file by hand: see the last section of this README
2. No new pom dependency needed (web, data-jpa, lombok, kernel, Java 21 already there).
3. Create tables: run uae-einvoice-schema.sql on the Postgres of the KE OpCo
   (or rely on spring.jpa.hibernate.ddl-auto=update in UAT only).
4. Run with: spring.profiles.active=<opco>,uae
   Env vars (no defaults): UAE_JFC_BASE_URL, UAE_JFC_API_KEY, UAE_JFC_SECRET_USER,
   UAE_JFC_SECRET_PASSWORD, UAE_ERP_LEGAL_ENTITIES, UAE_SV_LEGAL_ENTITIES
5. Endpoints (headers X-Source-System, X-Legal-Entity-Unit-Code, optional X-Correlation-Id):
   POST /v1/esb/ComplianceDeliveryV2
   POST /v1/esb/ComplianceDelivery/document_submissions/event/{eventType}
   GET  /v1/esb/ComplianceDelivery/received_documents/scope/{scope}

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
