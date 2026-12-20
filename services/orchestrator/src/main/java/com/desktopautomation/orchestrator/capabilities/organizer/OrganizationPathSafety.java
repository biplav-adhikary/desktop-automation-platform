package com.desktopautomation.orchestrator.capabilities.organizer;

import com.desktopautomation.orchestrator.engine.domain.CapabilityPolicyValidator;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Shared path sanitization, extension-preserving rename validation, top-down nested directory
 * expansion, and case-insensitive {@code " {number}"} collision resolution for deterministic and
 * hybrid AI organization flows.
 */
public final class OrganizationPathSafety {

    public static final int MAX_FOLDER_DEPTH = 4;
    private static final int MAX_FILENAME_LENGTH = 120;
    private static final Pattern SAFE_FOLDER_SEGMENT =
            Pattern.compile("^[A-Za-z0-9 _&.,()-]{1,64}$");
    private static final Pattern ILLEGAL_FILENAME_CHARS =
            Pattern.compile("[/\\\\:*?\"<>|\\p{Cntrl}]");
    private static final Set<String> WINDOWS_RESERVED_DEVICE_NAMES =
            Set.of(
                    "CON", "PRN", "AUX", "NUL", "COM1", "COM2", "COM3", "COM4", "COM5", "COM6",
                    "COM7", "COM8", "COM9", "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7",
                    "LPT8", "LPT9");

    private OrganizationPathSafety() {}

    /**
     * Sanitizes a relative folder path (1 to {@code maxDepth} segments separated by {@code /}),
     * forbidding traversal, backslashes, hidden dot-segments, and unsafe characters.
     */
    public static String sanitizeRelativeFolderPath(String rawPath, int maxDepth) {
        if (rawPath == null || rawPath.isBlank()) {
            throw new CapabilityPolicyValidator.PolicyViolationException(
                    "Folder path cannot be blank.");
        }
        String normalized = rawPath.trim().replace('\\', '/');
        if (rawPath.contains("\\") || normalized.contains("..")) {
            throw new CapabilityPolicyValidator.PolicyViolationException(
                    "Invalid folder path '" + rawPath + "'.");
        }
        while (normalized.startsWith("/")) {
            normalized = normalized.substring(1);
        }
        while (normalized.endsWith("/")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        if (normalized.isEmpty()) {
            throw new CapabilityPolicyValidator.PolicyViolationException(
                    "Invalid folder path '" + rawPath + "'.");
        }

        int effectiveMax = Math.max(1, Math.min(maxDepth, MAX_FOLDER_DEPTH));
        String[] rawSegments = normalized.split("/");
        List<String> cleanSegments = new ArrayList<>();
        for (String seg : rawSegments) {
            String trimmed = seg.trim().replaceAll("[.\\s]+$", "");
            if (trimmed.isEmpty()) {
                continue;
            }
            if (trimmed.equals(".")
                    || trimmed.equals("..")
                    || trimmed.startsWith(".")
                    || isWindowsReservedName(trimmed)
                    || !SAFE_FOLDER_SEGMENT.matcher(trimmed).matches()) {
                throw new CapabilityPolicyValidator.PolicyViolationException(
                        "Invalid folder segment '" + trimmed + "' in path '" + rawPath + "'.");
            }
            cleanSegments.add(trimmed);
            if (cleanSegments.size() >= effectiveMax) {
                break;
            }
        }
        if (cleanSegments.isEmpty()) {
            throw new CapabilityPolicyValidator.PolicyViolationException(
                    "Invalid folder path '" + rawPath + "'.");
        }
        return String.join("/", cleanSegments);
    }

    /** Resolves a validated relative folder path strictly inside {@code rootDirectory}. */
    public static Path resolveFolderInsideRoot(Path rootDirectory, String relativeFolderPath) {
        Path normalizedRoot = rootDirectory.toAbsolutePath().normalize();
        Path resolved = normalizedRoot.resolve(relativeFolderPath).normalize();
        if (!resolved.startsWith(normalizedRoot) || resolved.equals(normalizedRoot)) {
            throw new CapabilityPolicyValidator.PolicyViolationException(
                    "Folder path escapes approved root directory: '" + relativeFolderPath + "'.");
        }
        return resolved;
    }

    /**
     * Returns every nested directory level inside {@code rootDirectory} in top-down order (shallow
     * parent before deep child) so each newly created level is individually journaled for clean
     * reverse-order rollback.
     */
    public static List<String> collectNestedDirsTopDown(Path rootDirectory, Path targetDir) {
        Path normalizedRoot = rootDirectory.toAbsolutePath().normalize();
        Path normalizedTarget = targetDir.toAbsolutePath().normalize();
        if (!normalizedTarget.startsWith(normalizedRoot)
                || normalizedTarget.equals(normalizedRoot)) {
            return List.of();
        }
        Path relative = normalizedRoot.relativize(normalizedTarget);
        List<String> levels = new ArrayList<>();
        Path cursor = normalizedRoot;
        for (Path part : relative) {
            cursor = cursor.resolve(part);
            levels.add(cursor.toString());
        }
        return levels;
    }

    /**
     * Sanitizes an AI- or user-suggested filename while strictly preserving the original file's
     * extension (preventing renaming a document/image into an executable extension).
     */
    public static String sanitizeTargetFileName(String rawSuggested, String originalFileName) {
        if (rawSuggested == null || rawSuggested.isBlank()) {
            return originalFileName;
        }
        String originalExt = extractExtension(originalFileName);
        String cleaned = ILLEGAL_FILENAME_CHARS.matcher(rawSuggested.trim()).replaceAll(" ");
        cleaned = cleaned.replace("..", " ").replaceAll("\\s+", " ").trim();
        while (cleaned.startsWith(".")) {
            cleaned = cleaned.substring(1).trim();
        }
        if (cleaned.isEmpty()) {
            return originalFileName;
        }

        // Strip any extension supplied by the LLM/user and re-apply the exact original extension.
        String stem = stripExtensionIfPresent(cleaned, originalExt).replaceAll("[.\\s]+$", "");
        if (stem.isBlank()) {
            return originalFileName;
        }
        if (isWindowsReservedName(stem)) {
            stem = stem + "_file";
        }
        int maxStemLen = Math.max(8, MAX_FILENAME_LENGTH - originalExt.length());
        if (stem.length() > maxStemLen) {
            stem = stem.substring(0, maxStemLen).replaceAll("[.\\s]+$", "");
        }
        if (stem.isBlank()) {
            return originalFileName;
        }
        return stem + originalExt;
    }

    /**
     * Returns {@code true} when a file or folder segment matches a Windows NTFS reserved device
     * name ({@code CON}, {@code PRN}, {@code AUX}, {@code NUL}, {@code COM1-9}, {@code LPT1-9}),
     * including forms with an extension such as {@code CON.txt}.
     */
    public static boolean isWindowsReservedName(String segment) {
        if (segment == null || segment.isBlank()) {
            return false;
        }
        String trimmed = segment.trim();
        int dot = trimmed.indexOf('.');
        String base = (dot >= 0 ? trimmed.substring(0, dot) : trimmed).trim();
        return WINDOWS_RESERVED_DEVICE_NAMES.contains(base.toUpperCase(Locale.ROOT));
    }

    /**
     * Resolves duplicate destination filenames using a clean {@code " {number}"} postfix before the
     * extension (e.g., {@code Invoice 2.pdf}, {@code Invoice 3.pdf}) with case-insensitive tracking
     * for macOS APFS / Windows filesystems.
     */
    public static String resolveSpaceNumberedDestination(
            Path candidate, Set<String> occupiedLowercase) {
        String candidateStr = candidate.toString();
        if (!occupiedLowercase.contains(candidateStr.toLowerCase(Locale.ROOT))) {
            return candidateStr;
        }
        Path parent = candidate.getParent();
        String fileName = candidate.getFileName().toString();
        String ext = extractExtension(fileName);
        String stem =
                ext.isEmpty() ? fileName : fileName.substring(0, fileName.length() - ext.length());

        for (int n = 2; n < 10_000; n++) {
            Path alt = parent.resolve(stem + " " + n + ext);
            if (!occupiedLowercase.contains(alt.toString().toLowerCase(Locale.ROOT))) {
                return alt.toString();
            }
        }
        return parent.resolve(stem + " " + UUID.randomUUID().toString().substring(0, 8) + ext)
                .toString();
    }

    public static String extractExtension(String fileName) {
        if (fileName == null) {
            return "";
        }
        int dot = fileName.lastIndexOf('.');
        if (dot <= 0 || dot >= fileName.length() - 1) {
            return "";
        }
        return fileName.substring(dot);
    }

    private static String stripExtensionIfPresent(String cleaned, String originalExt) {
        if (!originalExt.isEmpty()
                && cleaned.toLowerCase(Locale.ROOT)
                        .endsWith(originalExt.toLowerCase(Locale.ROOT))) {
            return cleaned.substring(0, cleaned.length() - originalExt.length()).trim();
        }
        int dot = cleaned.lastIndexOf('.');
        if (dot > 0 && cleaned.length() - dot <= 8) {
            // Strip any mismatched extension suggested by AI so we never create double extensions
            // like "report.sh.pdf" or swap extensions.
            String suffix = cleaned.substring(dot + 1);
            if (suffix.matches("[A-Za-z0-9]{1,7}")) {
                return cleaned.substring(0, dot).trim();
            }
        }
        return cleaned;
    }
}
