package com.desktopautomation.orchestrator.platform.web;

import java.time.Instant;

/** Consistent error payload returned for rejected or unhandled API requests. */
public record ApiErrorResponse(String code, String message, Instant timestamp) {}
