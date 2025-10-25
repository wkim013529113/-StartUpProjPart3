package com.docweaver.upload;

public interface FilePolicy {
    boolean accepts(Document doc);

    static FilePolicy pdfOrImageUpTo(long maxBytes) {
        return doc -> {
            if (doc.bytes() == null || doc.bytes().length == 0) return false;
            if (doc.bytes().length > maxBytes) return false;

            String ct = doc.contentType().toLowerCase();
            boolean pdf = ct.equals("application/pdf");
            boolean img = ct.equals("image/png") || ct.equals("image/jpeg");
            return pdf || img;
        };
    }
}
