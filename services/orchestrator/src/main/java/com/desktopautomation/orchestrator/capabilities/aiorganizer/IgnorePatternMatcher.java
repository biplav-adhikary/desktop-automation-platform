package com.desktopautomation.orchestrator.capabilities.aiorganizer;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Deterministic user ignore-pattern matcher supporting glob wildcards ({@code *}, {@code ?}) and
 * plain keyword substrings against filenames and relative paths.
 */
public final class IgnorePatternMatcher {

    private final List<CompiledPattern> patterns;

    private IgnorePatternMatcher(List<CompiledPattern> patterns) {
        this.patterns = List.copyOf(patterns);
    }

    public static IgnorePatternMatcher parse(String rawPatterns) {
        if (rawPatterns == null || rawPatterns.isBlank()) {
            return new IgnorePatternMatcher(List.of());
        }
        List<CompiledPattern> list = new ArrayList<>();
        for (String token : rawPatterns.split("[,\\r\\n]+")) {
            String trimmed = token.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            boolean hasGlob = trimmed.contains("*") || trimmed.contains("?");
            String lower = trimmed.toLowerCase(Locale.ROOT);
            Pattern regex = hasGlob ? globToRegex(lower) : null;
            list.add(new CompiledPattern(trimmed, lower, regex));
        }
        return new IgnorePatternMatcher(list);
    }

    public boolean isEmpty() {
        return patterns.isEmpty();
    }

    /**
     * Returns the first user ignore pattern matching {@code fileName} or {@code relativePath}, if
     * any.
     */
    public Optional<String> match(String fileName, String relativePath) {
        if (patterns.isEmpty()) {
            return Optional.empty();
        }
        String nameLower = fileName == null ? "" : fileName.toLowerCase(Locale.ROOT);
        String relLower =
                relativePath == null
                        ? nameLower
                        : relativePath.replace('\\', '/').toLowerCase(Locale.ROOT);
        String[] segments = relLower.split("/");

        for (CompiledPattern cp : patterns) {
            if (cp.regex() != null) {
                if (cp.regex().matcher(nameLower).matches()
                        || cp.regex().matcher(relLower).matches()) {
                    return Optional.of(cp.raw());
                }
                for (String seg : segments) {
                    if (cp.regex().matcher(seg).matches()) {
                        return Optional.of(cp.raw());
                    }
                }
            } else {
                if (nameLower.contains(cp.lower()) || relLower.contains(cp.lower())) {
                    return Optional.of(cp.raw());
                }
            }
        }
        return Optional.empty();
    }

    private static Pattern globToRegex(String glob) {
        StringBuilder sb = new StringBuilder("^");
        for (int i = 0; i < glob.length(); i++) {
            char c = glob.charAt(i);
            switch (c) {
                case '*' -> sb.append(".*");
                case '?' -> sb.append('.');
                case '.', '\\', '+', '(', ')', '[', ']', '{', '}', '^', '$', '|' ->
                        sb.append('\\').append(c);
                default -> sb.append(c);
            }
        }
        sb.append('$');
        return Pattern.compile(sb.toString());
    }

    private record CompiledPattern(String raw, String lower, Pattern regex) {}
}
