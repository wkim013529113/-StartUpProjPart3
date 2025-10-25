package com.docweaver.approve;

import com.docweaver.extract.Record;

public interface Exporter {
    ExportResult export(Record record);
}
