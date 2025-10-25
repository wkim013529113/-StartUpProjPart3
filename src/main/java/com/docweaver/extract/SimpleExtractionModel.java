package com.docweaver.extract;

import com.docweaver.upload.Document;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A tiny, deterministic extractor:
 * - Parses vendor/total from simple filename conventions (token-based vendor; "total" followed by amount)
 * - Normalizes amounts to two decimals using BigDecimal (removes leading zeros)
 * - Adds one synthetic line item aligned with the parsed total
 * - Uses ConfidencePolicy to decide NEEDS_REVIEW vs AUTO_APPROVED_CANDIDATE
 */
public class SimpleExtractionModel {

    private final ConfidencePolicy policy;

    // --- Vendor detection -----------------------------------------------------

    /** Known vendors we are willing to recognize from filenames. */
    private static final Set<String> KNOWN_VENDORS = Set.of("ACME");

    /** Delimiters that separate tokens in filenames. */
    private static final String DELIMS = "_\\-\\.\\s";

    /**
     * Build a regex that matches the vendor as a token delimited by our delimiters (or string edges).
     * We also require a delimiter or end-of-string on the right side, so "ACME2025" won't match "ACME".
     */
    private static String tokenRegex(String token) {
        return "(?i)(?:^|[" + DELIMS + "])(" + Pattern.quote(token) + ")(?=[" + DELIMS + "]|$)";
    }

    private static final java.util.List<Pattern> VENDOR_PATTERNS = KNOWN_VENDORS.stream()
            .map(SimpleExtractionModel::tokenRegex)
            .map(Pattern::compile)
            .toList();

    private static String extractVendorFromFilename(String filename) {
        for (Pattern p : VENDOR_PATTERNS) {
            Matcher m = p.matcher(filename);
            if (m.find()) {
                return m.group(1).toUpperCase(Locale.ROOT);
            }
        }
        return "UNKNOWN";
    }

    // --- Total detection & normalization -------------------------------------

    /** Prefer a number that appears immediately after the literal 'total' (case-insensitive). */
    private static final Pattern TOTAL_AFTER_LITERAL =
            Pattern.compile("(?i)total\\s*([0-9]+(?:[\\.,][0-9]{1,2})?)");

    private static String normalizeAmount(String raw) {
        if (raw == null || raw.isBlank()) return "0.00";
        // Convert comma to dot for decimals
        String canonical = raw.replace(',', '.');
        try {
            BigDecimal bd = new BigDecimal(canonical);
            bd = bd.setScale(2, RoundingMode.HALF_UP); // ensure two decimals, strip leading zeros
            return bd.toPlainString();
        } catch (NumberFormatException e) {
            return "0.00";
        }
    }

    private static String extractTotalFromFilename(String filename) {
        Matcher m = TOTAL_AFTER_LITERAL.matcher(filename);
        if (m.find()) {
            return normalizeAmount(m.group(1));
        }
        return "0.00";
    }

    // -------------------------------------------------------------------------

    public SimpleExtractionModel(ConfidencePolicy policy) {
        this.policy = policy;
    }

    public Record extract(Document doc) {
        // Deterministic record id & source
        Record rec = new Record("rec-" + doc.id());
        rec.setSourceDocumentId(doc.id());

        String filename = doc.filename();

        // Vendor (token-based) and total (after literal 'total')
        String vendor = extractVendorFromFilename(filename);
        String totalStr = extractTotalFromFilename(filename);

        // Confidence heuristics:
        // - recognized vendor → high confidence; unknown → lower confidence
        // - parsed non-zero total → high; zero / missing → lower
        double vendorConf = vendor.equals("UNKNOWN") ? 0.50 : 0.95;
        double totalConf  = !"0.00".equals(totalStr) ? 0.95 : 0.50;

        rec.addField(new Record.Field("vendor", vendor, vendorConf));
        rec.addField(new Record.Field("total",  totalStr, totalConf));

        // Single synthetic line item aligned with parsed total
        double amount = parseDouble(totalStr, 0.00);
        rec.addItem(new Record.LineItem("TOTAL", 1, amount));

        // Decide state: any field confidence strictly below the policy threshold → review
        boolean review = policy.requiresReview(new double[]{vendorConf, totalConf});
        rec.setState(review ? Record.State.NEEDS_REVIEW : Record.State.AUTO_APPROVED_CANDIDATE);

        return rec;
    }

    private static double parseDouble(String s, double def) {
        try {
            return s == null ? def : Double.parseDouble(s);
        } catch (Exception e) {
            return def;
        }
    }
}
