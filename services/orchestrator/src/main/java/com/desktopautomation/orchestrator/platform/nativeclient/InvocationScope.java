package com.desktopautomation.orchestrator.platform.nativeclient;

import java.util.List;

/** Explicit resource scope enforced at both orchestration and native execution layers. */
public record InvocationScope(List<String> allowedAppBundleIds, List<String> allowedPaths) {

    public InvocationScope {
        allowedAppBundleIds =
                allowedAppBundleIds == null ? List.of() : List.copyOf(allowedAppBundleIds);
        allowedPaths = allowedPaths == null ? List.of() : List.copyOf(allowedPaths);
    }

    public static InvocationScope empty() {
        return new InvocationScope(List.of(), List.of());
    }
}
