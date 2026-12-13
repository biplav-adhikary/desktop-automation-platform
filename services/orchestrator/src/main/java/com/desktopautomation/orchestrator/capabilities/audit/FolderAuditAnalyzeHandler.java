package com.desktopautomation.orchestrator.capabilities.audit;

import com.desktopautomation.orchestrator.capabilities.aiorganizer.SensitiveContentRedactor;
import com.desktopautomation.orchestrator.capabilities.aiorganizer.model.RedactionResult;
import com.desktopautomation.orchestrator.capabilities.audit.model.FolderAuditReport;
import com.desktopautomation.orchestrator.capabilities.audit.model.FolderAuditReport.AgeBucketItem;
import com.desktopautomation.orchestrator.capabilities.audit.model.FolderAuditReport.AuditFinding;
import com.desktopautomation.orchestrator.capabilities.audit.model.FolderAuditReport.AuditHealth;
import com.desktopautomation.orchestrator.capabilities.audit.model.FolderAuditReport.AuditRecommendation;
import com.desktopautomation.orchestrator.capabilities.audit.model.FolderAuditReport.AuditSummary;
import com.desktopautomation.orchestrator.capabilities.audit.model.FolderAuditReport.AuditedFileItem;
import com.desktopautomation.orchestrator.capabilities.audit.model.FolderAuditReport.CategoryBreakdownItem;
import com.desktopautomation.orchestrator.capabilities.audit.model.FolderAuditReport.DuplicateClusterItem;
import com.desktopautomation.orchestrator.capabilities.audit.model.FolderAuditReport.HealthDeduction;
import com.desktopautomation.orchestrator.capabilities.audit.model.FolderAuditReport.LargestFileItem;
import com.desktopautomation.orchestrator.capabilities.audit.model.FolderAuditReport.SubfolderRollupItem;
import com.desktopautomation.orchestrator.capabilities.audit.model.FolderAuditReport.VersionSprawlFile;
import com.desktopautomation.orchestrator.capabilities.audit.model.FolderAuditReport.VersionSprawlGroup;
import com.desktopautomation.orchestrator.capabilities.organizer.DeterministicFileTagger;
import com.desktopautomation.orchestrator.capabilities.organizer.model.FileTag;
import com.desktopautomation.orchestrator.execution.domain.LocalCapabilityContext;
import com.desktopautomation.orchestrator.execution.domain.LocalCapabilityHandler;
import com.desktopautomation.orchestrator.platform.nativeclient.CapabilityDescriptor;
import com.desktopautomation.orchestrator.platform.nativeclient.EffectClass;
import com.desktopautomation.orchestrator.platform.nativeclient.ExecutionStrategy;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * Pure deterministic Folder &amp; Workspace Audit analyzer (Spec 0006).
 *
 * <p>Consumes scoped read-only Rust filesystem outputs ({@code native.fs.scan@1}, {@code
 * native.fs.inspect@1}, {@code native.fs.hash@1}) and produces a rich {@link FolderAuditReport}
 * containing workspace health scoring, reclaimable space, exact duplicate clusters, storage
 * hotspots, subfolder rollups, age buckets, hygiene &amp; privacy findings, version-sprawl groups,
 * and workflow handoff recommendations — with zero direct OS/filesystem calls and zero LLM
 * requirement.
 */
@Component
public class FolderAuditAnalyzeHandler implements LocalCapabilityHandler {

    public static final String CAPABILITY_ID = "compute.folder_audit.analyze@1";

    private static final int MAX_RETURNED_FILES = 500;
    private static final int MAX_LARGEST_FILES = 10;
    private static final int MAX_SUBFOLDER_ROLLUPS = 20;
    private static final int MAX_VERSION_SPRAWL_GROUPS = 12;
    private static final long MS_PER_DAY = 86_400_000L;

    private static final Set<String> INSTALLER_EXTENSIONS =
            Set.of("dmg", "pkg", "exe", "msi", "iso", "deb", "rpm", "appimage");
    private static final Set<String> OS_METADATA_NAMES =
            Set.of(".ds_store", "thumbs.db", "desktop.ini");

    private static final Pattern DUPLICATE_NAME_HINT =
            Pattern.compile(".*(\\s\\(\\d+\\)|[-_ ]copy(\\s*\\d*)?)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern VERSION_COPY_SUFFIX =
            Pattern.compile(
                    "(?:\\s*\\(\\d+\\)|[\\s._-]+(?:v\\d+(?:\\.\\d+)*|ver\\d+|rev\\d+|"
                            + "final(?:\\s*\\d+)?|draft(?:\\s*\\d+)?|signed|edited|updated|"
                            + "latest|old|backup|bak|copy(?:\\s*\\d+)?))$",
                    Pattern.CASE_INSENSITIVE);
    private static final Pattern NON_ALNUM = Pattern.compile("[^a-z0-9]+");

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {};

    private static final CapabilityDescriptor DESCRIPTOR =
            new CapabilityDescriptor(
                    CAPABILITY_ID,
                    ExecutionStrategy.HEADLESS,
                    false,
                    EffectClass.READ,
                    "Compute deterministic workspace health score, reclaimable space, duplicates,"
                            + " storage hotspots, hygiene/privacy alerts, and cleanup actions.");

    private final DeterministicFileTagger tagger;
    private final SensitiveContentRedactor redactor;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    @Autowired
    public FolderAuditAnalyzeHandler(
            DeterministicFileTagger tagger,
            SensitiveContentRedactor redactor,
            ObjectMapper objectMapper) {
        this(tagger, redactor, objectMapper, Clock.systemUTC());
    }

    FolderAuditAnalyzeHandler(
            DeterministicFileTagger tagger,
            SensitiveContentRedactor redactor,
            ObjectMapper objectMapper,
            Clock clock) {
        this.tagger = tagger;
        this.redactor = redactor;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    @Override
    public CapabilityDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    public Map<String, Object> execute(
            LocalCapabilityContext context, Map<String, Object> arguments) {
        String rootDir = stringVal(arguments.get("rootDirectory"), "");
        if (rootDir.isBlank()) {
            throw new IllegalArgumentException(
                    "rootDirectory is required to run folder audit analysis.");
        }

        int staleThresholdDays = parseStaleThreshold(arguments.get("staleThresholdDays"));
        boolean includeSubfolders = !Boolean.FALSE.equals(arguments.get("includeSubfolders"));
        boolean scanTruncated = Boolean.TRUE.equals(arguments.get("scanTruncated"));
        List<String> privateKeywords = parsePrivateKeywords(arguments.get("privateKeywords"));

        List<Map<String, Object>> entries = asMapList(arguments.get("entries"));
        Map<String, Map<String, Object>> inspectByPath =
                indexByPath(asMapList(arguments.get("inspectItems")));
        Map<String, String> shaByPath = indexHashes(asMapList(arguments.get("hashes")));

        Instant now = clock.instant();
        long nowMs = now.toEpochMilli();

        List<ScannedFile> regularFiles = new ArrayList<>();
        List<Map<String, Object>> directories = new ArrayList<>();
        List<ScannedFile> partialDownloads = new ArrayList<>();
        Set<String> nonEmptyDirectoryRelPaths = new HashSet<>();

        for (Map<String, Object> entry : entries) {
            String path = stringVal(entry.get("path"), "");
            String name = stringVal(entry.get("name"), "");
            if (path.isBlank() || name.isBlank()) {
                continue;
            }
            if (OS_METADATA_NAMES.contains(name.toLowerCase(Locale.ROOT))) {
                continue;
            }
            String relativePath = normalizeRelativePath(stringVal(entry.get("relativePath"), name));

            if (Boolean.TRUE.equals(entry.get("isDir"))) {
                directories.add(entry);
                markAncestorDirsNonEmpty(relativePath, nonEmptyDirectoryRelPaths);
                continue;
            }

            markAncestorDirsNonEmpty(relativePath, nonEmptyDirectoryRelPaths);

            String ext = extractExtension(entry.get("extension"), name);
            long sizeBytes = Math.max(0L, asLong(entry.get("sizeBytes")));
            Long modifiedEpochMs = asNullableLong(entry.get("modifiedEpochMs"));
            long ageDays = computeAgeDays(nowMs, modifiedEpochMs);
            boolean isPartial = Boolean.TRUE.equals(entry.get("isPartialDownload"));

            ScannedFile scanned =
                    new ScannedFile(
                            path,
                            relativePath,
                            name,
                            ext,
                            sizeBytes,
                            modifiedEpochMs,
                            ageDays,
                            isPartial);

            if (isPartial) {
                partialDownloads.add(scanned);
            }
            regularFiles.add(scanned);
        }

        // Empty directories (scanned dirs with zero non-metadata descendants).
        List<String> emptyDirPaths = new ArrayList<>();
        for (Map<String, Object> dir : directories) {
            String path = stringVal(dir.get("path"), "");
            String rel = normalizeRelativePath(stringVal(dir.get("relativePath"), ""));
            if (!rel.isBlank() && !nonEmptyDirectoryRelPaths.contains(rel)) {
                emptyDirPaths.add(path);
            }
        }

        // 1. Exact SHA-256 Duplicate Clusters
        List<DuplicateClusterItem> duplicateClusters =
                buildDuplicateClusters(regularFiles, shaByPath);
        Set<String> duplicatePathSet = new HashSet<>();
        long duplicateWastedBytes = 0L;
        for (DuplicateClusterItem cluster : duplicateClusters) {
            duplicatePathSet.addAll(cluster.duplicatePaths());
            duplicateWastedBytes += cluster.wastedBytes();
        }

        // 2. Per-file deterministic tagging, category/subfolder/age rollups, and hygiene checks
        long totalBytes = 0L;
        int staleFilesCount = 0;
        long staleBytes = 0L;
        long legacyInstallerBytes = 0L;
        long partialDownloadBytes = 0L;

        Map<String, CategoryAccumulator> categoryMap = new LinkedHashMap<>();
        Map<String, SubfolderAccumulator> subfolderMap = new LinkedHashMap<>();
        AgeAccumulator recent30 = new AgeAccumulator("RECENT_30D", "Last 30 days");
        AgeAccumulator aging30to90 = new AgeAccumulator("AGING_30_90D", "30–90 days");
        AgeAccumulator stale90to365 = new AgeAccumulator("STALE_90_365D", "90–365 days");
        AgeAccumulator dormantOver1y = new AgeAccumulator("DORMANT_OVER_1Y", "Over 1 year");

        List<String> extensionMismatchPaths = new ArrayList<>();
        List<String> extensionMismatchDetails = new ArrayList<>();
        List<String> exposedCredentialPaths = new ArrayList<>();
        List<String> exposedSensitivePaths = new ArrayList<>();
        List<String> legacyInstallerPaths = new ArrayList<>();
        List<String> zeroBytePaths = new ArrayList<>();
        List<String> abandonedDownloadPaths = new ArrayList<>();
        Set<String> alertedPaths = new HashSet<>();

        List<AnalyzedFile> analyzedFiles = new ArrayList<>(regularFiles.size());

        for (int i = 0; i < regularFiles.size(); i++) {
            ScannedFile file = regularFiles.get(i);
            totalBytes += file.sizeBytes();

            Map<String, Object> inspect = inspectByPath.get(file.path());
            List<FileTag> tags =
                    tagger.extractTags(file.name(), file.extension(), inspect, privateKeywords);
            boolean isDuplicate = duplicatePathSet.contains(file.path());
            String category = resolveAuditCategory(tags, file.extension());

            // Category rollup
            categoryMap
                    .computeIfAbsent(category, ignored -> new CategoryAccumulator())
                    .add(file.sizeBytes());

            // Subfolder rollup (by top-level child directory under root)
            int slashIdx = file.relativePath().indexOf('/');
            if (slashIdx > 0) {
                String topSubfolder = file.relativePath().substring(0, slashIdx);
                subfolderMap
                        .computeIfAbsent(topSubfolder, ignored -> new SubfolderAccumulator())
                        .add(file.sizeBytes());
            }

            // Age bucket rollup
            if (file.ageDays() < 30) {
                recent30.add(file.sizeBytes());
            } else if (file.ageDays() < 90) {
                aging30to90.add(file.sizeBytes());
            } else if (file.ageDays() <= 365) {
                stale90to365.add(file.sizeBytes());
            } else {
                dormantOver1y.add(file.sizeBytes());
            }

            if (file.ageDays() >= staleThresholdDays) {
                staleFilesCount++;
                staleBytes += file.sizeBytes();
            }

            boolean fileHasAlert = false;

            // Hygiene check A: Magic-byte extension mismatch
            if (inspect != null && Boolean.TRUE.equals(inspect.get("extensionMismatch"))) {
                extensionMismatchPaths.add(file.path());
                String mime = stringVal(inspect.get("detectedMime"), "unknown format");
                extensionMismatchDetails.add(
                        "'"
                                + file.name()
                                + "' has extension ."
                                + file.extension()
                                + " but contains "
                                + mime
                                + " content");
                fileHasAlert = true;
            }

            // Hygiene check B: Exposed credentials / keys / private IDs via Privacy Shield
            String snippet =
                    inspect != null && inspect.get("textSnippet") instanceof String s ? s : "";
            RedactionResult shield = redactor.redact(i + 1, file.name(), null, snippet);
            if ("SENSITIVE_SECRET".equals(shield.category())) {
                exposedCredentialPaths.add(file.path());
                fileHasAlert = true;
            } else if ("SENSITIVE_ID".equals(shield.category())
                    || hasTag(tags, "flag:private")
                    || hasTag(tags, "context:govt")) {
                exposedSensitivePaths.add(file.path());
                fileHasAlert = true;
            }

            // Hygiene check C: Abandoned partial downloads
            if (file.isPartialDownload()) {
                abandonedDownloadPaths.add(file.path());
                partialDownloadBytes += file.sizeBytes();
                fileHasAlert = true;
            }

            // Hygiene check D: Leftover installers
            if (INSTALLER_EXTENSIONS.contains(file.extension()) || "Installers".equals(category)) {
                legacyInstallerPaths.add(file.path());
                if (!isDuplicate) {
                    legacyInstallerBytes += file.sizeBytes();
                }
                fileHasAlert = true;
            }

            // Hygiene check E: Zero-byte empty files
            if (file.sizeBytes() == 0 && !file.isPartialDownload()) {
                zeroBytePaths.add(file.path());
                fileHasAlert = true;
            }

            if (fileHasAlert) {
                alertedPaths.add(file.path());
            }

            analyzedFiles.add(
                    new AnalyzedFile(file, category, isDuplicate, fileHasAlert, shield.category()));
        }

        // 3. Version-Sprawl Detection (near-duplicate version/draft/final naming clusters,
        // excluding exact SHA-256 duplicates already grouped in duplicateClusters)
        List<VersionSprawlGroup> versionSprawlGroups =
                detectVersionSprawl(regularFiles, duplicatePathSet);

        // 4. Assemble Findings sorted by severity (HIGH -> MEDIUM -> INFO)
        List<AuditFinding> findings = new ArrayList<>();
        int findingSeq = 1;

        if (!exposedCredentialPaths.isEmpty()) {
            findings.add(
                    new AuditFinding(
                            "find_" + String.format("%02d", findingSeq++),
                            "HIGH",
                            "EXPOSED_CREDENTIALS",
                            "Exposed credentials, keys, or secrets detected",
                            exposedCredentialPaths.size()
                                    + " file(s) appear to contain API keys, private keys, or"
                                    + " secret configuration (.env/.pem/.key). Move them into a"
                                    + " secure vault or protected directory.",
                            List.copyOf(exposedCredentialPaths)));
        }
        if (!extensionMismatchPaths.isEmpty()) {
            String detail =
                    extensionMismatchDetails.size() == 1
                            ? extensionMismatchDetails.getFirst() + "."
                            : extensionMismatchDetails.size()
                                    + " file(s) have content signatures contradicting their"
                                    + " filename extension (e.g. "
                                    + extensionMismatchDetails.getFirst()
                                    + ").";
            findings.add(
                    new AuditFinding(
                            "find_" + String.format("%02d", findingSeq++),
                            "HIGH",
                            "EXTENSION_MISMATCH",
                            "File extension does not match content signature",
                            detail,
                            List.copyOf(extensionMismatchPaths)));
        }
        if (!exposedSensitivePaths.isEmpty()) {
            findings.add(
                    new AuditFinding(
                            "find_" + String.format("%02d", findingSeq++),
                            "HIGH",
                            "EXPOSED_SENSITIVE_FILES",
                            "Sensitive personal, tax, or ID documents in workspace",
                            exposedSensitivePaths.size()
                                    + " sensitive/official file(s) (passport, tax, ID, or custom"
                                    + " private keyword matches) are sitting in this folder.",
                            List.copyOf(exposedSensitivePaths)));
        }
        if (!duplicateClusters.isEmpty()) {
            List<String> dupPaths = new ArrayList<>();
            for (DuplicateClusterItem c : duplicateClusters) {
                dupPaths.addAll(c.duplicatePaths());
            }
            findings.add(
                    new AuditFinding(
                            "find_" + String.format("%02d", findingSeq++),
                            "MEDIUM",
                            "EXACT_DUPLICATES",
                            duplicatePathSet.size() + " exact SHA-256 duplicate file(s)",
                            "Byte-identical copies across "
                                    + duplicateClusters.size()
                                    + " cluster(s) are wasting "
                                    + formatBytesHuman(duplicateWastedBytes)
                                    + ".",
                            List.copyOf(dupPaths)));
        }
        if (!legacyInstallerPaths.isEmpty()) {
            findings.add(
                    new AuditFinding(
                            "find_" + String.format("%02d", findingSeq++),
                            "MEDIUM",
                            "LEGACY_INSTALLERS",
                            legacyInstallerPaths.size() + " leftover application installer(s)",
                            "Installer packages (.dmg/.pkg/.exe/.iso) consume "
                                    + formatBytesHuman(legacyInstallerBytes)
                                    + " and can usually be archived or removed after installation.",
                            List.copyOf(legacyInstallerPaths)));
        }
        if (!abandonedDownloadPaths.isEmpty()) {
            findings.add(
                    new AuditFinding(
                            "find_" + String.format("%02d", findingSeq++),
                            "MEDIUM",
                            "ABANDONED_DOWNLOADS",
                            abandonedDownloadPaths.size() + " incomplete browser download(s)",
                            "Partial download artifacts (.crdownload/.part/.download) occupying "
                                    + formatBytesHuman(partialDownloadBytes)
                                    + ".",
                            List.copyOf(abandonedDownloadPaths)));
        }
        if (!versionSprawlGroups.isEmpty()) {
            List<String> sprawlPaths = new ArrayList<>();
            for (VersionSprawlGroup g : versionSprawlGroups) {
                for (VersionSprawlFile f : g.files()) {
                    sprawlPaths.add(f.path());
                }
            }
            findings.add(
                    new AuditFinding(
                            "find_" + String.format("%02d", findingSeq++),
                            "INFO",
                            "VERSION_SPRAWL",
                            versionSprawlGroups.size() + " version-sprawl document cluster(s)",
                            "Multiple draft/final/numbered variants share the same base name."
                                    + " Archive superseded drafts to reduce clutter.",
                            List.copyOf(sprawlPaths)));
        }
        if (!zeroBytePaths.isEmpty()) {
            findings.add(
                    new AuditFinding(
                            "find_" + String.format("%02d", findingSeq++),
                            "INFO",
                            "ZERO_BYTE_FILES",
                            zeroBytePaths.size() + " empty (0-byte) file(s)",
                            "Zero-byte placeholder or broken export files cluttering the"
                                    + " workspace.",
                            List.copyOf(zeroBytePaths)));
        }
        if (!emptyDirPaths.isEmpty()) {
            findings.add(
                    new AuditFinding(
                            "find_" + String.format("%02d", findingSeq++),
                            "INFO",
                            "EMPTY_SUBFOLDERS",
                            emptyDirPaths.size() + " empty subfolder(s)",
                            "Subfolders containing no files can be cleaned up automatically during"
                                    + " organization.",
                            List.copyOf(emptyDirPaths)));
        }

        int highSeverityCount =
                (int) findings.stream().filter(f -> "HIGH".equals(f.severity())).count();
        long reclaimableBytes = duplicateWastedBytes + legacyInstallerBytes + partialDownloadBytes;

        // 5. Compute Deterministic Workspace Health Score (0–100)
        AuditHealth health =
                computeHealthScore(
                        regularFiles.size(),
                        totalBytes,
                        duplicatePathSet.size(),
                        duplicateWastedBytes,
                        highSeverityCount,
                        exposedCredentialPaths.size(),
                        extensionMismatchPaths.size(),
                        exposedSensitivePaths.size(),
                        legacyInstallerPaths.size(),
                        legacyInstallerBytes,
                        abandonedDownloadPaths.size(),
                        staleFilesCount,
                        staleThresholdDays,
                        zeroBytePaths.size() + emptyDirPaths.size(),
                        versionSprawlGroups.size(),
                        reclaimableBytes);

        // 6. Category Breakdown (sorted by bytes desc, then count desc)
        long denomBytes = Math.max(1L, totalBytes);
        List<CategoryBreakdownItem> categoryBreakdown =
                categoryMap.entrySet().stream()
                        .map(e ->
                                new CategoryBreakdownItem(
                                        e.getKey(),
                                        e.getValue().count,
                                        e.getValue().bytes,
                                        round1((e.getValue().bytes * 100.0) / denomBytes)))
                        .sorted(
                                Comparator.comparingLong(CategoryBreakdownItem::totalBytes)
                                        .reversed()
                                        .thenComparing(
                                                Comparator.comparingInt(
                                                                CategoryBreakdownItem::fileCount)
                                                        .reversed()))
                        .toList();

        // 7. Top 10 Largest Files
        List<LargestFileItem> largestFiles =
                analyzedFiles.stream()
                        .filter(af -> af.file().sizeBytes() > 0)
                        .sorted(
                                Comparator.comparingLong((AnalyzedFile af) -> af.file().sizeBytes())
                                        .reversed()
                                        .thenComparing(af -> af.file().name()))
                        .limit(MAX_LARGEST_FILES)
                        .map(af ->
                                new LargestFileItem(
                                        af.file().path(),
                                        af.file().relativePath(),
                                        af.file().name(),
                                        af.category(),
                                        af.file().sizeBytes(),
                                        round1((af.file().sizeBytes() * 100.0) / denomBytes),
                                        af.file().ageDays()))
                        .toList();

        // 8. Recursive Subfolder Rollup (top 20)
        List<SubfolderRollupItem> subfolderRollup =
                subfolderMap.entrySet().stream()
                        .map(e ->
                                new SubfolderRollupItem(
                                        e.getKey(),
                                        e.getValue().count,
                                        e.getValue().bytes,
                                        round1((e.getValue().bytes * 100.0) / denomBytes)))
                        .sorted(
                                Comparator.comparingLong(SubfolderRollupItem::totalBytes)
                                        .reversed()
                                        .thenComparing(SubfolderRollupItem::relativePath))
                        .limit(MAX_SUBFOLDER_ROLLUPS)
                        .toList();

        // 9. Age Distribution
        List<AgeBucketItem> ageDistribution =
                List.of(
                        recent30.toItem(),
                        aging30to90.toItem(),
                        stale90to365.toItem(),
                        dormantOver1y.toItem());

        // 10. Prioritized Recommendations with 1-Click Workflow Handoffs
        List<AuditRecommendation> recommendations =
                buildRecommendations(
                        rootDir,
                        includeSubfolders,
                        regularFiles.size(),
                        duplicatePathSet.size(),
                        duplicateWastedBytes,
                        reclaimableBytes,
                        legacyInstallerPaths.size(),
                        exposedCredentialPaths.size() + exposedSensitivePaths.size(),
                        versionSprawlGroups.size(),
                        staleFilesCount,
                        staleThresholdDays);

        // 11. Bounded file list (top 500 prioritized by alerts/duplicates/size)
        boolean filesTruncated = analyzedFiles.size() > MAX_RETURNED_FILES;
        List<AuditedFileItem> boundedFiles =
                analyzedFiles.stream()
                        .sorted(
                                Comparator.comparing((AnalyzedFile af) -> af.hasAlert() ? 0 : 1)
                                        .thenComparing(af -> af.isDuplicate() ? 0 : 1)
                                        .thenComparing(
                                                Comparator.comparingLong((AnalyzedFile af) ->
                                                                af.file().sizeBytes())
                                                        .reversed())
                                        .thenComparing(af -> af.file().relativePath()))
                        .limit(MAX_RETURNED_FILES)
                        .map(af ->
                                new AuditedFileItem(
                                        af.file().path(),
                                        af.file().relativePath(),
                                        af.file().name(),
                                        af.category(),
                                        af.file().sizeBytes(),
                                        af.file().ageDays(),
                                        af.isDuplicate(),
                                        af.hasAlert()))
                        .toList();

        AuditSummary summary =
                new AuditSummary(
                        regularFiles.size() + directories.size(),
                        regularFiles.size(),
                        directories.size(),
                        totalBytes,
                        reclaimableBytes,
                        duplicatePathSet.size(),
                        duplicateWastedBytes,
                        staleFilesCount,
                        staleBytes,
                        findings.size(),
                        highSeverityCount,
                        versionSprawlGroups.size());

        FolderAuditReport report =
                new FolderAuditReport(
                        "audit_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12),
                        rootDir,
                        now.toString(),
                        staleThresholdDays,
                        scanTruncated,
                        filesTruncated,
                        health,
                        summary,
                        categoryBreakdown,
                        largestFiles,
                        subfolderRollup,
                        ageDistribution,
                        duplicateClusters,
                        findings,
                        versionSprawlGroups,
                        recommendations,
                        boundedFiles);

        return objectMapper.convertValue(report, MAP_TYPE);
    }

    private AuditHealth computeHealthScore(
            int totalFiles,
            long totalBytes,
            int duplicateFiles,
            long duplicateBytes,
            int highSeverityAlerts,
            int exposedCreds,
            int extMismatches,
            int exposedSensitive,
            int legacyInstallers,
            long legacyInstallerBytes,
            int abandonedDownloads,
            int staleFiles,
            int staleThresholdDays,
            int emptyArtifacts,
            int versionSprawlGroups,
            long reclaimableBytes) {
        if (totalFiles == 0) {
            return new AuditHealth(
                    100,
                    "HEALTHY",
                    "This folder is clean and empty — nothing needs cleanup.",
                    List.of());
        }

        int score = 100;
        List<HealthDeduction> deductions = new ArrayList<>();

        // 1. Exact duplicate waste (up to -25 pts)
        if (duplicateFiles > 0) {
            double dupByteRatio = totalBytes > 0 ? (duplicateBytes * 100.0) / totalBytes : 0.0;
            int penalty =
                    Math.min(
                            25,
                            Math.max(4, (int) Math.round(dupByteRatio * 0.6) + duplicateFiles * 2));
            score -= penalty;
            deductions.add(
                    new HealthDeduction(
                            "DUPLICATE_WASTE",
                            -penalty,
                            duplicateFiles
                                    + " exact duplicate file(s) wasting "
                                    + formatBytesHuman(duplicateBytes)
                                    + " ("
                                    + round1(dupByteRatio)
                                    + "% of folder size)"));
        }

        // 2. High-severity hygiene & privacy exposure (up to -30 pts)
        if (highSeverityAlerts > 0) {
            int penalty =
                    Math.min(30, exposedCreds * 10 + extMismatches * 8 + exposedSensitive * 4);
            penalty = Math.max(6, penalty);
            score -= penalty;
            List<String> parts = new ArrayList<>();
            if (exposedCreds > 0) parts.add(exposedCreds + " exposed credential/key file(s)");
            if (extMismatches > 0) parts.add(extMismatches + " extension mismatch(es)");
            if (exposedSensitive > 0) parts.add(exposedSensitive + " sensitive/ID document(s)");
            deductions.add(
                    new HealthDeduction("HYGIENE_ALERTS", -penalty, String.join(", ", parts)));
        }

        // 3. Leftover installers & incomplete downloads (up to -20 pts)
        if (legacyInstallers > 0 || abandonedDownloads > 0) {
            int penalty = Math.min(20, legacyInstallers * 4 + abandonedDownloads * 5);
            score -= penalty;
            List<String> parts = new ArrayList<>();
            if (legacyInstallers > 0) {
                parts.add(
                        legacyInstallers
                                + " installer(s) ("
                                + formatBytesHuman(legacyInstallerBytes)
                                + ")");
            }
            if (abandonedDownloads > 0) {
                parts.add(abandonedDownloads + " incomplete download(s)");
            }
            deductions.add(
                    new HealthDeduction(
                            "INSTALLERS_AND_PARTIALS", -penalty, String.join(" and ", parts)));
        }

        // 4. Stale clutter (up to -15 pts)
        double staleRatio = (staleFiles * 100.0) / totalFiles;
        if (staleFiles >= 3 && staleRatio >= 25.0) {
            int penalty = Math.min(15, Math.max(3, (int) Math.round(staleRatio / 6.0)));
            score -= penalty;
            deductions.add(
                    new HealthDeduction(
                            "STALE_CLUTTER",
                            -penalty,
                            staleFiles
                                    + " file(s) ("
                                    + Math.round(staleRatio)
                                    + "%) untouched for over "
                                    + staleThresholdDays
                                    + " days"));
        }

        // 5. Version sprawl & empty clutter (up to -10 pts)
        if (versionSprawlGroups > 0 || emptyArtifacts > 0) {
            int penalty = Math.min(10, versionSprawlGroups * 3 + Math.min(4, emptyArtifacts));
            score -= penalty;
            List<String> parts = new ArrayList<>();
            if (versionSprawlGroups > 0) {
                parts.add(versionSprawlGroups + " version-sprawl cluster(s)");
            }
            if (emptyArtifacts > 0) {
                parts.add(emptyArtifacts + " empty file(s)/folder(s)");
            }
            deductions.add(
                    new HealthDeduction("SPRAWL_AND_EMPTY", -penalty, String.join(" and ", parts)));
        }

        score = Math.max(0, Math.min(100, score));
        String grade;
        if (score >= 80) {
            grade = "HEALTHY";
        } else if (score >= 60) {
            grade = "NEEDS_CLEANUP";
        } else if (score >= 40) {
            grade = "CLUTTERED";
        } else {
            grade = "HIGH_WASTE";
        }

        String headline =
                buildHeadline(
                        grade,
                        reclaimableBytes,
                        duplicateFiles,
                        legacyInstallers,
                        exposedCreds + extMismatches,
                        totalFiles);

        return new AuditHealth(score, grade, headline, List.copyOf(deductions));
    }

    private static String buildHeadline(
            String grade,
            long reclaimableBytes,
            int duplicateFiles,
            int legacyInstallers,
            int criticalSecurityCount,
            int totalFiles) {
        if (criticalSecurityCount > 0 && reclaimableBytes > 0) {
            return "Review "
                    + criticalSecurityCount
                    + " high-priority hygiene/security alert(s) and reclaim "
                    + formatBytesHuman(reclaimableBytes)
                    + " of wasted space.";
        }
        if (criticalSecurityCount > 0) {
            return "Review "
                    + criticalSecurityCount
                    + " high-priority hygiene or credential alert(s) across "
                    + totalFiles
                    + " files.";
        }
        if (reclaimableBytes > 0) {
            List<String> wins = new ArrayList<>();
            if (duplicateFiles > 0) wins.add(duplicateFiles + " exact duplicate(s)");
            if (legacyInstallers > 0) wins.add(legacyInstallers + " leftover installer(s)");
            String cause = wins.isEmpty() ? "clutter" : String.join(" and ", wins);
            return "Reclaim " + formatBytesHuman(reclaimableBytes) + " by clearing " + cause + ".";
        }
        if ("HEALTHY".equals(grade)) {
            return "Workspace looks tidy across "
                    + totalFiles
                    + " files with no major duplicate or hygiene issues.";
        }
        return "Organizing "
                + totalFiles
                + " files will reduce clutter and separate stale items cleanly.";
    }

    private List<AuditRecommendation> buildRecommendations(
            String rootDir,
            boolean includeSubfolders,
            int regularFiles,
            int duplicateFiles,
            long duplicateWastedBytes,
            long reclaimableBytes,
            int legacyInstallers,
            int sensitiveFilesCount,
            int versionSprawlGroups,
            int staleFilesCount,
            int staleThresholdDays) {
        List<AuditRecommendation> recs = new ArrayList<>();
        if (regularFiles == 0) {
            return recs;
        }

        Map<String, Object> organizerPrefill = new LinkedHashMap<>();
        organizerPrefill.put("targetDirectory", rootDir);
        organizerPrefill.put("includeSubfolders", includeSubfolders);
        organizerPrefill.put("deduplicateByContent", true);
        organizerPrefill.put("removeEmptyFolders", true);

        if (duplicateFiles > 0 || regularFiles >= 5) {
            String title =
                    duplicateFiles > 0
                            ? "Organize folder & isolate " + duplicateFiles + " exact duplicate(s)"
                            : "Organize " + regularFiles + " files with rule-based sorting";
            String impact =
                    duplicateFiles > 0
                            ? "Reclaims "
                                    + formatBytesHuman(duplicateWastedBytes)
                                    + " into _Duplicates/ and sorts files offline with 1-click Undo"
                            : "Sorts files deterministically by context & type with 1-click Undo";
            recs.add(
                    new AuditRecommendation(
                            "rec_rule_organize",
                            duplicateFiles > 0 ? "HIGH" : "MEDIUM",
                            title,
                            impact,
                            "HANDOFF_WORKFLOW",
                            "workspace-organizer",
                            organizerPrefill));
        }

        Map<String, Object> aiOrgPrefill = new LinkedHashMap<>();
        aiOrgPrefill.put("targetDirectory", rootDir);
        aiOrgPrefill.put("includeSubfolders", includeSubfolders);
        aiOrgPrefill.put("deduplicateByContent", true);
        aiOrgPrefill.put("removeEmptyFolders", true);
        if (versionSprawlGroups > 0 || regularFiles >= 8) {
            recs.add(
                    new AuditRecommendation(
                            "rec_ai_organize",
                            "MEDIUM",
                            "Design custom project folders with AI Folder Organizer",
                            "Uses Privacy Shield + conversational planning to group related files"
                                    + " cleanly",
                            "HANDOFF_WORKFLOW",
                            "ai-folder-organizer",
                            aiOrgPrefill));
        }

        if (sensitiveFilesCount > 0 || legacyInstallers > 0 || staleFilesCount >= 5) {
            Map<String, Object> finderPrefill = new LinkedHashMap<>();
            finderPrefill.put("targetDirectory", rootDir);
            finderPrefill.put("includeSubfolders", includeSubfolders);
            String title =
                    sensitiveFilesCount > 0
                            ? "Locate & review sensitive or official documents"
                            : "Search inside this folder by topic or content";
            String impact =
                    sensitiveFilesCount > 0
                            ? sensitiveFilesCount
                                    + " sensitive/official file(s) flagged — inspect or locate"
                                    + " specific records quickly"
                            : staleFilesCount
                                    + " file(s) older than "
                                    + staleThresholdDays
                                    + " days — find what still matters before archiving";
            recs.add(
                    new AuditRecommendation(
                            "rec_document_finder",
                            sensitiveFilesCount > 0 ? "HIGH" : "INFO",
                            title,
                            impact,
                            "HANDOFF_WORKFLOW",
                            "document-finder",
                            finderPrefill));
        }

        if (reclaimableBytes > 0 && legacyInstallers > 0) {
            recs.add(
                    new AuditRecommendation(
                            "rec_installers",
                            "MEDIUM",
                            "Review & clear " + legacyInstallers + " leftover installer package(s)",
                            "Inspect installers in Duplicates & Alerts tab to reclaim up to "
                                    + formatBytesHuman(reclaimableBytes)
                                    + " total",
                            "INSPECT_TAB",
                            null,
                            Map.of("tab", "alerts")));
        }

        return List.copyOf(recs);
    }

    private List<DuplicateClusterItem> buildDuplicateClusters(
            List<ScannedFile> files, Map<String, String> shaByPath) {
        Map<String, List<ScannedFile>> groups = new LinkedHashMap<>();
        for (ScannedFile file : files) {
            String sha = shaByPath.get(file.path());
            if (sha != null && !sha.isBlank()) {
                groups.computeIfAbsent(sha, ignored -> new ArrayList<>()).add(file);
            }
        }

        List<DuplicateClusterItem> clusters = new ArrayList<>();
        for (Map.Entry<String, List<ScannedFile>> entry : groups.entrySet()) {
            List<ScannedFile> group = entry.getValue();
            if (group.size() < 2) {
                continue;
            }
            group.sort(
                    Comparator.comparingInt((ScannedFile f) ->
                                    DUPLICATE_NAME_HINT.matcher(stripExtension(f.name())).matches()
                                            ? 1
                                            : 0)
                            .thenComparingInt(f -> f.relativePath().length())
                            .thenComparing(f ->
                                    f.modifiedEpochMs() == null
                                            ? Long.MAX_VALUE
                                            : f.modifiedEpochMs())
                            .thenComparing(ScannedFile::path));

            ScannedFile canonical = group.getFirst();
            List<String> dupPaths = new ArrayList<>();
            long wasted = 0L;
            for (int i = 1; i < group.size(); i++) {
                dupPaths.add(group.get(i).path());
                wasted += group.get(i).sizeBytes();
            }
            String sha = entry.getKey();
            String prefix = sha.length() > 10 ? sha.substring(0, 10) : sha;
            clusters.add(
                    new DuplicateClusterItem(
                            prefix,
                            canonical.path(),
                            canonical.name(),
                            List.copyOf(dupPaths),
                            canonical.sizeBytes(),
                            wasted));
        }

        clusters.sort(
                Comparator.comparingLong(DuplicateClusterItem::wastedBytes)
                        .reversed()
                        .thenComparing(DuplicateClusterItem::canonicalName));
        return List.copyOf(clusters);
    }

    private List<VersionSprawlGroup> detectVersionSprawl(
            List<ScannedFile> files, Set<String> exactDuplicatePaths) {
        Map<String, List<SprawlCandidate>> byStemAndExt = new LinkedHashMap<>();
        for (ScannedFile file : files) {
            if (file.isPartialDownload()
                    || file.name().startsWith(".")
                    || exactDuplicatePaths.contains(file.path())) {
                continue;
            }
            String stem = stripExtension(file.name());
            String stripped = stripVersionSuffixes(stem);
            boolean hadVersionMarker = !stripped.equalsIgnoreCase(stem);
            String normalizedBase =
                    NON_ALNUM.matcher(stripped.toLowerCase(Locale.ROOT)).replaceAll(" ").trim();
            if (normalizedBase.length() < 3) {
                continue;
            }
            String key = normalizedBase + "|" + file.extension();
            byStemAndExt
                    .computeIfAbsent(key, ignored -> new ArrayList<>())
                    .add(new SprawlCandidate(file, normalizedBase, hadVersionMarker));
        }

        List<VersionSprawlGroup> groups = new ArrayList<>();
        for (List<SprawlCandidate> candidates : byStemAndExt.values()) {
            if (candidates.size() < 2) {
                continue;
            }
            boolean anyVersionMarker =
                    candidates.stream().anyMatch(SprawlCandidate::hadVersionMarker);
            if (!anyVersionMarker) {
                continue;
            }
            Set<String> distinctNames = new HashSet<>();
            for (SprawlCandidate c : candidates) {
                distinctNames.add(c.file().name().toLowerCase(Locale.ROOT));
            }
            if (distinctNames.size() < 2) {
                continue;
            }

            List<VersionSprawlFile> sortedFiles =
                    candidates.stream()
                            .map(SprawlCandidate::file)
                            .sorted(
                                    Comparator.comparingLong(ScannedFile::ageDays)
                                            .thenComparing(ScannedFile::name))
                            .map(f ->
                                    new VersionSprawlFile(
                                            f.path(),
                                            f.relativePath(),
                                            f.name(),
                                            f.sizeBytes(),
                                            f.ageDays()))
                            .toList();

            groups.add(new VersionSprawlGroup(candidates.getFirst().normalizedBase(), sortedFiles));
        }

        groups.sort(
                Comparator.comparingInt((VersionSprawlGroup g) -> g.files().size())
                        .reversed()
                        .thenComparing(VersionSprawlGroup::baseStem));
        if (groups.size() > MAX_VERSION_SPRAWL_GROUPS) {
            return List.copyOf(groups.subList(0, MAX_VERSION_SPRAWL_GROUPS));
        }
        return List.copyOf(groups);
    }

    static String stripVersionSuffixes(String stem) {
        String current = stem == null ? "" : stem.trim();
        for (int pass = 0; pass < 3; pass++) {
            String next = VERSION_COPY_SUFFIX.matcher(current).replaceFirst("").trim();
            if (next.equals(current) || next.length() < 2) {
                break;
            }
            current = next;
        }
        return current;
    }

    private String resolveAuditCategory(List<FileTag> tags, String extension) {
        if (INSTALLER_EXTENSIONS.contains(extension)) {
            return "Installers";
        }
        return tagger.resolveCategory(tags, false);
    }

    private static boolean hasTag(List<FileTag> tags, String targetTag) {
        return tags.stream().anyMatch(t -> targetTag.equals(t.tag()));
    }

    private static void markAncestorDirsNonEmpty(String relativePath, Set<String> nonEmptyDirs) {
        int idx = relativePath.lastIndexOf('/');
        while (idx > 0) {
            String parent = relativePath.substring(0, idx);
            nonEmptyDirs.add(parent);
            idx = parent.lastIndexOf('/');
        }
    }

    private static String normalizeRelativePath(String rel) {
        if (rel == null) return "";
        String cleaned = rel.replace('\\', '/').trim();
        while (cleaned.startsWith("/")) {
            cleaned = cleaned.substring(1);
        }
        while (cleaned.endsWith("/")) {
            cleaned = cleaned.substring(0, cleaned.length() - 1);
        }
        return cleaned;
    }

    private static long computeAgeDays(long nowMs, Long modifiedEpochMs) {
        if (modifiedEpochMs == null || modifiedEpochMs <= 0 || modifiedEpochMs > nowMs) {
            return 0L;
        }
        return (nowMs - modifiedEpochMs) / MS_PER_DAY;
    }

    private static int parseStaleThreshold(Object raw) {
        if (raw instanceof Number n) {
            return Math.max(1, Math.min(3650, n.intValue()));
        }
        if (raw instanceof String s && !s.isBlank()) {
            try {
                return Math.max(1, Math.min(3650, Integer.parseInt(s.trim())));
            } catch (NumberFormatException ignored) {
                return 90;
            }
        }
        return 90;
    }

    private static List<String> parsePrivateKeywords(Object raw) {
        if (!(raw instanceof String s) || s.isBlank()) {
            return List.of();
        }
        List<String> out = new ArrayList<>();
        for (String token : s.split(",")) {
            String trimmed = token.trim();
            if (!trimmed.isEmpty()) {
                out.add(trimmed);
            }
        }
        return out;
    }

    private static String extractExtension(Object rawExt, String name) {
        if (rawExt instanceof String s && !s.isBlank()) {
            return s.toLowerCase(Locale.ROOT).replaceFirst("^\\.", "");
        }
        int dot = name.lastIndexOf('.');
        if (dot > 0 && dot < name.length() - 1) {
            return name.substring(dot + 1).toLowerCase(Locale.ROOT);
        }
        return "";
    }

    private static String stripExtension(String name) {
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    private static double round1(double val) {
        return Math.round(val * 10.0) / 10.0;
    }

    public static String formatBytesHuman(long bytes) {
        if (bytes <= 0) return "0 B";
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024L * 1024L) {
            return String.format(Locale.US, "%.1f KB", bytes / 1024.0);
        }
        if (bytes < 1024L * 1024L * 1024L) {
            return String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0));
        }
        return String.format(Locale.US, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0));
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> asMapList(Object raw) {
        if (!(raw instanceof List<?> list)) {
            return List.of();
        }
        List<Map<String, Object>> out = new ArrayList<>(list.size());
        for (Object item : list) {
            if (item instanceof Map<?, ?> m) {
                out.add((Map<String, Object>) m);
            }
        }
        return out;
    }

    private static Map<String, Map<String, Object>> indexByPath(List<Map<String, Object>> items) {
        Map<String, Map<String, Object>> map = new HashMap<>();
        for (Map<String, Object> item : items) {
            String path = stringVal(item.get("path"), "");
            if (!path.isBlank()) {
                map.put(path, item);
            }
        }
        return map;
    }

    private static Map<String, String> indexHashes(List<Map<String, Object>> items) {
        Map<String, String> map = new HashMap<>();
        for (Map<String, Object> item : items) {
            String path = stringVal(item.get("path"), "");
            String sha = stringVal(item.get("sha256"), "");
            if (!path.isBlank() && !sha.isBlank()) {
                map.put(path, sha);
            }
        }
        return map;
    }

    private static String stringVal(Object raw, String fallback) {
        if (raw == null) return fallback;
        String s = String.valueOf(raw).trim();
        return s.isEmpty() ? fallback : s;
    }

    private static long asLong(Object raw) {
        return raw instanceof Number n ? n.longValue() : 0L;
    }

    private static Long asNullableLong(Object raw) {
        return raw instanceof Number n ? n.longValue() : null;
    }

    private record ScannedFile(
            String path,
            String relativePath,
            String name,
            String extension,
            long sizeBytes,
            Long modifiedEpochMs,
            long ageDays,
            boolean isPartialDownload) {}

    private record AnalyzedFile(
            ScannedFile file,
            String category,
            boolean isDuplicate,
            boolean hasAlert,
            String privacyCategory) {}

    private record SprawlCandidate(
            ScannedFile file, String normalizedBase, boolean hadVersionMarker) {}

    private static final class CategoryAccumulator {
        int count;
        long bytes;

        void add(long size) {
            count++;
            bytes += size;
        }
    }

    private static final class SubfolderAccumulator {
        int count;
        long bytes;

        void add(long size) {
            count++;
            bytes += size;
        }
    }

    private static final class AgeAccumulator {
        final String bucket;
        final String label;
        int count;
        long bytes;

        AgeAccumulator(String bucket, String label) {
            this.bucket = bucket;
            this.label = label;
        }

        void add(long size) {
            count++;
            bytes += size;
        }

        AgeBucketItem toItem() {
            return new AgeBucketItem(bucket, label, count, bytes);
        }
    }
}
