package com.desktopautomation.orchestrator.workflow.model;

/** Safe declarative post-step verification assertion for {@link StepType#VERIFY} steps. */
public record VerifyAssertion(String path, String operator, Object expected) {}
