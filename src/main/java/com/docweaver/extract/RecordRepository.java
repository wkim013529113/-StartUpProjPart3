package com.docweaver.extract;

public interface RecordRepository {
    void save(Record record);

    /** A super simple in-memory implementation for tests / demo. */
    class InMemory implements RecordRepository {
        private Record lastSaved;
        @Override public void save(Record record) { this.lastSaved = record; }
        public Record lastSaved(){ return lastSaved; }
    }
}
