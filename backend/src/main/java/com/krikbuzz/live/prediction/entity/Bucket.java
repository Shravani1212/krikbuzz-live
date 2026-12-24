package com.krikbuzz.live.prediction.entity;

import com.fasterxml.jackson.annotation.JsonValue;

public enum Bucket {
    LOW("0-5"),
    MID("6-10"),
    HIGH("11+");

    private final String label;

    Bucket(String label) {
        this.label = label;
    }

    @JsonValue
    public String getLabel() {
        return label;
    }

    public static Bucket fromLabel(String value) {
        if (value == null) {
            return null;
        }
        return switch (value) {
            case "0-5" -> LOW;
            case "6-10" -> MID;
            case "11+" -> HIGH;
            default -> null;
        };
    }

    public static Bucket fromRuns(int runs) {
        if (runs <= 5) {
            return LOW;
        }
        if (runs <= 10) {
            return MID;
        }
        return HIGH;
    }

    /**
     * Scoring: 10 for exact bucket, 3 for adjacent ("next") bucket, 0 otherwise.
     */
    public int scoreAgainst(Bucket actual) {
        int diff = Math.abs(this.ordinal() - actual.ordinal());
        if (diff == 0) {
            return 10;
        }
        if (diff == 1) {
            return 3;
        }
        return 0;
    }
}
