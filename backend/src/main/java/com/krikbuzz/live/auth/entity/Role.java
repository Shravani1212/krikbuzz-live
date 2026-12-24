package com.krikbuzz.live.auth.entity;

import com.fasterxml.jackson.annotation.JsonValue;

public enum Role {
    FAN("fan"),
    ADMIN("admin");

    private final String value;

    Role(String value) {
        this.value = value;
    }

    @JsonValue
    public String getValue() {
        return value;
    }

    public String authority() {
        return "ROLE_" + name();
    }

    public static Role fromValue(String value) {
        if (value == null) {
            throw new IllegalArgumentException("Role value cannot be null");
        }
        return switch (value.trim().toLowerCase()) {
            case "fan" -> FAN;
            case "admin" -> ADMIN;
            default -> throw new IllegalArgumentException("Unknown role: " + value);
        };
    }
}
