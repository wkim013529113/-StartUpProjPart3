package com.docweaver.approve;

import com.docweaver.extract.Record;

import java.util.Map;
import java.util.Objects;

public class ApproveAndExportService {

    /**
     * Approve a record:
     * - requires state = AUTO_APPROVED_CANDIDATE
     * - requires vendor & total fields to exist and be non-blank
     * - locks the record and changes state to READY_FOR_EXPORT
     */
    public void approve(Record record) {
        Objects.requireNonNull(record, "record");

        if (record.isLocked()) {
            throw new IllegalStateException("Record is already approved/locked");
        }

        if (record.state() != Record.State.AUTO_APPROVED_CANDIDATE) {
            throw new IllegalStateException("Cannot approve from state: " + record.state());
        }

        // Validate required fields
        requireFields(record, "vendor", "total");

        // Lock and transition
        record.lock();
        record.setState(Record.State.READY_FOR_EXPORT);
    }

    /**
     * Export a record:
     * - requires target and exporter non-null
     * - requires record to be locked AND in READY_FOR_EXPORT
     * - if already EXPORTED, throw
     * - on exporter failure, wrap as IllegalStateException and DO NOT advance state
     * - on success, advance state to EXPORTED and return result
     */
    public ExportResult export(Record record, ExportTarget target, Exporter exporter) {
        Objects.requireNonNull(record, "record");
        if (target == null) throw new IllegalArgumentException("Export target is required");
        if (exporter == null) throw new IllegalArgumentException("Exporter is required");

        if (record.state() == Record.State.EXPORTED) {
            throw new IllegalStateException("Record already exported");
        }
        if (!record.isLocked() || record.state() != Record.State.READY_FOR_EXPORT) {
            throw new IllegalStateException("Record must be locked and READY_FOR_EXPORT to export");
        }

        try {
            ExportResult result = exporter.export(record);
            // Only mark exported AFTER a successful exporter call
            record.setState(Record.State.EXPORTED);
            return result;
        } catch (RuntimeException ex) {
            // Do not change state; surface a stable error type
            throw new IllegalStateException("Export failed: " + ex.getMessage(), ex);
        }
    }

    /**
     * Convenience: approve then export via exporter,
     * but DO NOT advance state beyond READY_FOR_EXPORT.
     * State remains READY_FOR_EXPORT whether exporter succeeds or fails.
     */
    public ExportResult approveAndExport(Record record, ExportTarget target, Exporter exporter) {
        Objects.requireNonNull(record, "record");
        if (target == null) throw new IllegalArgumentException("Export target is required");
        if (exporter == null) throw new IllegalArgumentException("Exporter is required");

        // Approve only if not already ready+locked
        if (!record.isLocked() || record.state() != Record.State.READY_FOR_EXPORT) {
            approve(record); // locks + sets READY_FOR_EXPORT (or throws if invalid)
        }

        // Call exporter directly; keep state at READY_FOR_EXPORT regardless of success
        try {
            return exporter.export(record);
        } catch (RuntimeException ex) {
            throw new IllegalStateException("Export failed: " + ex.getMessage(), ex);
        }
    }


    // ---- helpers ----

    private static void requireFields(Record record, String... keys) {
        Map<String, Record.Field> map = record.fields();
        for (String k : keys) {
            Record.Field f = map.get(k);
            if (f == null || f.value() == null || f.value().isBlank()) {
                throw new IllegalArgumentException("Missing required field: " + k);
            }
        }
    }
}
