package com.desktopautomation.orchestrator.capabilities.aiorganizer.model;

/**
 * Outcome of running {@code SensitiveContentRedactor} locally on a single file before sending
 * metadata to an LLM provider.
 */
public record RedactionResult(
        boolean redacted,
        String category,
        String reason,
        String surrogateFileName,
        String safeExcerptForAi) {}
