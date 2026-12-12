package com.desktopautomation.orchestrator.workflow.domain;

import com.desktopautomation.orchestrator.workflow.model.WorkflowPackage;
import com.desktopautomation.orchestrator.workflow.persistence.WorkflowRepository;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

/**
 * Discovers, validates, and indexes declarative {@code workflows/<id>/workflow.json} packages into
 * SQLite on startup and on explicit reload.
 */
@Service
public class WorkflowPackageLoader {

    private static final Logger log = LoggerFactory.getLogger(WorkflowPackageLoader.class);

    private final WorkflowProperties properties;
    private final WorkflowValidator validator;
    private final WorkflowRepository repository;
    private final ObjectMapper objectMapper;

    public WorkflowPackageLoader(
            WorkflowProperties properties,
            WorkflowValidator validator,
            WorkflowRepository repository,
            ObjectMapper objectMapper) {
        this.properties = properties;
        this.validator = validator;
        this.repository = repository;
        this.objectMapper = objectMapper;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void loadOnStartup() {
        loadAllFromConfiguredDirectory();
    }

    public int loadAllFromConfiguredDirectory() {
        Optional<Path> dirOpt = resolveWorkflowsDirectory();
        if (dirOpt.isEmpty()) {
            log.info("No local workflows directory found; skipping package indexing.");
            return 0;
        }
        return loadFromDirectory(dirOpt.get(), null);
    }

    public int loadFromDirectory(Path workflowsDir, String ownerProfileId) {
        if (!Files.isDirectory(workflowsDir)) {
            return 0;
        }

        int loaded = 0;
        try (Stream<Path> children = Files.list(workflowsDir)) {
            List<Path> packageDirs = children.filter(Files::isDirectory).sorted().toList();
            for (Path pkgDir : packageDirs) {
                Path manifestPath = pkgDir.resolve("workflow.json");
                if (!Files.isRegularFile(manifestPath)) {
                    continue;
                }
                if (loadSingleManifest(manifestPath, ownerProfileId)) {
                    loaded++;
                }
            }
        } catch (IOException ex) {
            log.warn("Failed to scan workflows directory '{}': {}", workflowsDir, ex.getMessage());
        }
        log.info("Indexed {} workflow package(s) from '{}'.", loaded, workflowsDir);
        return loaded;
    }

    public boolean loadSingleManifest(Path manifestPath, String ownerProfileId) {
        try {
            String rawJson = Files.readString(manifestPath, StandardCharsets.UTF_8);
            WorkflowPackage pkg = objectMapper.readValue(rawJson, WorkflowPackage.class);
            List<String> validationErrors = validator.validatePackage(pkg);
            if (!validationErrors.isEmpty()) {
                log.warn(
                        "Rejected invalid workflow manifest '{}': {}",
                        manifestPath,
                        String.join("; ", validationErrors));
                return false;
            }
            String checksum = sha256Hex(rawJson);
            repository.upsert(
                    pkg,
                    ownerProfileId,
                    rawJson,
                    checksum,
                    manifestPath.toAbsolutePath().normalize().toString());
            return true;
        } catch (Exception ex) {
            log.warn("Failed to load workflow manifest '{}': {}", manifestPath, ex.getMessage());
            return false;
        }
    }

    private Optional<Path> resolveWorkflowsDirectory() {
        if (properties.directory() != null && !properties.directory().isBlank()) {
            Path explicit = Path.of(properties.directory().trim()).toAbsolutePath().normalize();
            return Files.isDirectory(explicit) ? Optional.of(explicit) : Optional.empty();
        }

        List<Path> candidates =
                List.of(
                        Path.of("workflows"),
                        Path.of("../../workflows"),
                        Path.of("../../../workflows"));
        for (Path candidate : candidates) {
            Path normalized = candidate.toAbsolutePath().normalize();
            if (Files.isDirectory(normalized)) {
                return Optional.of(normalized);
            }
        }
        return Optional.empty();
    }

    private static String sha256Hex(String content) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(content.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 algorithm unavailable.", ex);
        }
    }
}
