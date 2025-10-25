package com.docweaver.approve;

import com.docweaver.extract.Record;

import java.io.IOException;
import java.nio.file.*;
import java.util.Map;

public class SpreadsheetExporter implements Exporter {

    private final Path rootDir;

    public SpreadsheetExporter(Path rootDir) {
        this.rootDir = rootDir;
    }

    @Override
    public ExportResult export(Record record) {
        try {
            Path out = rootDir.resolve("exports").resolve(record.id() + ".csv");
            Files.createDirectories(out.getParent());
            // very small CSV: header + vendor/total if present + items count
            String vendor = value(record, "vendor");
            String total  = value(record, "total");
            String csv = "recordId,vendor,total,items\n" +
                    record.id() + "," + vendor + "," + total + "," + record.items().size() + "\n";
            Files.writeString(out, csv, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
            return new ExportResult(out.toAbsolutePath().toString(), ExportTarget.SPREADSHEET);
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    private static String value(Record r, String key) {
        Map<String, Record.Field> f = r.fields();
        return f.containsKey(key) && f.get(key).value() != null ? f.get(key).value() : "";
    }
}
