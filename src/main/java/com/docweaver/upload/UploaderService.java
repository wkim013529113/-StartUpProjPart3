package com.docweaver.upload;

import java.util.Arrays;
import java.util.Objects;

public class UploaderService {

    public record UploadResult(String documentId, String storageKey) {}

    private final FilePolicy policy;
    private final Storage storage;

    public UploaderService(FilePolicy policy, Storage storage) {
        this.policy = Objects.requireNonNull(policy, "policy");
        this.storage = Objects.requireNonNull(storage, "storage");
    }

    public UploadResult upload(Document doc) {
        // ---------- Defensive validation ----------
        if (doc == null)
            throw new IllegalArgumentException("Document is null");
        if (doc.id() == null || doc.id().isBlank())
            throw new IllegalArgumentException("Document ID is blank");
        if (doc.filename() == null || doc.filename().isBlank())
            throw new IllegalArgumentException("File name is blank");
        if (doc.contentType() == null || doc.contentType().isBlank())
            throw new IllegalArgumentException("Content type is blank");
        if (doc.bytes() == null || doc.bytes().length == 0)
            throw new IllegalArgumentException("File has no content");

        // ---------- Filename safety ----------
        FileNames.validate(doc.filename());

        // ---------- Policy check ----------
        if (!policy.accepts(doc)) {
            throw new IllegalArgumentException("Document rejected by policy (type/size).");
        }

        // ---------- Build deterministic key ----------
        String key = "originals/" + doc.id() + "/" + doc.filename();

        // ---------- Write to storage with wrapping ----------
        try {
            // defensive copy to protect against later mutation
            byte[] copy = Arrays.copyOf(doc.bytes(), doc.bytes().length);
            String storedKey = storage.put(key, copy);
            return new UploadResult(doc.id(), storedKey);
        } catch (RuntimeException ex) {
            // Convert any unchecked exception into a stable domain exception
            throw new IllegalStateException("Storage failure: " + ex.getMessage(), ex);
        }
    }
}
