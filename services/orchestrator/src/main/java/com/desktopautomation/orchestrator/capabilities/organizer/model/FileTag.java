package com.desktopautomation.orchestrator.capabilities.organizer.model;

/** Scored signal tag extracted from deterministic heuristics or AI classifiers. */
public record FileTag(String tag, String source, double confidence, String detail) {}
