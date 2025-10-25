package com.docweaver.upload;

import java.io.IOException;
import java.nio.file.*;
import java.util.Objects;

public final class FileSystemStorage implements Storage {
    private final Path root;

    public FileSystemStorage(Path root) {
        this.root = Objects.requireNonNull(root, "root");
    }

    @Override
    public String put(String key, byte[] bytes) {
        try {
            // Normalize and ensure it's inside root
            Path target = root.resolve(key).normalize();
            if (!target.startsWith(root)) {
                throw new SecurityException("Storage key outside of root");
            }
            Files.createDirectories(target.getParent());
            // Atomic-ish: write to tmp then move
            Path tmp = Files.createTempFile(target.getParent(), ".upload-", ".tmp");
            Files.write(tmp, bytes, StandardOpenOption.TRUNCATE_EXISTING);
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            return key;
        } catch (IOException e) {
            throw new RuntimeException("FS write failed: " + e.getMessage(), e);
        }
    }
}
