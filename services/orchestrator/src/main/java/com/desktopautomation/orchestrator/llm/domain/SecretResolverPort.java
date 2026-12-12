package com.desktopautomation.orchestrator.llm.domain;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Domain port for resolving sensitive API credentials stored in the OS keychain via the Rust native
 * layer. Implementations must never persist or log resolved secret values.
 */
public interface SecretResolverPort {

    Optional<String> resolveSecret(String secretRef);

    Map<String, Boolean> checkSecretStatuses(List<String> secretRefs);
}
