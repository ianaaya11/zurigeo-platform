package com.zurigeo.enforcement.detection;

/** Screening verdict stored on every detection. Only FLAGGED raises (or escalates) an alert. */
public enum Outcome {
    /** Classifier confidence below the threshold: kept for the record, not acted on. */
    LOW_CONFIDENCE,
    /** MINING: inside a licence that was in force during the imagery window. */
    LICENSED,
    /** FISHING: inside our waters, nothing suspicious (e.g. AIS-visible licensed vessel). */
    NOT_FLAGGED,
    /** FISHING: outside every zone we screen against (outside the EEZ). */
    OUTSIDE_JURISDICTION,
    /** Suspected violation: an alert was raised or escalated. */
    FLAGGED
}
