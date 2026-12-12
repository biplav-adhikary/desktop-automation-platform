package com.desktopautomation.orchestrator.llm.api;

/** Request payload to test connectivity against a configured provider and model. */
public record TestModelConnectionRequest(String providerId, String modelId, String baseUrl) {}
