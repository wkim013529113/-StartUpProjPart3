package com.docweaver.upload;

import java.util.regex.Pattern;

final class FileNames {
    // Allow Unicode letters (L), numbers (N), combining marks (M), plus common safe punctuation.
    // Still forbid "/" "\" and ".." (checked separately).
    private static final java.util.regex.Pattern SAFE =
            java.util.regex.Pattern.compile("^[\\p{L}\\p{N}\\p{M}._ ()\\-\\[\\]]{1,255}$");

    static void validate(String filename) {
        if (filename == null || filename.isBlank()) {
            throw new IllegalArgumentException("File name is blank");
        }
        if (filename.contains("/") || filename.contains("\\") || filename.contains("..")) {
            throw new IllegalArgumentException("File name may not contain path separators or traversal");
        }
        if (!SAFE.matcher(filename).matches()) {
            throw new IllegalArgumentException("File name contains invalid characters");
        }
    }
}

