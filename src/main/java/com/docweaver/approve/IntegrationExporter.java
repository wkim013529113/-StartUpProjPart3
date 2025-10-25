package com.docweaver.approve;

import com.docweaver.extract.Record;

import java.util.UUID;

public class IntegrationExporter implements Exporter {

    private final String providerName; // e.g., "QuickBooks"

    public IntegrationExporter(String providerName) {
        this.providerName = providerName;
    }

    @Override
    public ExportResult export(Record record) {
        // pretend to map & post; return a stable-ish external id
        String externalId = providerName + "-" + UUID.randomUUID();
        return new ExportResult(externalId, ExportTarget.ERP);
    }
}
