use crate::contract::{CapabilityDescriptor, EffectClass, ExecutionStrategy};

/// Returns the static catalog of capabilities exposed by the native execution layer.
///
/// The Java orchestrator queries this catalog at startup/diagnostics to discover supported
/// capabilities, their execution strategy, and whether an exclusive control lock is required.
pub fn capability_catalog() -> Vec<CapabilityDescriptor> {
    vec![
        // --- Read-only OS & UI observation ---
        descriptor(
            "native.permissions.status@1",
            ExecutionStrategy::Observation,
            false,
            EffectClass::Read,
            "Check desktop OS Accessibility and Screen Recording permissions.",
        ),
        descriptor(
            "native.app.list@1",
            ExecutionStrategy::Observation,
            false,
            EffectClass::Read,
            "List running user desktop applications.",
        ),
        descriptor(
            "native.window.list@1",
            ExecutionStrategy::Observation,
            false,
            EffectClass::Read,
            "List visible on-screen application windows.",
        ),
        descriptor(
            "native.window.focused@1",
            ExecutionStrategy::Observation,
            false,
            EffectClass::Read,
            "Inspect the currently focused window.",
        ),
        descriptor(
            "native.screen.capture@1",
            ExecutionStrategy::Observation,
            false,
            EffectClass::Read,
            "Capture a bounded screenshot of a window, region, or display without acquiring control lock.",
        ),
        descriptor(
            "native.control_lock.status@1",
            ExecutionStrategy::Observation,
            false,
            EffectClass::Read,
            "Check current exclusive desktop control lock state.",
        ),
        // --- Accessibility-based execution ---
        descriptor(
            "native.window.focus@1",
            ExecutionStrategy::Accessibility,
            false,
            EffectClass::Act,
            "Bring a permitted target window to the foreground.",
        ),
        descriptor(
            "native.ax.inspect@1",
            ExecutionStrategy::Accessibility,
            false,
            EffectClass::Read,
            "Inspect a bounded accessibility element tree for a target window.",
        ),
        descriptor(
            "native.ax.find@1",
            ExecutionStrategy::Accessibility,
            false,
            EffectClass::Read,
            "Find accessible elements matching a semantic selector.",
        ),
        descriptor(
            "native.ax.press@1",
            ExecutionStrategy::Accessibility,
            false,
            EffectClass::Act,
            "Invoke AXPress on a target accessible control.",
        ),
        descriptor(
            "native.ax.set_value@1",
            ExecutionStrategy::Accessibility,
            false,
            EffectClass::Write,
            "Set text value on an editable accessible control and verify readback.",
        ),
        descriptor(
            "native.ax.select@1",
            ExecutionStrategy::Accessibility,
            false,
            EffectClass::Act,
            "Select an accessible option, tab, or menu control.",
        ),
        descriptor(
            "native.ax.scroll@1",
            ExecutionStrategy::Accessibility,
            false,
            EffectClass::Act,
            "Scroll an accessible container.",
        ),
        // --- Visual / interactive execution (requires exclusive control lock) ---
        descriptor(
            "native.control_lock.acquire@1",
            ExecutionStrategy::Visual,
            false,
            EffectClass::Control,
            "Acquire exclusive desktop control lease for visual/interactive execution.",
        ),
        descriptor(
            "native.control_lock.heartbeat@1",
            ExecutionStrategy::Visual,
            true,
            EffectClass::Control,
            "Renew an active exclusive desktop control lease.",
        ),
        descriptor(
            "native.control_lock.release@1",
            ExecutionStrategy::Visual,
            true,
            EffectClass::Control,
            "Release an active exclusive desktop control lease.",
        ),
        descriptor(
            "native.input.click@1",
            ExecutionStrategy::Visual,
            true,
            EffectClass::Act,
            "Send mouse click events under an active exclusive control lease.",
        ),
        descriptor(
            "native.input.type@1",
            ExecutionStrategy::Visual,
            true,
            EffectClass::Write,
            "Type text via synthetic keyboard events under an active exclusive control lease.",
        ),
        descriptor(
            "native.input.hotkey@1",
            ExecutionStrategy::Visual,
            true,
            EffectClass::Act,
            "Send a bounded keyboard shortcut under an active exclusive control lease.",
        ),
        descriptor(
            "native.input.scroll@1",
            ExecutionStrategy::Visual,
            true,
            EffectClass::Act,
            "Send mouse wheel scroll events under an active exclusive control lease.",
        ),
        // --- Headless / background OS capabilities ---
        descriptor(
            "native.fs.list@1",
            ExecutionStrategy::Headless,
            false,
            EffectClass::Read,
            "List directory entries within user-approved canonical paths.",
        ),
        descriptor(
            "native.fs.read_meta@1",
            ExecutionStrategy::Headless,
            false,
            EffectClass::Read,
            "Read file metadata within user-approved canonical paths.",
        ),
        descriptor(
            "native.fs.move@1",
            ExecutionStrategy::Headless,
            false,
            EffectClass::Write,
            "Move or rename a file within user-approved canonical paths.",
        ),
        descriptor(
            "native.fs.scan@1",
            ExecutionStrategy::Headless,
            false,
            EffectClass::Read,
            "Bounded scan of directory entries with symlink safety and active-download detection.",
        ),
        descriptor(
            "native.fs.inspect@1",
            ExecutionStrategy::Headless,
            false,
            EffectClass::Read,
            "Inspect magic bytes, bounded local text headers, and macOS provenance attributes.",
        ),
        descriptor(
            "native.fs.hash@1",
            ExecutionStrategy::Headless,
            false,
            EffectClass::Read,
            "Compute bounded streaming SHA-256 digests for duplicate candidate files.",
        ),
        descriptor(
            "native.fs.mkdir@1",
            ExecutionStrategy::Headless,
            false,
            EffectClass::Write,
            "Idempotently create a directory within user-approved canonical paths.",
        ),
        descriptor(
            "native.fs.rmdir_if_empty@1",
            ExecutionStrategy::Headless,
            false,
            EffectClass::Write,
            "Safely remove a directory created during execution only if it is now empty.",
        ),
        descriptor(
            "native.fs.extract_text@1",
            ExecutionStrategy::Headless,
            false,
            EffectClass::Read,
            "Extract bounded plain text from documents (text, PDF, Office) and images (local OCR) within approved paths.",
        ),
    ]
}

/// Maps a capability ID to its declared execution strategy.
pub fn strategy_for_capability(id: &str) -> ExecutionStrategy {
    if id.starts_with("native.fs.") {
        ExecutionStrategy::Headless
    } else if id.starts_with("native.ax.") || id == "native.window.focus@1" {
        ExecutionStrategy::Accessibility
    } else if id.starts_with("native.input.")
        || (id.starts_with("native.control_lock.") && id != "native.control_lock.status@1")
    {
        ExecutionStrategy::Visual
    } else {
        ExecutionStrategy::Observation
    }
}

fn descriptor(
    id: &str,
    strategy: ExecutionStrategy,
    requires_control_lock: bool,
    effect_class: EffectClass,
    description: &str,
) -> CapabilityDescriptor {
    CapabilityDescriptor {
        id: id.to_string(),
        strategy,
        requires_control_lock,
        effect_class,
        description: description.to_string(),
    }
}
