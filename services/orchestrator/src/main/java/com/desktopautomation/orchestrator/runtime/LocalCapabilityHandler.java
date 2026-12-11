package com.desktopautomation.orchestrator.runtime;

import com.desktopautomation.orchestrator.nativeclient.CapabilityDescriptor;
import java.util.Map;

/**
 * In-process deterministic compute or runtime capability handler registered alongside Rust native
 * capabilities. Enables pure business planners ({@code compute.*}) and batch runtime executors
 * ({@code runtime.*}) to participate in {@link WorkflowRuntimeService} with full policy gates.
 */
public interface LocalCapabilityHandler {

    CapabilityDescriptor descriptor();

    Map<String, Object> execute(LocalCapabilityContext context, Map<String, Object> arguments);
}
