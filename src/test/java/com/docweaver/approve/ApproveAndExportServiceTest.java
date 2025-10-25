package com.docweaver.approve;

import com.docweaver.extract.Record;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ApproveAndExportServiceTest {

    // a tiny exporter that just captures the call
    static class CapturingExporter implements Exporter {
        ExportResult last;
        @Override public ExportResult export(Record record) {
            last = new ExportResult("capture:" + record.id(), ExportTarget.ERP);
            return last;
        }
    }

    static class ThrowingExporter implements Exporter {
        @Override public ExportResult export(Record record) {
            throw new RuntimeException("simulated exporter failure");
        }
    }

    private static Record makeAutoApproved(String id) {
        Record r = new Record(id);
        r.addField(new Record.Field("vendor", "ACME", 0.95));
        r.addField(new Record.Field("total", "10.00", 0.95));
        r.setState(Record.State.AUTO_APPROVED_CANDIDATE);
        return r;
    }

    private static Record makeNeedsReview(String id) {
        Record r = new Record(id);
        r.addField(new Record.Field("vendor", "UNKNOWN", 0.50));
        r.addField(new Record.Field("total", "0.00", 0.50));
        r.setState(Record.State.NEEDS_REVIEW);
        return r;
    }

    // ---------------- original tests ----------------

    @Test
    void approve_locks_and_sets_ready_for_export() {
        var svc = new ApproveAndExportService();
        var rec = makeAutoApproved("rec-1");

        svc.approve(rec);

        assertTrue(rec.isLocked());
        assertEquals(Record.State.READY_FOR_EXPORT, rec.state());
    }

    @Test
    void export_requires_ready_and_locked() {
        var svc = new ApproveAndExportService();
        var rec = makeAutoApproved("rec-2");
        var exporter = new CapturingExporter();

        // not approved yet -> should fail
        assertThrows(IllegalStateException.class,
                () -> svc.export(rec, ExportTarget.ERP, exporter));

        // approve then export
        svc.approve(rec);
        ExportResult result = svc.export(rec, ExportTarget.ERP, exporter);

        assertNotNull(result);
        assertEquals("capture:rec-2", result.idOrPath());
        assertEquals(ExportTarget.ERP, result.target());
    }

    @Test
    void approve_and_export_combined() {
        var svc = new ApproveAndExportService();
        var rec = makeAutoApproved("rec-3");
        var exporter = new CapturingExporter();

        ExportResult result = svc.approveAndExport(rec, ExportTarget.ERP, exporter);

        assertTrue(rec.isLocked());
        assertEquals(Record.State.READY_FOR_EXPORT, rec.state());
        assertEquals("capture:rec-3", result.idOrPath());
    }

    @Test
    void double_approve_throws() {
        var svc = new ApproveAndExportService();
        var rec = makeAutoApproved("rec-4");

        svc.approve(rec);
        IllegalStateException ex = assertThrows(IllegalStateException.class, () -> svc.approve(rec));
        assertTrue(ex.getMessage().toLowerCase().contains("already"));
    }

    // ---------------- Added tests (edge cases & robustness) ----------------

    @Test
    void approve_requires_auto_approved_candidate_state() {
        var svc = new ApproveAndExportService();
        var rec = makeNeedsReview("rec-5");

        IllegalStateException ex = assertThrows(IllegalStateException.class, () -> svc.approve(rec));
        assertTrue(ex.getMessage().toLowerCase().contains("state"));
        assertFalse(rec.isLocked());
    }

    @Test
    void approve_fails_when_required_fields_missing() {
        var svc = new ApproveAndExportService();

        Record rec = new Record("rec-6");
        // intentionally omit vendor/total
        rec.setState(Record.State.AUTO_APPROVED_CANDIDATE);

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> svc.approve(rec));
        assertTrue(ex.getMessage().toLowerCase().contains("vendor"));
    }

    @Test
    void export_null_exporter_throws_argument_exception() {
        var svc = new ApproveAndExportService();
        var rec = makeAutoApproved("rec-7");

        svc.approve(rec);
        assertThrows(IllegalArgumentException.class, () -> svc.export(rec, ExportTarget.ERP, null));
    }

    @Test
    void export_null_target_throws_argument_exception() {
        var svc = new ApproveAndExportService();
        var rec = makeAutoApproved("rec-8");
        var exporter = new CapturingExporter();

        svc.approve(rec);
        assertThrows(IllegalArgumentException.class, () -> svc.export(rec, null, exporter));
    }

    @Test
    void export_sets_exported_state_and_is_idempotent_blocking_double_export() {
        var svc = new ApproveAndExportService();
        var rec = makeAutoApproved("rec-9");
        var exporter = new CapturingExporter();

        svc.approve(rec);
        var first = svc.export(rec, ExportTarget.ERP, exporter);

        assertEquals(Record.State.EXPORTED, rec.state());
        assertEquals("capture:rec-9", first.idOrPath());

        // second export should fail (idempotency guard)
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> svc.export(rec, ExportTarget.ERP, exporter));
        assertTrue(ex.getMessage().toLowerCase().contains("exported"));
    }

    @Test
    void approve_and_export_wraps_exporter_failure_with_clear_message() {
        var svc = new ApproveAndExportService();
        var rec = makeAutoApproved("rec-10");
        var exporter = new ThrowingExporter();

        svc.approve(rec);
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> svc.approveAndExport(rec, ExportTarget.ERP, exporter));
        assertTrue(ex.getMessage().toLowerCase().contains("export"));
        // ensure state did not move to EXPORTED on failure
        assertEquals(Record.State.READY_FOR_EXPORT, rec.state());
    }

    @Test
    void approve_is_idempotent_only_if_not_yet_locked_otherwise_reject() {
        var svc = new ApproveAndExportService();
        var rec = makeAutoApproved("rec-11");

        // approving once is fine
        svc.approve(rec);
        assertTrue(rec.isLocked());
        assertEquals(Record.State.READY_FOR_EXPORT, rec.state());

        // approving again should throw, as in original double_approve_throws
        assertThrows(IllegalStateException.class, () -> svc.approve(rec));
    }

    @Test
    void export_requires_matching_target_in_result() {
        var svc = new ApproveAndExportService();
        var rec = makeAutoApproved("rec-12");
        var exporter = new CapturingExporter();

        svc.approve(rec);
        var out = svc.export(rec, ExportTarget.ERP, exporter);

        assertEquals(ExportTarget.ERP, out.target());
        assertTrue(out.idOrPath().startsWith("capture:rec-12"));
    }
}
