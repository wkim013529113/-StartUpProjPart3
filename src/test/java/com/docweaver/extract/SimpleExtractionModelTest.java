package com.docweaver.extract;

import com.docweaver.upload.Document;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.*;

class SimpleExtractionModelTest {

    // === Your original tests (kept as-is, no duplicates) =====================

    @Test
    void extracts_fields_and_sets_state_by_confidence() {
        var policy = ConfidencePolicy.minBelow(0.90); // <0.9 requires review
        var model  = new SimpleExtractionModel(policy);

        byte[] bytes = "fake".getBytes();
        var doc = new Document("d-10", "acme_2025-10-24_total123.45.pdf", "application/pdf", bytes);

        Record rec = model.extract(doc);

        assertEquals("rec-d-10", rec.id());
        assertEquals("d-10", rec.sourceDocumentId());
        assertEquals(Record.State.AUTO_APPROVED_CANDIDATE, rec.state(), "both conf >= .90");

        assertTrue(rec.fields().containsKey("vendor"));
        assertTrue(rec.fields().containsKey("total"));

        var vendor = rec.fields().get("vendor");
        var total  = rec.fields().get("total");

        assertEquals("ACME", vendor.value());
        assertEquals("123.45", total.value());

        assertTrue(vendor.confidence() >= 0.9);
        assertTrue(total.confidence()  >= 0.9);

        assertEquals(1, rec.items().size());
        assertEquals(123.45, rec.items().get(0).amount(), 1e-6);
    }

    @Test
    void needs_review_when_confidence_below_threshold() {
        var policy = ConfidencePolicy.minBelow(0.95); // stricter policy forces review
        var model  = new SimpleExtractionModel(policy);

        var doc = new Document("d-11", "unknownfile.pdf", "application/pdf", new byte[]{1});

        Record rec = model.extract(doc);

        assertEquals(Record.State.NEEDS_REVIEW, rec.state(), "vendor/total guessed poorly -> low conf");
        assertEquals("UNKNOWN", rec.fields().get("vendor").value());
        assertEquals("0.00", rec.fields().get("total").value());
    }

    @Test
    void parses_total_before_extension_without_trailing_dot() {
        var policy = ConfidencePolicy.minBelow(0.90);
        var model  = new SimpleExtractionModel(policy);
        var doc = new Document("d-12", "acme_total123.45.pdf", "application/pdf", new byte[]{1});
        Record rec = model.extract(doc);
        assertEquals("123.45", rec.fields().get("total").value());
    }

    // === Added tests (all uniquely named) ====================================

    @Test
    void id_is_deterministic_and_tied_to_source_document_id() {
        var policy = ConfidencePolicy.minBelow(0.80);
        var model  = new SimpleExtractionModel(policy);

        var a = new Document("alpha", "acme_total10.00.pdf", "application/pdf", new byte[]{1});
        var b = new Document("beta",  "acme_total10.00.pdf", "application/pdf", new byte[]{1});

        assertEquals("rec-alpha", model.extract(a).id());
        assertEquals("rec-beta",  model.extract(b).id());
    }

    @Test
    void total_parsing_prefers_number_after_literal_total_when_multiple_numbers_exist() {
        var policy = ConfidencePolicy.minBelow(0.90);
        var model  = new SimpleExtractionModel(policy);

        var doc = new Document("d-13", "acme_2025-10-24_items3_total00123.50_ref-999.pdf",
                "application/pdf", new byte[]{1});

        var rec = model.extract(doc);
        assertEquals("123.50", rec.fields().get("total").value());
        assertEquals(123.50, rec.items().get(0).amount(), 1e-6);
    }

    @Test
    void exact_threshold_is_considered_auto_approved_candidate() {
        // If policy is "minBelow(0.90)" then exactly 0.90 is NOT below → candidate is OK
        var policy = ConfidencePolicy.minBelow(0.90);
        var model  = new SimpleExtractionModel(policy);

        var doc = new Document("d-14", "acme_total77.00.pdf", "application/pdf", new byte[]{1});
        var rec = model.extract(doc);

        assertEquals(Record.State.AUTO_APPROVED_CANDIDATE, rec.state());
        assertTrue(rec.fields().get("vendor").confidence() >= 0.90);
        assertTrue(rec.fields().get("total").confidence()  >= 0.90);
    }

    @Test
    void unknown_vendor_or_missing_total_defaults_and_triggers_review_under_strict_policy() {
        var policy = ConfidencePolicy.minBelow(0.99); // very strict
        var model  = new SimpleExtractionModel(policy);

        var doc = new Document("d-15", "some_receipt_without_total_hint.pdf", "application/pdf", new byte[]{1});

        var rec = model.extract(doc);
        assertEquals(Record.State.NEEDS_REVIEW, rec.state());
        assertEquals("UNKNOWN", rec.fields().get("vendor").value());
        assertEquals("0.00", rec.fields().get("total").value());
        assertEquals(1, rec.items().size());
        assertEquals(0.00, rec.items().get(0).amount(), 1e-9);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "AcMe_total12.34.pdf",
            "ACME-2025_total12.34.pdf",
            "acme_total12.34_v2.pdf",
            "영수증_acme_total12.34.pdf"
    })
    void vendor_detection_is_case_insensitive_and_normalized_to_upper(String filename) {
        var policy = ConfidencePolicy.minBelow(0.80);
        var model  = new SimpleExtractionModel(policy);

        var doc = new Document("d-16", filename, "application/pdf", new byte[]{1});
        var rec = model.extract(doc);

        assertEquals("ACME", rec.fields().get("vendor").value());
        assertEquals("12.34", rec.fields().get("total").value());
        assertEquals(Record.State.AUTO_APPROVED_CANDIDATE, rec.state());
    }

    @Test
    void total_is_rendered_with_two_decimal_places_even_if_leading_zeroes_present() {
        var policy = ConfidencePolicy.minBelow(0.80);
        var model  = new SimpleExtractionModel(policy);

        var doc = new Document("d-17", "acme_total0007.5.pdf", "application/pdf", new byte[]{1});
        var rec = model.extract(doc);

        assertEquals("7.50", rec.fields().get("total").value(), "should normalize to two decimals");
        assertEquals(7.50, rec.items().get(0).amount(), 1e-6);
    }

    @Test
    void total_is_zero_and_review_if_no_numeric_value_after_total() {
        var policy = ConfidencePolicy.minBelow(0.90);
        var model  = new SimpleExtractionModel(policy);

        var doc = new Document("d-18", "acme_total.pdf", "application/pdf", new byte[]{1}); // no number after 'total'
        var rec = model.extract(doc);

        assertEquals("0.00", rec.fields().get("total").value());
        assertEquals(0.00, rec.items().get(0).amount(), 1e-6);
        assertEquals(Record.State.NEEDS_REVIEW, rec.state());
    }

    @Test
    void fields_map_always_contains_vendor_and_total() {
        var policy = ConfidencePolicy.minBelow(0.50);
        var model  = new SimpleExtractionModel(policy);

        var doc = new Document("d-19", "weirdname.pdf", "application/pdf", new byte[]{1});
        var rec = model.extract(doc);

        assertTrue(rec.fields().containsKey("vendor"));
        assertTrue(rec.fields().containsKey("total"));
        assertNotNull(rec.fields().get("vendor").value());
        assertNotNull(rec.fields().get("total").value());
    }
}
