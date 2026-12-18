package com.desktopautomation.orchestrator.platform.security;

/**
 * Dependency-inversion port for local inline scrubbing of sensitive credentials, card numbers,
 * SSNs, emails, and phone numbers prior to LLM prompting or in-memory storage.
 */
public interface InlineTextScrubber {

    String scrubInlineText(String raw);

    default ScrubResult scrubWithCount(String raw) {
        if (raw == null || raw.isBlank()) {
            return new ScrubResult("", 0);
        }
        String scrubbed = scrubInlineText(raw);
        int count = countRedactions(scrubbed);
        return new ScrubResult(scrubbed, count);
    }

    private static int countRedactions(String scrubbed) {
        if (scrubbed == null || scrubbed.isEmpty()) {
            return 0;
        }
        int count = 0;
        int idx = 0;
        while ((idx = scrubbed.indexOf("_REDACTED]", idx)) != -1) {
            count++;
            idx += 10;
        }
        return count;
    }

    record ScrubResult(String scrubbedText, int redactionCount) {}
}
