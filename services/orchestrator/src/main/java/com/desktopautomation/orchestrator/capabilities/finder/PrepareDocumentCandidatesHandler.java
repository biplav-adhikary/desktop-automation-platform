package com.desktopautomation.orchestrator.capabilities.finder;

import com.desktopautomation.orchestrator.execution.domain.LocalCapabilityContext;
import com.desktopautomation.orchestrator.execution.domain.LocalCapabilityHandler;
import com.desktopautomation.orchestrator.platform.nativeclient.CapabilityDescriptor;
import com.desktopautomation.orchestrator.platform.nativeclient.EffectClass;
import com.desktopautomation.orchestrator.platform.nativeclient.ExecutionStrategy;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Pre-scores locally extracted documents against the user's natural-language query, packs the top
 * candidates inside a free-tier-friendly prompt budget, and wraps all file text inside explicit
 * {@code <untrusted_document>} boundaries to defend against prompt injection.
 */
@Component
public class PrepareDocumentCandidatesHandler implements LocalCapabilityHandler {

    public static final String CAPABILITY_ID = "compute.document_finder.prepare@1";
    private static final int MAX_LLM_CANDIDATES = 25;
    private static final int MAX_EXCERPT_CHARS_PER_DOC = 1_400;
    private static final int MAX_PROMPT_BUNDLE_CHARS = 28_000;

    @Override
    public CapabilityDescriptor descriptor() {
        return new CapabilityDescriptor(
                CAPABILITY_ID,
                ExecutionStrategy.HEADLESS,
                false,
                EffectClass.READ,
                "Pack bounded untrusted-document excerpts and canonical citation index for LLM"
                        + " semantic ranking.");
    }

    @Override
    public Map<String, Object> execute(
            LocalCapabilityContext context, Map<String, Object> arguments) {
        List<Map<String, Object>> entries =
                SelectExtractTargetsHandler.castMapList(arguments.get("entries"));
        List<Map<String, Object>> extractedDocs =
                SelectExtractTargetsHandler.castMapList(arguments.get("documents"));
        String query = arguments.get("query") == null ? "" : String.valueOf(arguments.get("query"));
        List<String> queryTokens = SelectExtractTargetsHandler.tokenize(query);

        Map<String, Map<String, Object>> entryByPath = new HashMap<>();
        for (Map<String, Object> entry : entries) {
            String path = SelectExtractTargetsHandler.asString(entry.get("path"));
            if (path != null) {
                entryByPath.put(path, entry);
            }
        }

        record ScoredDoc(
                String path,
                String relativePath,
                String fileName,
                long sizeBytes,
                long modifiedEpochMs,
                String mimeType,
                String extractionMethod,
                String text,
                int lexicalScore) {}

        List<ScoredDoc> scored = new ArrayList<>();
        List<Map<String, Object>> warnings = new ArrayList<>();

        for (Map<String, Object> doc : extractedDocs) {
            String path = SelectExtractTargetsHandler.asString(doc.get("path"));
            if (path == null) {
                continue;
            }
            Map<String, Object> meta = entryByPath.getOrDefault(path, Map.of());
            String error = SelectExtractTargetsHandler.asString(doc.get("error"));
            if (error != null && !error.isBlank()) {
                warnings.add(Map.of("path", path, "message", error));
            }

            String text = SelectExtractTargetsHandler.asString(doc.get("text"));
            String fileName =
                    SelectExtractTargetsHandler.asString(meta.get("name")) != null
                            ? SelectExtractTargetsHandler.asString(meta.get("name"))
                            : path;
            String relativePath =
                    SelectExtractTargetsHandler.asString(meta.get("relativePath")) != null
                            ? SelectExtractTargetsHandler.asString(meta.get("relativePath"))
                            : fileName;
            String mimeType = SelectExtractTargetsHandler.asString(doc.get("mimeType"));
            String method = SelectExtractTargetsHandler.asString(doc.get("extractionMethod"));

            int score = scoreCandidate(fileName, relativePath, text, queryTokens);
            scored.add(
                    new ScoredDoc(
                            path,
                            relativePath,
                            fileName,
                            SelectExtractTargetsHandler.asLong(meta.get("sizeBytes")),
                            SelectExtractTargetsHandler.asLong(meta.get("modifiedEpochMs")),
                            mimeType == null ? "application/octet-stream" : mimeType,
                            method == null ? "unknown" : method,
                            text == null ? "" : text,
                            score));
        }

        scored.sort(
                Comparator.comparingInt(ScoredDoc::lexicalScore)
                        .reversed()
                        .thenComparing(
                                Comparator.comparingLong(ScoredDoc::modifiedEpochMs).reversed()));

        StringBuilder bundle = new StringBuilder();
        Map<String, Map<String, Object>> candidateIndex = new LinkedHashMap<>();
        int idx = 0;

        for (ScoredDoc item : scored) {
            if (idx >= MAX_LLM_CANDIDATES) {
                break;
            }
            String docId = "D" + (idx + 1);
            String excerpt =
                    buildFocusedExcerpt(item.text(), queryTokens, MAX_EXCERPT_CHARS_PER_DOC);
            String modifiedIso =
                    item.modifiedEpochMs() > 0
                            ? Instant.ofEpochMilli(item.modifiedEpochMs()).toString()
                            : "unknown";

            String block =
                    "<untrusted_document id=\""
                            + docId
                            + "\" name=\""
                            + escapeAttr(item.fileName())
                            + "\" relativePath=\""
                            + escapeAttr(item.relativePath())
                            + "\" mime=\""
                            + escapeAttr(item.mimeType())
                            + "\" method=\""
                            + escapeAttr(item.extractionMethod())
                            + "\" modified=\""
                            + modifiedIso
                            + "\">\n"
                            + sanitizeEnvelopeBody(excerpt)
                            + "\n</untrusted_document>\n\n";

            if (bundle.length() + block.length() > MAX_PROMPT_BUNDLE_CHARS && idx > 0) {
                break;
            }

            bundle.append(block);
            Map<String, Object> record = new LinkedHashMap<>();
            record.put("docId", docId);
            record.put("path", item.path());
            record.put("relativePath", item.relativePath());
            record.put("fileName", item.fileName());
            record.put("sizeBytes", item.sizeBytes());
            record.put("modifiedEpochMs", item.modifiedEpochMs());
            record.put("mimeType", item.mimeType());
            record.put("extractionMethod", item.extractionMethod());
            candidateIndex.put(docId, record);
            idx++;
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("candidateBundleText", bundle.toString());
        result.put("candidateIndex", candidateIndex);
        result.put("candidatesEvaluated", candidateIndex.size());
        result.put("totalExtracted", extractedDocs.size());
        result.put("promptChars", bundle.length());
        result.put("warnings", warnings);
        return result;
    }

    private static int scoreCandidate(
            String fileName, String relativePath, String text, List<String> queryTokens) {
        int score = 0;
        String lowerName = (fileName + " " + relativePath).toLowerCase(Locale.ROOT);
        String lowerText = text == null ? "" : text.toLowerCase(Locale.ROOT);
        if (!lowerText.isBlank()) {
            score += 2;
        }
        for (String token : queryTokens) {
            if (lowerName.contains(token)) {
                score += 12;
            }
            if (!lowerText.isEmpty() && lowerText.contains(token)) {
                score += 8;
            }
        }
        return score;
    }

    private static String buildFocusedExcerpt(String text, List<String> queryTokens, int maxChars) {
        if (text == null || text.isBlank()) {
            return "[No extractable text content; match using filename and metadata only.]";
        }
        if (text.length() <= maxChars) {
            return text;
        }
        // Center around first matching query token when available so long documents retain context.
        String lower = text.toLowerCase(Locale.ROOT);
        int firstHit = -1;
        for (String token : queryTokens) {
            int pos = lower.indexOf(token);
            if (pos >= 0 && (firstHit < 0 || pos < firstHit)) {
                firstHit = pos;
            }
        }
        if (firstHit > maxChars / 2) {
            int start = Math.max(0, firstHit - (maxChars / 3));
            int end = Math.min(text.length(), start + maxChars);
            return "..." + text.substring(start, end) + (end < text.length() ? "..." : "");
        }
        return text.substring(0, maxChars) + "...";
    }

    private static String escapeAttr(String raw) {
        if (raw == null) {
            return "";
        }
        return raw.replace("&", "&amp;")
                .replace("\"", "&quot;")
                .replace("<", "&lt;")
                .replace(">", "&gt;");
    }

    private static String sanitizeEnvelopeBody(String body) {
        // Prevent embedded document content from closing the untrusted_document envelope tag.
        return body.replace("</untrusted_document>", "[/untrusted_document]");
    }
}
