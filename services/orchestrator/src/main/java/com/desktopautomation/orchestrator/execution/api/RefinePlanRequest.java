package com.desktopautomation.orchestrator.execution.api;

/** Request payload for {@code POST /api/v1/executions/{id}/plan/refine}. */
public record RefinePlanRequest(String instruction) {}
