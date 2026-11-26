package com.example.bulkheaddemo.core;

/** The downstream dependencies called by the checkout workflow. */
public enum Dependency {

    INVENTORY(true),
    PRICING(true),
    RECOMMENDATIONS(false);

    private final boolean critical;

    Dependency(boolean critical) {
        this.critical = critical;
    }

    /** Critical dependencies fail the checkout; non-critical ones fall back. */
    public boolean critical() {
        return critical;
    }

    public String id() {
        return name().toLowerCase();
    }
}
