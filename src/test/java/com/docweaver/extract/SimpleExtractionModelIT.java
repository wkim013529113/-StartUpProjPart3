package com.docweaver.extract;

import com.docweaver.upload.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Integration test:
 * Exercises SimpleExtractionModel + ConfidencePolicy + RecordRepository.InMemory
 * End-to-end with no mocks.
 */
class SimpleExtractionModelIT {

    private RecordRepository.InMemory repo;

    @BeforeEach
    void setup() {
        repo = new RecordRepository.InMemory();
    }

    @Test
    void extract_and_persist_record_happy_path() {
        // Given
        var policy = ConfidencePolicy.minBelow(0.90);
        var model  = new SimpleExtractionModel(policy);

        var doc = new Document("d-200", "acme_2025-10-24_total88.00.pdf",
                "application/pdf", new byte[]{1});

        // When
        Record rec = model.extract(doc);
        repo.save(rec);

        // Then
        var saved = repo.lastSaved();
        assertNotNull(saved, "record must be stored");
        assertEquals("rec-d-200", saved.id());
        assertEquals(Record.State.AUTO_APPROVED_CANDIDATE, saved.state());

        var vendor = saved.fields().get("vendor");
        var total  = saved.fields().get("total");

        assertEquals("ACME", vendor.value());
        assertEquals("88.00", total.value());
        assertTrue(vendor.confidence() >= 0.9);
        assertTrue(total.confidence() >= 0.9);

        assertEquals(1, saved.items().size());
        assertEquals(88.00, saved.items().get(0).amount(), 1e-6);
    }

    @Test
    void extract_persists_needs_review_when_policy_strict() {
        var policy = ConfidencePolicy.minBelow(0.99); // stricter
        var model  = new SimpleExtractionModel(policy);

        var doc = new Document("d-201", "badname.pdf", "application/pdf", new byte[]{1});

        Record rec = model.extract(doc);
        repo.save(rec);

        var saved = repo.lastSaved();
        assertEquals(Record.State.NEEDS_REVIEW, saved.state());
        assertEquals("UNKNOWN", saved.fields().get("vendor").value());
        assertEquals("0.00", saved.fields().get("total").value());
    }

    @Test
    void numeric_normalization_and_vendor_detection_cooperate() {
        var policy = ConfidencePolicy.minBelow(0.80);
        var model  = new SimpleExtractionModel(policy);

        // Leading zeros, comma decimal, mixed delimiters
        var doc = new Document("d-202", "AcMe-Store_total00123,50_v1.pdf",
                "application/pdf", new byte[]{1});

        Record rec = model.extract(doc);
        repo.save(rec);

        var saved = repo.lastSaved();
        assertEquals("ACME", saved.fields().get("vendor").value());
        assertEquals("123.50", saved.fields().get("total").value());
        assertEquals(123.50, saved.items().get(0).amount(), 1e-6);
        assertEquals(Record.State.AUTO_APPROVED_CANDIDATE, saved.state());
    }

    @Test
    void unknown_vendor_and_missing_total_are_stored_with_defaults() {
        var policy = ConfidencePolicy.minBelow(0.90);
        var model  = new SimpleExtractionModel(policy);

        var doc = new Document("d-203", "receipt_no_vendor_hint.pdf",
                "application/pdf", new byte[]{1});

        Record rec = model.extract(doc);
        repo.save(rec);

        var saved = repo.lastSaved();
        assertEquals("UNKNOWN", saved.fields().get("vendor").value());
        assertEquals("0.00", saved.fields().get("total").value());
        assertEquals(Record.State.NEEDS_REVIEW, saved.state());
    }

    @Test
    void saving_same_record_id_overwrites_previous_entry() {
        var policy = ConfidencePolicy.minBelow(0.80);
        var model  = new SimpleExtractionModel(policy);

        var doc1 = new Document("d-204", "acme_total10.00.pdf", "application/pdf", new byte[]{1});
        var doc2 = new Document("d-204", "acme_total20.00.pdf", "application/pdf", new byte[]{1});

        repo.save(model.extract(doc1));
        repo.save(model.extract(doc2));

        var saved = repo.lastSaved();
        assertEquals("rec-d-204", saved.id());
        assertEquals("20.00", saved.fields().get("total").value(), "newer total should overwrite old");
        assertEquals("rec-d-204", repo.lastSaved().id());
    }
}
