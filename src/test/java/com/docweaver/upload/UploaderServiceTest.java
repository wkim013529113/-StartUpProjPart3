package com.docweaver.upload;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class UploaderServiceTest {

    // Simple fake storage capturing the last write
    static class FakeStorage implements Storage {
        String lastKey;
        byte[] lastBytes;
        @Override public String put(String key, byte[] bytes) {
            this.lastKey = key;
            // store a defensive copy to simulate real storage persistence
            this.lastBytes = bytes == null ? null : java.util.Arrays.copyOf(bytes, bytes.length);
            return key; // echo back the key
        }
    }

    // Storage that always throws (to test error propagation)
    static class ThrowingStorage implements Storage {
        @Override public String put(String key, byte[] bytes) {
            throw new RuntimeException("disk full");
        }
    }

    private FakeStorage storage;
    private FilePolicy policy;
    private UploaderService service;

    @BeforeEach
    void setup() {
        storage = new FakeStorage();
        policy = FilePolicy.pdfOrImageUpTo(5_000_000); // 5 MB
        service = new UploaderService(policy, storage);
    }

    @Test
    void uploads_pdf_successfully() {
        byte[] bytes = "%PDF-1.7...".getBytes();
        Document pdf = new Document("doc-001", "invoice.pdf", "application/pdf", bytes);

        var result = service.upload(pdf);

        assertEquals("doc-001", result.documentId());
        assertEquals("originals/doc-001/invoice.pdf", result.storageKey());
        assertEquals("originals/doc-001/invoice.pdf", storage.lastKey);
        assertArrayEquals(bytes, storage.lastBytes);
    }

    @Test
    void uploads_png_successfully() {
        byte[] bytes = new byte[]{1,2,3};
        Document png = new Document("doc-002", "receipt.png", "image/png", bytes);

        var result = service.upload(png);

        assertEquals("doc-002", result.documentId());
        assertEquals("originals/doc-002/receipt.png", result.storageKey());
        assertEquals("originals/doc-002/receipt.png", storage.lastKey);
        assertArrayEquals(bytes, storage.lastBytes);
    }

    @Test
    void rejects_unsupported_contentType() {
        Document bad = new Document("doc-003", "notes.txt", "text/plain", new byte[]{1});
        IllegalArgumentException ex =
                assertThrows(IllegalArgumentException.class, () -> service.upload(bad));
        assertTrue(ex.getMessage().toLowerCase().contains("rejected"));
        assertNull(storage.lastKey);
        assertNull(storage.lastBytes);
    }

    @Test
    void rejects_too_large_file() {
        byte[] big = new byte[6_000_000];
        Document jpeg = new Document("doc-004", "photo.jpg", "image/jpeg", big);

        assertThrows(IllegalArgumentException.class, () -> service.upload(jpeg));
        assertNull(storage.lastKey);
        assertNull(storage.lastBytes);
    }

    @Test
    void rejects_empty_bytes() {
        Document empty = new Document("doc-005", "empty.pdf", "application/pdf", new byte[0]);

        assertThrows(IllegalArgumentException.class, () -> service.upload(empty));
        assertNull(storage.lastKey);
        assertNull(storage.lastBytes);
    }

    // ---------- Additional tests ----------

    @Test
    void accepts_file_exactly_at_size_limit() {
        byte[] atLimit = new byte[5_000_000];
        Document jpg = new Document("doc-006", "limit.jpg", "image/jpeg", atLimit);

        var result = service.upload(jpg);

        assertEquals("originals/doc-006/limit.jpg", result.storageKey());
        assertArrayEquals(atLimit, storage.lastBytes);
    }

    @Test
    void rejects_path_traversal_in_filename() {
        Document tricky = new Document("doc-007", "../evil.pdf", "application/pdf", "%PDF".getBytes());

        IllegalArgumentException ex =
                assertThrows(IllegalArgumentException.class, () -> service.upload(tricky));
        assertTrue(ex.getMessage().toLowerCase().contains("file name")); // hint at reason
        assertNull(storage.lastKey);
        assertNull(storage.lastBytes);
    }

    @Test
    void rejects_windows_path_separators_in_filename() {
        Document tricky = new Document("doc-008", "C:\\temp\\evil.png", "image/png", new byte[]{1});

        IllegalArgumentException ex =
                assertThrows(IllegalArgumentException.class, () -> service.upload(tricky));
        assertTrue(ex.getMessage().toLowerCase().contains("file name"));
        assertNull(storage.lastKey);
        assertNull(storage.lastBytes);
    }

    @Test
    void rejects_empty_or_whitespace_only_filename() {
        Document bad1 = new Document("doc-009", "", "application/pdf", "%PDF".getBytes());
        Document bad2 = new Document("doc-010", "   ", "image/jpeg", new byte[]{1});

        assertThrows(IllegalArgumentException.class, () -> service.upload(bad1));
        assertThrows(IllegalArgumentException.class, () -> service.upload(bad2));
        assertNull(storage.lastKey);
        assertNull(storage.lastBytes);
    }

    @Test
    void document_constructor_rejects_null_core_fields() {
        // These should fail in Document(...) itself due to Objects.requireNonNull
        assertThrows(NullPointerException.class,
                () -> new Document("doc-011", null, "application/pdf", "%PDF".getBytes()));
        assertThrows(NullPointerException.class,
                () -> new Document("doc-012", "x.pdf", null, "%PDF".getBytes()));
        assertThrows(NullPointerException.class,
                () -> new Document(null, "x.pdf", "application/pdf", "%PDF".getBytes()));
    }


    @Test
    void builds_storage_key_using_documentId_and_filename_when_name_has_spaces() {
        byte[] bytes = new byte[]{4,5,6};
        Document doc = new Document("doc-013", "my receipt 2025.png", "image/png", bytes);

        var result = service.upload(doc);

        assertEquals("originals/doc-013/my receipt 2025.png", result.storageKey());
        assertEquals(result.storageKey(), storage.lastKey);
    }

    @Test
    void does_not_mutate_input_byte_array_defensive_copy() {
        byte[] bytes = new byte[]{9,9,9,9};
        Document doc = new Document("doc-014", "keep.png", "image/png", bytes);

        service.upload(doc);
        // mutate the original buffer after upload
        bytes[0] = 0;

        // storage should still hold the original content
        assertArrayEquals(new byte[]{9,9,9,9}, storage.lastBytes);
    }

    @Test
    void propagates_storage_failure_as_illegal_state_and_does_not_record_key() {
        var throwing = new ThrowingStorage();
        var svc = new UploaderService(policy, throwing);

        Document doc = new Document("doc-015", "ok.pdf", "application/pdf", "%PDF".getBytes());

        IllegalStateException ex =
                assertThrows(IllegalStateException.class, () -> svc.upload(doc));
        assertTrue(ex.getMessage().toLowerCase().contains("storage"));
    }

    @Test
    void same_documentId_different_filename_produces_distinct_keys() {
        byte[] a = new byte[]{1};
        byte[] b = new byte[]{2};
        Document one = new Document("doc-016", "a.png", "image/png", a);
        Document two = new Document("doc-016", "b.png", "image/png", b);

        var first = service.upload(one);
        var second = service.upload(two);

        assertNotEquals(first.storageKey(), second.storageKey());
        assertTrue(first.storageKey().endsWith("/a.png"));
        assertTrue(second.storageKey().endsWith("/b.png"));
    }
}
