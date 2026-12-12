package com.desktopautomation.orchestrator.execution.domain;

import com.desktopautomation.orchestrator.platform.nativeclient.CapabilityDescriptor;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;

/** Registry of all in-process Spring-managed {@link LocalCapabilityHandler} beans. */
@Component
public class LocalCapabilityRegistry {

    private final Map<String, LocalCapabilityHandler> handlersById;

    public LocalCapabilityRegistry(List<LocalCapabilityHandler> handlers) {
        Map<String, LocalCapabilityHandler> map = new LinkedHashMap<>();
        if (handlers != null) {
            for (LocalCapabilityHandler handler : handlers) {
                map.put(handler.descriptor().id(), handler);
            }
        }
        this.handlersById = Map.copyOf(map);
    }

    public Optional<LocalCapabilityHandler> find(String capabilityId) {
        return Optional.ofNullable(handlersById.get(capabilityId));
    }

    public List<CapabilityDescriptor> listDescriptors() {
        return handlersById.values().stream().map(LocalCapabilityHandler::descriptor).toList();
    }
}
