package com.desktopautomation.orchestrator.capabilities.organizer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.desktopautomation.orchestrator.capabilities.organizer.model.ConfidenceLevel;
import com.desktopautomation.orchestrator.capabilities.organizer.model.FileTag;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class DeterministicFileTaggerTest {

    private final DeterministicFileTagger tagger = new DeterministicFileTagger();

    @Test
    void classifiesGovtFinanceWorkPersonalScreenshotsAndPrivateFromMultiSignalHints() {
        List<FileTag> govt =
                tagger.extractTags("passport_renewal_2026.pdf", "pdf", Map.of(), List.of());
        assertEquals("Govt & Official", tagger.resolveCategory(govt, false));
        assertEquals(
                ConfidenceLevel.HIGH,
                tagger.assessConfidence("passport_renewal_2026.pdf", govt, false));

        // Ambiguous filename resolved accurately via bounded local text-header peek!
        List<FileTag> financeViaSnippet =
                tagger.extractTags(
                        "document_9182.txt",
                        "txt",
                        Map.of(
                                "detectedCategory",
                                "DOCUMENT",
                                "textSnippet",
                                "Monthly Invoice #4021 for Cloud Hosting"),
                        List.of());
        assertEquals("Finance", tagger.resolveCategory(financeViaSnippet, false));
        assertTrue(
                financeViaSnippet.stream()
                        .anyMatch(t ->
                                t.tag().equals("context:finance")
                                        && t.source().equals("CONTENT_SNIPPET")));

        // Provenance domain classification (work domain github.com)
        List<FileTag> workViaProvenance =
                tagger.extractTags(
                        "release-bundle.zip",
                        "zip",
                        Map.of("sourceDomain", "github.com", "detectedCategory", "ARCHIVE"),
                        List.of());
        assertEquals("Work", tagger.resolveCategory(workViaProvenance, false));

        // macOS screenshot tag beats generic image category
        List<FileTag> screenshot =
                tagger.extractTags(
                        "capture_01.png",
                        "png",
                        Map.of("isScreenshot", true, "detectedCategory", "IMAGE"),
                        List.of());
        assertEquals("Screenshots", tagger.resolveCategory(screenshot, false));

        // Custom private keyword overrides into Private category
        List<FileTag> priv =
                tagger.extractTags(
                        "confidential_notes.md", "md", Map.of(), List.of("confidential"));
        assertEquals("Private", tagger.resolveCategory(priv, false));
    }

    @Test
    void flagsGenericNamesExtensionMismatchesAndConflictsAsLowConfidence() {
        List<FileTag> genericPdf =
                tagger.extractTags(
                        "scan_0042.pdf", "pdf", Map.of("detectedCategory", "DOCUMENT"), List.of());
        assertEquals(
                ConfidenceLevel.LOW, tagger.assessConfidence("scan_0042.pdf", genericPdf, false));

        List<FileTag> mismatch =
                tagger.extractTags(
                        "avatar.jpg",
                        "jpg",
                        Map.of("detectedCategory", "IMAGE", "extensionMismatch", true),
                        List.of());
        assertEquals(ConfidenceLevel.LOW, tagger.assessConfidence("avatar.jpg", mismatch, false));
        assertTrue(mismatch.stream().anyMatch(t -> t.tag().equals("warn:extension_mismatch")));
    }

    @Test
    void recognizesWindowsInstallersAlongsideMacInstallers() {
        List<FileTag> msi = tagger.extractTags("PowerToys.msi", "msi", Map.of(), List.of());
        assertEquals("Installers", tagger.resolveCategory(msi, false));

        List<FileTag> exeSetup =
                tagger.extractTags("VSCodeSetup-x64.exe", "exe", Map.of(), List.of());
        assertEquals("Installers", tagger.resolveCategory(exeSetup, false));
        assertTrue(
                exeSetup.stream()
                        .anyMatch(t ->
                                t.tag().equals("kind:installer")
                                        && t.detail().equals("Application installer package.")));
    }
}
