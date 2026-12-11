package com.desktopautomation.orchestrator.nativeclient;

/** Metadata describing a capability exposed by the Rust native execution layer. */
public record CapabilityDescriptor(
        String id,
        ExecutionStrategy strategy,
        boolean requiresControlLock,
        EffectClass effectClass,
        String description) {}
