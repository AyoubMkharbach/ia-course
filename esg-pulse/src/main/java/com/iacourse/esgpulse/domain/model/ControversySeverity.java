package com.iacourse.esgpulse.domain.model;

public enum ControversySeverity {
    LOW(1),
    MEDIUM(2),
    HIGH(3),
    CRITICAL(4);

    private final int rank;

    ControversySeverity(int rank) {
        this.rank = rank;
    }

    public int rank() {
        return rank;
    }
}
