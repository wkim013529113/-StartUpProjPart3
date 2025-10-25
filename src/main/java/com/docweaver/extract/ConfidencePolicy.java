package com.docweaver.extract;

/** Defines how we decide if a record needs review or is auto-approvable. */
public interface ConfidencePolicy {
    boolean requiresReview(double[] confidences);

    static ConfidencePolicy minBelow(double threshold) {
        return confs -> {
            if (confs == null || confs.length == 0) return true;
            for (double c : confs) if (c < threshold) return true;
            return false;
        };
    }
}
