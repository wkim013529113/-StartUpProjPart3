package com.docweaver.extract;

import java.util.*;

public class Record {

    public enum State { PROCESSING, NEEDS_REVIEW, AUTO_APPROVED_CANDIDATE,
        READY_FOR_EXPORT, EXPORTED             // <-- add
    }

    public static final class Field {
        private final String key;
        private String value;
        private final double confidence;
        private boolean locked = false;        // <-- add

        public Field(String key, String value, double confidence) {
            this.key = Objects.requireNonNull(key);
            this.value = value;
            this.confidence = confidence;
        }
        public String key() { return key; }
        public String value() { return value; }
        public void setValue(String v) { this.value = v; }
        public double confidence() { return confidence; }

    }

    public static final class LineItem {
        private final String description;
        private final int qty;
        private final double unitPrice;
        public LineItem(String description, int qty, double unitPrice) {
            this.description = description;
            this.qty = qty;
            this.unitPrice = unitPrice;
        }
        public String description() { return description; }
        public int qty() { return qty; }
        public double unitPrice() { return unitPrice; }
        public double amount() { return qty * unitPrice; }
    }

    private final String id;
    private final Map<String, Field> fields = new LinkedHashMap<>();
    private final List<LineItem> items = new ArrayList<>();
    private State state = State.PROCESSING;
    private String sourceDocumentId;
    private boolean locked = false;    // becomes true after approve()

    // -----------------------
    // Constructors
    // -----------------------
    public Record(String id) {
        this.id = Objects.requireNonNull(id, "id");
    }

    public String id(){ return id; }
    public State state(){ return state; }
    public void setState(State s){ this.state = s; }

    public boolean isLocked() {            // <-- add
        return locked;
    }

    public void lock() {
        this.locked = true;
    }

    public String sourceDocumentId(){ return sourceDocumentId; }
    public void setSourceDocumentId(String sourceDocumentId){ this.sourceDocumentId = sourceDocumentId; }

    public Map<String, Field> fields(){ return fields; }
    public List<LineItem> items(){ return items; }

    public void addField(Field f){ fields.put(f.key(), f); }
    public void addItem(LineItem li){ items.add(li); }

    public void approve() {                // <-- add
        if (locked) throw new IllegalStateException("Already locked");
        this.locked = true;
        this.state = State.READY_FOR_EXPORT;
    }
}
