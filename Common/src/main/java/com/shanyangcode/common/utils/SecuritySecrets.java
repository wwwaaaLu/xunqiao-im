package com.shanyangcode.common.utils;

/** Validates explicitly provided secrets without logging their values. */
public final class SecuritySecrets {
    private SecuritySecrets() { }

    public static String requireValue(String variableName, String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Required environment variable is missing: " + variableName);
        }
        return value;
    }
}
