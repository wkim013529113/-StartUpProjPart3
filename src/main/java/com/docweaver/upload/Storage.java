package com.docweaver.upload;

public interface Storage {
    // Store raw bytes under a key; return a URI or key string.
    String put(String key, byte[] bytes);
}
