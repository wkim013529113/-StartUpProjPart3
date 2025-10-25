package com.docweaver.approve;

import com.docweaver.extract.Record;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Integration tests:
 * - Exercise ApproveAndExportService with real exporters (SpreadsheetExporter, IntegrationExporter)
 * - Verify state transitions, output artifacts, idempotency, and failure handling
 */
class ApproveAndExportServiceIT {

    private static Record sampleRecord(String id) {
        Record r = new Record(id);
        r.addField(new Record.Field("vendor", "ACME", 0.96));
        r.addField(new Record.Field("total", "88.00", 0.94));
        r.addItem(new Record.LineItem("Widget", 2, 44.00));
        r.setState(Record.State.AUTO_APPROVED_CANDIDATE);
        return r;
    }

    @TempDir Path tmp;

    @Test
    void approve_then_export_to_spreadsheet_creates_csv_and_marks_exported() throws Exception {
        var svc = new ApproveAndExportService();
        var exporter = new SpreadsheetExporter(tmp);
        var rec = sampleRecord("rec-777");

        // approve → locked + READY_FOR_EXPORT
        svc.approve(rec);
        assertTrue(rec.isLocked());
        assertEquals(Record.State.READY_FOR_EXPORT, rec.state());

        // export → CSV created + state becomes EXPORTED
        ExportResult result = svc.export(rec, ExportTarget.SPREADSHEET, exporter);

        assertEquals(ExportTarget.SPREADSHEET, result.target());
        assertNotNull(result.idOrPath());
        assertEquals(Record.State.EXPORTED, rec.state(), "export(...) must advance to EXPORTED");

        // verify file exists and contains expected header/row
        Path csv = Path.of(result.idOrPath());
        assertTrue(Files.exists(csv), "CSV file should exist");
        String content = Files.readString(csv);
        assertTrue(content.startsWith("recordId,vendor,total,items"), "CSV header present");
        // items count should reflect number of line items in the record (1)
        assertTrue(content.contains("rec-777,ACME,88.00,1"), "CSV row present");
    }

    @Test
    void approve_and_export_to_erp_returns_external_id_but_keeps_ready_state() {
        var svc = new ApproveAndExportService();
        var exporter = new IntegrationExporter("QuickBooks"); // returns QuickBooks-<id> style id
        var rec = sampleRecord("rec-888");

        ExportResult res = svc.approveAndExport(rec, ExportTarget.ERP, exporter);

        assertTrue(rec.isLocked());
        // approveAndExport(...) deliberately does not flip to EXPORTED
        assertEquals(Record.State.READY_FOR_EXPORT, rec.state());
        assertEquals(ExportTarget.ERP, res.target());
        assertTrue(res.idOrPath().startsWith("QuickBooks-"));
    }

    @Test
    void export_without_approval_is_rejected() {
        var svc = new ApproveAndExportService();
        var exporter = new SpreadsheetExporter(tmp);
        var rec = sampleRecord("rec-900");

        // Skip approve → must fail
        assertThrows(IllegalStateException.class,
                () -> svc.export(rec, ExportTarget.SPREADSHEET, exporter));
        // state unchanged
        assertEquals(Record.State.AUTO_APPROVED_CANDIDATE, rec.state());
        assertFalse(rec.isLocked());
    }

    @Test
    void double_export_is_blocked_idempotency_guard() {
        var svc = new ApproveAndExportService();
        var exporter = new SpreadsheetExporter(tmp);
        var rec = sampleRecord("rec-901");

        svc.approve(rec);
        var first = svc.export(rec, ExportTarget.SPREADSHEET, exporter);
        assertEquals(Record.State.EXPORTED, rec.state());
        assertNotNull(first.idOrPath());

        // second export should fail
        assertThrows(IllegalStateException.class,
                () -> svc.export(rec, ExportTarget.SPREADSHEET, exporter));
        assertEquals(Record.State.EXPORTED, rec.state());
    }

    @Test
    void approve_and_export_failure_wraps_message_and_keeps_ready_state() {
        var svc = new ApproveAndExportService();
        var rec = sampleRecord("rec-902");

        // Exporter that always throws
        Exporter failing = r -> { throw new RuntimeException("simulated downstream outage"); };

        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> svc.approveAndExport(rec, ExportTarget.ERP, failing));
        assertTrue(ex.getMessage().toLowerCase().contains("export"), "should mention export in message");
        // Important: stays READY_FOR_EXPORT (so user can retry)
        assertTrue(rec.isLocked());
        assertEquals(Record.State.READY_FOR_EXPORT, rec.state());
    }

    @Test
    void null_exporter_or_target_are_rejected() {
        var svc = new ApproveAndExportService();
        var rec = sampleRecord("rec-903");

        // approve so we can test export preconditions fast
        svc.approve(rec);
        assertThrows(IllegalArgumentException.class, () -> svc.export(rec, ExportTarget.ERP, null));
        assertThrows(IllegalArgumentException.class, () -> svc.export(rec, null, new IntegrationExporter("QB")));
    }
}
