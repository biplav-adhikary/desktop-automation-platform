package com.desktopautomation.orchestrator.capabilities.compare;

import com.desktopautomation.orchestrator.capabilities.compare.model.ComparisonSourceMeta;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** Prompt & fallback-card helper for {@code compare-and-decide}. */
public final class ComparePromptBuilder {

    public static final String STYLE_BASIC = "BASIC";
    public static final String STYLE_CREATIVE = "CREATIVE";
    public static final String THEME_DARK = "DARK";
    public static final String THEME_LIGHT = "LIGHT";

    private static final Pattern UNTRUSTED_TAG =
            Pattern.compile("(?i)</?\\s*untrusted_source[^>]*>");

    private ComparePromptBuilder() {}

    public static String normalizeReportStyle(Object raw) {
        if (raw instanceof String s && STYLE_CREATIVE.equalsIgnoreCase(s.trim())) {
            return STYLE_CREATIVE;
        }
        return STYLE_BASIC;
    }

    public static String normalizeThemeMode(Object raw) {
        if (raw instanceof String s && THEME_LIGHT.equalsIgnoreCase(s.trim())) {
            return THEME_LIGHT;
        }
        return THEME_DARK;
    }

    public static String buildCompactThemeHint(String reportStyle, String themeMode) {
        boolean isLight = THEME_LIGHT.equals(themeMode);
        if (STYLE_CREATIVE.equals(reportStyle)) {
            return isLight
                    ? "Theme: light mode; accent hints #3730a3, #065f46; ensure high contrast."
                    : "Theme: dark mode; accent hints #6366f1, #10b981; ensure high contrast.";
        }
        return isLight
                ? "Theme: light (bg #ffffff, surface #f1f5f9, text #090d16, secondary #1e293b, muted"
                        + " #334155, accent #3730a3)"
                : "Theme: dark (bg #14161b, surface #1c1f27, text #f8fafc, secondary #c8d0df,"
                        + " muted #9aa4b8, accent #6366f1)";
    }

    public static String neutralizeUntrustedDelimiters(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        return UNTRUSTED_TAG.matcher(text).replaceAll("[TAG_REMOVED]");
    }

    public static String escapeXmlAttr(String value) {
        if (value == null) {
            return "";
        }
        return value.replace("&", "&amp;")
                .replace("\"", "'")
                .replace("<", "&lt;")
                .replace(">", "&gt;");
    }

    public static String buildFallbackHtml(
            String title,
            String verdictSummary,
            List<String> warnings,
            List<ComparisonSourceMeta> citedSources,
            String themeMode) {
        boolean isLight = THEME_LIGHT.equals(themeMode);
        String bg = isLight ? "#ffffff" : "#14161b";
        String surface = isLight ? "#f1f5f9" : "#1c1f27";
        String border = isLight ? "#cbd5e1" : "#2d3340";
        String text = isLight ? "#090d16" : "#f8fafc";
        String secondary = isLight ? "#334155" : "#c8d0df";
        String accent = isLight ? "#3730a3" : "#6366f1";

        StringBuilder sb = new StringBuilder();
        sb.append("<style>\n")
                .append(
                        "main.fallback-report { font-family: -apple-system, BlinkMacSystemFont,"
                                + " 'Segoe UI', sans-serif; background: ")
                .append(bg)
                .append("; color: ")
                .append(text)
                .append("; padding: 24px; max-width: 920px; margin: 0 auto; }\n")
                .append(".card { background: ")
                .append(surface)
                .append("; border: 1px solid ")
                .append(border)
                .append("; border-radius: 14px; padding: 18px 20px; margin-bottom: 16px; }\n")
                .append(
                        ".eyebrow { font-size: 11px; letter-spacing: 0.08em; text-transform:"
                                + " uppercase; color: ")
                .append(accent)
                .append("; font-weight: 600; margin-bottom: 6px; }\n")
                .append("h1 { font-size: 20px; margin: 0 0 10px 0; }\n")
                .append("p { font-size: 14px; line-height: 1.55; color: ")
                .append(secondary)
                .append("; margin: 0; }\n")
                .append("ul { margin: 10px 0 0 18px; padding: 0; color: ")
                .append(secondary)
                .append("; font-size: 13px; }\n")
                .append("li { margin-bottom: 6px; }\n")
                .append("</style>\n");

        sb.append("<main class=\"fallback-report\">\n");
        sb.append("<section class=\"card\">\n");
        sb.append("<div class=\"eyebrow\">Verified Summary Fallback</div>\n");
        sb.append("<h1>").append(escapeHtml(title)).append("</h1>\n");
        sb.append("<p>").append(escapeHtml(verdictSummary)).append("</p>\n");
        sb.append("</section>\n");

        if (citedSources != null && !citedSources.isEmpty()) {
            sb.append("<section class=\"card\">\n");
            sb.append("<div class=\"eyebrow\">Compared Sources</div>\n<ul>\n");
            for (ComparisonSourceMeta s : citedSources) {
                sb.append("<li><strong>")
                        .append(escapeHtml(s.sourceId()))
                        .append("</strong> — ")
                        .append(escapeHtml(s.appName()))
                        .append(": ")
                        .append(escapeHtml(s.title()))
                        .append(" (")
                        .append(s.charCount())
                        .append(" chars)</li>\n");
            }
            sb.append("</ul>\n</section>\n");
        }

        if (warnings != null && !warnings.isEmpty()) {
            sb.append("<section class=\"card\">\n");
            sb.append("<div class=\"eyebrow\">Notes & Gaps</div>\n<ul>\n");
            for (String w : warnings) {
                if (w != null && !w.isBlank()) {
                    sb.append("<li>").append(escapeHtml(w)).append("</li>\n");
                }
            }
            sb.append("</ul>\n</section>\n");
        }

        sb.append("</main>");
        return sb.toString();
    }

    public static String formatDecisionCategoryLabel(String raw) {
        if (raw == null || raw.isBlank()) {
            return "Custom Decision";
        }
        return switch (raw.trim().toUpperCase(Locale.ROOT)) {
            case "SHOPPING" -> "Shopping & Purchases";
            case "TRAVEL" -> "Travel & Stays";
            case "HOUSING" -> "Housing & Living";
            case "QUOTES_OFFERS" -> "Quotes & Offers";
            default -> "Custom Decision";
        };
    }

    private static String escapeHtml(String raw) {
        if (raw == null) {
            return "";
        }
        return raw.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;");
    }
}
