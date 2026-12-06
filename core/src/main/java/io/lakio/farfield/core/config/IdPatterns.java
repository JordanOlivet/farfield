package io.lakio.farfield.core.config;

/**
 * Lists of id patterns as the settings files write them: patterns
 * separated by commas or spaces, {@code *} matching any run of characters
 * ({@code biomesoplenty:*}, {@code *:patch_*}, {@code *rock*}), each matched
 * against the whole id.
 */
public final class IdPatterns {

    private IdPatterns() {
    }

    /** Whether one pattern of {@code patterns} matches {@code id} whole; false for an empty list. */
    public static boolean matchesAny(String patterns, String id) {
        if (patterns.isEmpty()) {
            return false;
        }
        for (String pattern : patterns.split("[,\\s]+")) {
            if (!pattern.isEmpty() && matches(pattern, id)) {
                return true;
            }
        }
        return false;
    }

    /** A glob with {@code *} only, matched whole. */
    static boolean matches(String pattern, String text) {
        String[] parts = pattern.split("\\*", -1);
        int at = 0;
        for (int i = 0; i < parts.length; i++) {
            String part = parts[i];
            if (i == 0) {
                if (!text.startsWith(part)) {
                    return false;
                }
                at = part.length();
            } else if (i == parts.length - 1) {
                return text.length() - part.length() >= at && text.endsWith(part);
            } else {
                int found = text.indexOf(part, at);
                if (found < 0) {
                    return false;
                }
                at = found + part.length();
            }
        }
        return at == text.length();
    }
}
