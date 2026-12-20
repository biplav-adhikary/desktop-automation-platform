package com.desktopautomation.orchestrator.capabilities.organizer;

import com.desktopautomation.orchestrator.capabilities.organizer.model.ConfidenceLevel;
import com.desktopautomation.orchestrator.capabilities.organizer.model.FileTag;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Deterministic multi-signal classifier extracting scored {@link FileTag}s from filename pattern
 * packs, macOS provenance ({@code kMDItemWhereFroms} hostnames, screenshot flags, Finder tags),
 * magic-byte sniffing, and bounded local text headers.
 */
@Component
public class DeterministicFileTagger {

    private static final Pattern NON_ALNUM = Pattern.compile("[^a-z0-9]+");

    private static final List<String> GOVT_KEYWORDS =
            List.of(
                    "passport",
                    "visa",
                    "aadhaar",
                    "pan card",
                    "tax",
                    "irs",
                    "w2",
                    "w-2",
                    "1099",
                    "form16",
                    "form 16",
                    "ssn",
                    "driver license",
                    "drivers license",
                    "birth cert",
                    "government",
                    "govt",
                    "citizenship",
                    "voter",
                    "national id");

    private static final List<String> FINANCE_KEYWORDS =
            List.of(
                    "invoice",
                    "receipt",
                    "statement",
                    "payslip",
                    "salary",
                    "bank",
                    "gst",
                    "billing",
                    "reimbursement",
                    "expense",
                    "ledger",
                    "remittance");

    private static final List<String> WORK_KEYWORDS =
            List.of(
                    "resume",
                    "cv",
                    "offer letter",
                    "nda",
                    "non disclosure",
                    "contract",
                    "prd",
                    "spec",
                    "roadmap",
                    "architecture",
                    "sprint",
                    "slides",
                    "deck",
                    "proposal",
                    "meeting notes",
                    "quarterly",
                    "onboarding",
                    "okrs");

    private static final List<String> PERSONAL_KEYWORDS =
            List.of(
                    "boarding pass",
                    "ticket",
                    "itinerary",
                    "vacation",
                    "trip",
                    "family",
                    "birthday",
                    "wedding",
                    "whatsapp",
                    "personal");

    private static final Set<String> FINANCE_DOMAINS =
            Set.of(
                    "stripe.com",
                    "paypal.com",
                    "chase.com",
                    "wise.com",
                    "hdfcbank.com",
                    "intuit.com");

    private static final Set<String> WORK_DOMAINS =
            Set.of(
                    "github.com",
                    "gitlab.com",
                    "figma.com",
                    "linear.app",
                    "atlassian.net",
                    "notion.so",
                    "slack.com",
                    "docs.google.com");

    private static final Set<String> GENERIC_AMBIGUOUS_PREFIXES =
            Set.of(
                    "scan",
                    "doc",
                    "document",
                    "file",
                    "download",
                    "untitled",
                    "export",
                    "unknown",
                    "img");

    public List<FileTag> extractTags(
            String fileName,
            String extension,
            Map<String, Object> inspectItem,
            List<String> customPrivateKeywords) {
        List<FileTag> tags = new ArrayList<>();
        String normalizedName = normalizeForMatch(fileName);
        String snippet =
                inspectItem != null && inspectItem.get("textSnippet") instanceof String s
                        ? normalizeForMatch(s)
                        : "";

        // 1. Optional user-configured private keywords
        if (customPrivateKeywords != null) {
            for (String kw : customPrivateKeywords) {
                String cleanKw = normalizeForMatch(kw);
                if (!cleanKw.isBlank()
                        && (containsTokenOrPhrase(normalizedName, cleanKw)
                                || containsTokenOrPhrase(snippet, cleanKw))) {
                    tags.add(
                            new FileTag(
                                    "flag:private",
                                    "FILENAME",
                                    0.95,
                                    "Matched user private keyword '" + kw.trim() + "'."));
                    break;
                }
            }
        }

        // 2. Finder tags (macOS user intent)
        if (inspectItem != null && inspectItem.get("finderTags") instanceof List<?> finderTags) {
            for (Object rawTag : finderTags) {
                if (rawTag instanceof String ft && !ft.isBlank()) {
                    String lower = ft.trim().toLowerCase(Locale.ROOT);
                    String mapped = mapFinderTag(lower);
                    tags.add(
                            new FileTag(
                                    mapped,
                                    "FINDER_TAG",
                                    0.95,
                                    "macOS Finder tag '" + ft.trim() + "'."));
                }
            }
        }

        // 3. Screenshot detection (macOS metadata or filename convention)
        boolean isScreenshot =
                (inspectItem != null && Boolean.TRUE.equals(inspectItem.get("isScreenshot")))
                        || normalizedName.startsWith("screenshot")
                        || normalizedName.startsWith("screen shot");
        if (isScreenshot) {
            tags.add(
                    new FileTag(
                            "kind:screenshot",
                            inspectItem != null
                                            && Boolean.TRUE.equals(inspectItem.get("isScreenshot"))
                                    ? "PROVENANCE"
                                    : "FILENAME",
                            0.94,
                            "Detected desktop screenshot."));
        }

        // 4. macOS Download Provenance hostname (privacy-safe domain only)
        if (inspectItem != null && inspectItem.get("sourceDomain") instanceof String domain) {
            String d = domain.toLowerCase(Locale.ROOT);
            if (d.endsWith(".gov") || d.contains(".gov.") || d.endsWith(".nic.in")) {
                tags.add(
                        new FileTag(
                                "context:govt",
                                "PROVENANCE",
                                0.92,
                                "Downloaded from government domain '" + d + "'."));
            } else if (matchesDomainSet(d, FINANCE_DOMAINS)) {
                tags.add(
                        new FileTag(
                                "context:finance",
                                "PROVENANCE",
                                0.90,
                                "Downloaded from finance domain '" + d + "'."));
            } else if (matchesDomainSet(d, WORK_DOMAINS)) {
                tags.add(
                        new FileTag(
                                "context:work",
                                "PROVENANCE",
                                0.88,
                                "Downloaded from work domain '" + d + "'."));
            }
        }

        // 5. Filename + local text-header keyword pattern packs
        matchKeywordPack(tags, "context:govt", GOVT_KEYWORDS, normalizedName, snippet);
        matchKeywordPack(tags, "context:finance", FINANCE_KEYWORDS, normalizedName, snippet);
        matchKeywordPack(tags, "context:work", WORK_KEYWORDS, normalizedName, snippet);
        matchKeywordPack(tags, "context:personal", PERSONAL_KEYWORDS, normalizedName, snippet);

        // 6. Installers (macOS + Windows)
        String detectedCategory =
                inspectItem != null && inspectItem.get("detectedCategory") instanceof String c
                        ? c
                        : null;
        boolean isWindowsExeInstaller =
                "exe".equals(extension)
                        && (containsTokenOrPhrase(normalizedName, "setup")
                                || containsTokenOrPhrase(normalizedName, "installer")
                                || containsTokenOrPhrase(normalizedName, "install")
                                || containsTokenOrPhrase(normalizedName, "update")
                                || containsTokenOrPhrase(normalizedName, "win64")
                                || containsTokenOrPhrase(normalizedName, "win32")
                                || containsTokenOrPhrase(normalizedName, "x64")
                                || containsTokenOrPhrase(normalizedName, "arm64"));
        if ("dmg".equals(extension)
                || "pkg".equals(extension)
                || "msi".equals(extension)
                || "msix".equals(extension)
                || "appx".equals(extension)
                || isWindowsExeInstaller
                || "INSTALLER".equals(detectedCategory)) {
            tags.add(
                    new FileTag(
                            "kind:installer", "EXTENSION", 0.92, "Application installer package."));
        }

        // 7. Magic-byte / extension mismatch warning & content type tag
        boolean mismatch =
                inspectItem != null && Boolean.TRUE.equals(inspectItem.get("extensionMismatch"));
        if (mismatch) {
            tags.add(
                    new FileTag(
                            "warn:extension_mismatch",
                            "MAGIC_BYTES",
                            0.90,
                            "File content signature contradicts filename extension."));
        }

        String typeTag = resolveTypeTag(detectedCategory, extension);
        if (typeTag != null) {
            tags.add(
                    new FileTag(
                            "type:" + typeTag.toLowerCase(Locale.ROOT),
                            detectedCategory != null ? "MAGIC_BYTES" : "EXTENSION",
                            detectedCategory != null ? 0.72 : 0.62,
                            "Resolved file format category: " + typeTag + "."));
        }

        return deduplicateTags(tags);
    }

    public String resolveCategory(List<FileTag> tags, boolean isDuplicate) {
        if (isDuplicate) {
            return "_Duplicates";
        }
        Set<String> tagNames = new LinkedHashSet<>();
        for (FileTag tag : tags) {
            tagNames.add(tag.tag());
        }
        if (tagNames.contains("flag:private")) {
            return "Private";
        }
        if (tagNames.contains("context:govt")) {
            return "Govt & Official";
        }
        if (tagNames.contains("context:finance")) {
            return "Finance";
        }
        if (tagNames.contains("context:work")) {
            return "Work";
        }
        if (tagNames.contains("context:personal")) {
            return "Personal";
        }
        if (tagNames.contains("kind:screenshot")) {
            return "Screenshots";
        }
        if (tagNames.contains("kind:installer")) {
            return "Installers";
        }
        for (String t : tagNames) {
            if (t.startsWith("type:")) {
                return capitalize(t.substring("type:".length()));
            }
        }
        return "Other";
    }

    public ConfidenceLevel assessConfidence(
            String fileName, List<FileTag> tags, boolean isDuplicate) {
        if (isDuplicate) {
            return ConfidenceLevel.HIGH;
        }
        boolean hasMismatch =
                tags.stream().anyMatch(t -> t.tag().equals("warn:extension_mismatch"));
        boolean hasWork = tags.stream().anyMatch(t -> t.tag().equals("context:work"));
        boolean hasPersonal = tags.stream().anyMatch(t -> t.tag().equals("context:personal"));
        if (hasMismatch || (hasWork && hasPersonal)) {
            return ConfidenceLevel.LOW;
        }

        double maxSignal =
                tags.stream()
                        .filter(t -> !t.tag().startsWith("type:") && !t.tag().startsWith("warn:"))
                        .mapToDouble(FileTag::confidence)
                        .max()
                        .orElse(0.0);
        if (maxSignal >= 0.80) {
            return ConfidenceLevel.HIGH;
        }

        String stem = stripExtension(fileName);
        String normStem = normalizeForMatch(stem);
        boolean looksGeneric =
                GENERIC_AMBIGUOUS_PREFIXES.stream()
                        .anyMatch(prefix ->
                                normStem.equals(prefix) || normStem.startsWith(prefix + " "));
        if (looksGeneric || !hasKnownTypeTag(tags)) {
            return ConfidenceLevel.LOW;
        }
        return ConfidenceLevel.MEDIUM;
    }

    private static void matchKeywordPack(
            List<FileTag> tags,
            String tagName,
            List<String> keywords,
            String normalizedName,
            String snippet) {
        for (String kw : keywords) {
            if (containsTokenOrPhrase(normalizedName, kw)) {
                tags.add(
                        new FileTag(
                                tagName, "FILENAME", 0.88, "Filename matched '" + kw + "' rule."));
                return;
            }
        }
        if (!snippet.isBlank()) {
            for (String kw : keywords) {
                if (containsTokenOrPhrase(snippet, kw)) {
                    tags.add(
                            new FileTag(
                                    tagName,
                                    "CONTENT_SNIPPET",
                                    0.83,
                                    "Document header snippet matched '" + kw + "'."));
                    return;
                }
            }
        }
    }

    private static boolean containsTokenOrPhrase(String haystack, String keyword) {
        if (haystack.isBlank() || keyword.isBlank()) {
            return false;
        }
        String paddedHaystack = " " + haystack + " ";
        String normKw = normalizeForMatch(keyword);
        return paddedHaystack.contains(" " + normKw + " ");
    }

    private static String normalizeForMatch(String input) {
        if (input == null) {
            return "";
        }
        return NON_ALNUM.matcher(input.toLowerCase(Locale.ROOT)).replaceAll(" ").trim();
    }

    private static String mapFinderTag(String tagLower) {
        if (tagLower.contains("private") || tagLower.contains("sensitive")) {
            return "flag:private";
        }
        if (tagLower.contains("govt")
                || tagLower.contains("tax")
                || tagLower.contains("official")) {
            return "context:govt";
        }
        if (tagLower.contains("finance") || tagLower.contains("receipt")) {
            return "context:finance";
        }
        if (tagLower.contains("work") || tagLower.contains("project")) {
            return "context:work";
        }
        if (tagLower.contains("personal")) {
            return "context:personal";
        }
        return "finder:" + tagLower.replaceAll("[^a-z0-9_-]", "_");
    }

    private static boolean matchesDomainSet(String domain, Set<String> set) {
        return set.stream().anyMatch(known -> domain.equals(known) || domain.endsWith("." + known));
    }

    private static String resolveTypeTag(String detectedCategory, String extension) {
        if (detectedCategory != null) {
            return switch (detectedCategory) {
                case "DOCUMENT" -> "Documents";
                case "IMAGE" -> "Images";
                case "SPREADSHEET" -> "Spreadsheets";
                case "ARCHIVE" -> "Archives";
                case "MEDIA" -> "Media";
                case "CODE" -> "Code";
                case "INSTALLER" -> "Installers";
                default -> null;
            };
        }
        if (extension == null || extension.isBlank()) {
            return null;
        }
        return switch (extension.toLowerCase(Locale.ROOT)) {
            case "pdf", "doc", "docx", "txt", "md", "rtf", "pages" -> "Documents";
            case "jpg", "jpeg", "png", "gif", "webp", "heic", "svg" -> "Images";
            case "csv", "xlsx", "xls", "numbers" -> "Spreadsheets";
            case "zip", "tar", "gz", "7z", "rar" -> "Archives";
            case "mp4", "mov", "mkv", "mp3", "wav", "m4a" -> "Media";
            case "json", "yaml", "yml", "xml", "sql", "py", "java", "ts", "rs" -> "Code";
            default -> null;
        };
    }

    private static boolean hasKnownTypeTag(List<FileTag> tags) {
        return tags.stream().anyMatch(t -> t.tag().startsWith("type:"));
    }

    private static List<FileTag> deduplicateTags(List<FileTag> tags) {
        Map<String, FileTag> bestByTag = new java.util.LinkedHashMap<>();
        for (FileTag tag : tags) {
            FileTag existing = bestByTag.get(tag.tag());
            if (existing == null || tag.confidence() > existing.confidence()) {
                bestByTag.put(tag.tag(), tag);
            }
        }
        return List.copyOf(bestByTag.values());
    }

    private static String stripExtension(String name) {
        int idx = name.lastIndexOf('.');
        return idx > 0 ? name.substring(0, idx) : name;
    }

    private static String capitalize(String s) {
        if (s.isEmpty()) {
            return s;
        }
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }
}
