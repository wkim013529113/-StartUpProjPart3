package com.docweaver.upload;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.*;
import java.util.List;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;

class UploaderServiceIT {

    @TempDir Path tmp;

    private UploaderService newService(Path root, long maxBytes) {
        Storage storage = new FileSystemStorage(root);
        FilePolicy policy = FilePolicy.pdfOrImageUpTo(maxBytes);
        return new UploaderService(policy, storage);
    }

    @Test
    void happyPath_writesFile_andReturnsStableKey() throws Exception {
        var svc = newService(tmp, 5_000_000);
        byte[] bytes = "%PDF-1.7...".getBytes();
        var doc = new Document("doc-100", "invoice.pdf", "application/pdf", bytes);

        var out = svc.upload(doc);

        assertEquals("doc-100", out.documentId());
        assertEquals("originals/doc-100/invoice.pdf", out.storageKey());

        Path stored = tmp.resolve(out.storageKey());
        assertTrue(Files.exists(stored));
        assertArrayEquals(bytes, Files.readAllBytes(stored));
    }

    @Test
    void policyRejection_resultsInNoFileCreated() {
        var svc = newService(tmp, 10); // tiny limit
        byte[] big = new byte[1024];
        var doc = new Document("doc-101", "photo.jpg", "image/jpeg", big);

        assertThrows(IllegalArgumentException.class, () -> svc.upload(doc));
        assertFalse(Files.exists(tmp.resolve("originals/doc-101/photo.jpg")));
    }

    @Test
    void unicodeAndSpaces_filename_persistsCorrectly() throws Exception {
        var svc = newService(tmp, 5_000_000);
        String name = "영수증 2025-10-24.png";
        byte[] png = new byte[]{1,2,3,4};
        var doc = new Document("doc-102", name, "image/png", png);

        var out = svc.upload(doc);

        assertEquals("originals/doc-102/" + name, out.storageKey());
        assertArrayEquals(png, Files.readAllBytes(tmp.resolve(out.storageKey())));
    }

    @Test
    void preventsPathTraversal_keyStaysUnderRoot() throws Exception {
        var svc = newService(tmp, 5_000_000);
        var bad = new Document("doc-103", "../escape.pdf", "application/pdf", "%PDF".getBytes());

        assertThrows(IllegalArgumentException.class, () -> svc.upload(bad));

        // Assert nothing was created at the intended location
        Path originals = tmp.resolve("originals");
        if (Files.exists(originals)) {
            try (var s = Files.walk(originals)) {
                // No file named escape.pdf anywhere under originals
                assertTrue(s.noneMatch(p -> p.getFileName().toString().equals("escape.pdf")));
            }
        }
        // And absolutely nothing at the normalized path for that key
        assertFalse(Files.exists(tmp.resolve("originals/doc-103/escape.pdf")));
    }


    private long safeCount(Path root) {
        try (var s = walkIfExists(root)) {
            return s.count();
        } catch (Exception e) {
            return 0;
        }
    }
    private java.util.stream.Stream<Path> walkIfExists(Path p) throws Exception {
        return Files.exists(p) ? Files.walk(p) : java.util.stream.Stream.empty();
    }

    @Test
    void sizeAtLimit_isAcceptedAndWritten() throws Exception {
        var svc = newService(tmp, 1_024);
        byte[] atLimit = new byte[1_024];
        var doc = new Document("doc-104", "limit.jpg", "image/jpeg", atLimit);

        var out = svc.upload(doc);

        assertTrue(Files.exists(tmp.resolve(out.storageKey())));
        assertEquals(1_024, Files.size(tmp.resolve(out.storageKey())));
    }

    @Test
    void concurrentUploads_sameDocIdDifferentFiles_allPersist() throws Exception {
        var svc = newService(tmp, 5_000_000);

        var a = new Document("doc-105", "a.png", "image/png", new byte[]{1});
        var b = new Document("doc-105", "b.png", "image/png", new byte[]{2});
        var c = new Document("doc-105", "c.png", "image/png", new byte[]{3});

        ExecutorService pool = Executors.newFixedThreadPool(3);
        List<Callable<UploaderService.UploadResult>> calls = List.of(
                () -> svc.upload(a),
                () -> svc.upload(b),
                () -> svc.upload(c)
        );
        var results = pool.invokeAll(calls);
        pool.shutdown();
        pool.awaitTermination(5, TimeUnit.SECONDS);

        for (var f : List.of("a.png", "b.png", "c.png")) {
            Path p = tmp.resolve("originals/doc-105/" + f);
            assertTrue(Files.exists(p), "Missing: " + p);
        }
    }

    @Test
    void storageFailure_isWrapped_andNoPartialFileLeft() throws Exception {
        Path root = tmp.resolve("root");
        Files.createDirectories(root);

        // Decorator: tries to create parent but then fails before the final write
        Storage failing = new Storage() {
            final Storage fs = new FileSystemStorage(root);
            @Override public String put(String key, byte[] bytes) {
                try {
                    // Ensure parents exist so we only test the failure & wrapping
                    Files.createDirectories(root.resolve(key).getParent());
                } catch (Exception ignored) { }
                throw new RuntimeException("simulated fs failure");
            }
        };

        FilePolicy policy = FilePolicy.pdfOrImageUpTo(5_000_000);
        UploaderService svc = new UploaderService(policy, failing);

        var doc = new Document("doc-106", "x.pdf", "application/pdf", "%PDF".getBytes());

        IllegalStateException ex = assertThrows(IllegalStateException.class, () -> svc.upload(doc));
        assertTrue(ex.getMessage().toLowerCase().contains("storage"));

        Path target = root.resolve("originals/doc-106/x.pdf");
        assertFalse(Files.exists(target), "No final file should be left on failure");
    }

}
