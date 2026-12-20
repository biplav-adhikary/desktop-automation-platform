use windows::core::BSTR;
use windows::Win32::System::Com::{
    CoCreateInstance, CoInitializeEx, CoUninitialize, CLSCTX_INPROC_SERVER, COINIT_MULTITHREADED,
};
use windows::Win32::UI::Accessibility::{
    CUIAutomation, IUIAutomation, IUIAutomationElement, IUIAutomationInvokePattern,
    IUIAutomationScrollPattern, IUIAutomationSelectionItemPattern, IUIAutomationTogglePattern,
    IUIAutomationTreeWalker, IUIAutomationValuePattern, ScrollAmount_LargeDecrement,
    ScrollAmount_LargeIncrement, ScrollAmount_NoAmount, ScrollAmount_SmallDecrement,
    ScrollAmount_SmallIncrement, UIA_InvokePatternId, UIA_ScrollPatternId,
    UIA_SelectionItemPatternId, UIA_TogglePatternId, UIA_ValuePatternId,
};

use crate::contract::{
    CapabilityError, CapabilityErrorCode, ElementFingerprint, ElementNode, ElementSelector,
    WindowBounds,
};
use crate::lock::generate_random_id;
use crate::platform::common::selector::node_matches_selector;
use crate::platform::common::windows_helpers::{
    is_windows_browser_exe, map_uia_control_type_to_ax_role,
};
use crate::platform::windows::windows::{hwnd_from_window_id, resolve_target_window};
use crate::platform::{InspectTreeOutcome, ResolvedElementMatch};
use crate::scope::{truncate_untrusted_text, validate_element_role_not_sensitive};

/// RAII COM MTA guard ensuring `IUIAutomation` stays local to the calling thread.
struct ComMtaGuard {
    should_uninit: bool,
}

impl ComMtaGuard {
    fn new() -> Self {
        // SAFETY: Initializes MTA COM on the current worker thread.
        let hr = unsafe { CoInitializeEx(None, COINIT_MULTITHREADED) };
        Self {
            should_uninit: hr.is_ok(),
        }
    }
}

impl Drop for ComMtaGuard {
    fn drop(&mut self) {
        if self.should_uninit {
            // SAFETY: Paired strictly with a successful `CoInitializeEx` on this thread.
            unsafe { CoUninitialize() };
        }
    }
}

fn create_uia() -> Result<(IUIAutomation, IUIAutomationTreeWalker), CapabilityError> {
    // SAFETY: Standard Win32 COM instantiation of `CUIAutomation`.
    let automation: IUIAutomation = unsafe {
        CoCreateInstance(&CUIAutomation, None, CLSCTX_INPROC_SERVER)
    }
    .map_err(|err| CapabilityError {
        code: CapabilityErrorCode::InternalError,
        message: format!("Failed to initialize Windows UI Automation: {err}"),
        retryable: false,
        recovery_hint: None,
    })?;
    let walker = unsafe { automation.ControlViewWalker() }.map_err(|err| CapabilityError {
        code: CapabilityErrorCode::InternalError,
        message: format!("Failed to obtain UIA ControlViewWalker: {err}"),
        retryable: false,
        recovery_hint: None,
    })?;
    Ok((automation, walker))
}

pub fn inspect_window(
    pid: Option<i32>,
    window_id: Option<u32>,
    max_depth: usize,
    max_nodes: usize,
    compact: bool,
) -> Result<InspectTreeOutcome, CapabilityError> {
    let _com = ComMtaGuard::new();
    let window = resolve_target_window(pid, window_id)?;
    let (automation, walker) = create_uia()?;
    let hwnd = hwnd_from_window_id(window.window_id);

    let mut outcome = run_inspect_once(
        &automation,
        &walker,
        hwnd,
        &window,
        max_depth,
        max_nodes,
        compact,
    )?;

    // Chromium/Edge/Firefox sometimes expose a minimal frame tree on first lazy UIA query.
    if outcome.total_nodes <= 3 && is_windows_browser_exe(window.bundle_id.as_deref()) {
        std::thread::sleep(std::time::Duration::from_millis(120));
        outcome = run_inspect_once(
            &automation,
            &walker,
            hwnd,
            &window,
            max_depth,
            max_nodes,
            compact,
        )?;
    }

    Ok(outcome)
}

fn run_inspect_once(
    automation: &IUIAutomation,
    walker: &IUIAutomationTreeWalker,
    hwnd: windows::Win32::Foundation::HWND,
    window: &crate::contract::WindowDescriptor,
    max_depth: usize,
    max_nodes: usize,
    compact: bool,
) -> Result<InspectTreeOutcome, CapabilityError> {
    let root_elem =
        unsafe { automation.ElementFromHandle(hwnd) }.map_err(|err| CapabilityError {
            code: CapabilityErrorCode::WindowNotFound,
            message: format!(
                "Failed to attach Windows UI Automation to window {}: {err}",
                window.window_id
            ),
            retryable: true,
            recovery_hint: None,
        })?;

    let mut count = 0usize;
    let mut truncated = false;
    let mut fingerprints = Vec::new();
    let mut path = Vec::new();

    let root = build_node_tree(
        walker,
        &root_elem,
        window.pid,
        Some(window.window_id),
        0,
        max_depth,
        max_nodes,
        compact,
        &mut count,
        &mut truncated,
        &mut path,
        &mut fingerprints,
    );

    Ok(InspectTreeOutcome {
        window: window.clone(),
        root,
        fingerprints,
        total_nodes: count,
        truncated,
    })
}

#[allow(clippy::too_many_arguments)]
fn build_node_tree(
    walker: &IUIAutomationTreeWalker,
    elem: &IUIAutomationElement,
    pid: i32,
    window_id: Option<u32>,
    depth: usize,
    max_depth: usize,
    max_nodes: usize,
    compact: bool,
    count: &mut usize,
    truncated: &mut bool,
    path: &mut Vec<usize>,
    fingerprints: &mut Vec<(String, ElementFingerprint)>,
) -> ElementNode {
    *count += 1;
    let mut node = element_to_node(elem, pid, window_id, false);
    let fingerprint = ElementFingerprint {
        pid,
        window_id,
        role: node.role.clone(),
        title: node.title.clone(),
        identifier: node.identifier.clone(),
        path_indices: path.clone(),
    };
    fingerprints.push((node.element_ref.clone(), fingerprint));

    if node.role == "AXSecureTextField" {
        return node;
    }

    if depth >= max_depth || *count >= max_nodes {
        if has_first_child(walker, elem) {
            node.truncated_children = true;
            *truncated = true;
        }
        return node;
    }

    let mut child_idx = 0usize;
    let mut maybe_child = unsafe { walker.GetFirstChildElement(elem) }.ok();
    while let Some(child) = maybe_child {
        if *count >= max_nodes {
            node.truncated_children = true;
            *truncated = true;
            break;
        }
        if compact && should_skip_compact_chrome(&child) {
            maybe_child = unsafe { walker.GetNextSiblingElement(&child) }.ok();
            child_idx += 1;
            continue;
        }
        path.push(child_idx);
        let child_node = build_node_tree(
            walker,
            &child,
            pid,
            window_id,
            depth + 1,
            max_depth,
            max_nodes,
            compact,
            count,
            truncated,
            path,
            fingerprints,
        );
        path.pop();
        node.children.push(child_node);
        maybe_child = unsafe { walker.GetNextSiblingElement(&child) }.ok();
        child_idx += 1;
    }

    node
}

fn should_skip_compact_chrome(elem: &IUIAutomationElement) -> bool {
    let ct = unsafe { elem.CurrentControlType() }
        .map(|c| c.0)
        .unwrap_or(0);
    // Skip MenuBar (50010), ScrollBar (50014), and completely offscreen empty noise.
    matches!(ct, 50010 | 50014)
}

fn has_first_child(walker: &IUIAutomationTreeWalker, elem: &IUIAutomationElement) -> bool {
    unsafe { walker.GetFirstChildElement(elem) }.is_ok()
}

pub fn find_elements(
    selector: &ElementSelector,
    max_nodes: usize,
) -> Result<Vec<ResolvedElementMatch>, CapabilityError> {
    let _com = ComMtaGuard::new();
    let window = resolve_target_window(selector.pid, selector.window_id)?;
    let (automation, walker) = create_uia()?;
    let hwnd = hwnd_from_window_id(window.window_id);
    let root_elem =
        unsafe { automation.ElementFromHandle(hwnd) }.map_err(|err| CapabilityError {
            code: CapabilityErrorCode::WindowNotFound,
            message: format!("Failed to inspect window {}: {err}", window.window_id),
            retryable: true,
            recovery_hint: None,
        })?;

    let mut visited = 0usize;
    let mut path = Vec::new();
    let mut matches = Vec::new();
    search_tree(
        &walker,
        &root_elem,
        window.pid,
        Some(window.window_id),
        selector,
        max_nodes,
        &mut visited,
        &mut path,
        &mut matches,
    );
    Ok(matches)
}

#[allow(clippy::too_many_arguments)]
fn search_tree(
    walker: &IUIAutomationTreeWalker,
    elem: &IUIAutomationElement,
    pid: i32,
    window_id: Option<u32>,
    selector: &ElementSelector,
    max_nodes: usize,
    visited: &mut usize,
    path: &mut Vec<usize>,
    matches: &mut Vec<ResolvedElementMatch>,
) {
    if *visited >= max_nodes {
        return;
    }
    *visited += 1;

    let node = element_to_node(elem, pid, window_id, false);
    if node_matches_selector(&node, selector) {
        let fingerprint = ElementFingerprint {
            pid,
            window_id,
            role: node.role.clone(),
            title: node.title.clone(),
            identifier: node.identifier.clone(),
            path_indices: path.clone(),
        };
        matches.push(ResolvedElementMatch { node, fingerprint });
    }

    let mut child_idx = 0usize;
    let mut maybe_child = unsafe { walker.GetFirstChildElement(elem) }.ok();
    while let Some(child) = maybe_child {
        if *visited >= max_nodes {
            break;
        }
        path.push(child_idx);
        search_tree(
            walker, &child, pid, window_id, selector, max_nodes, visited, path, matches,
        );
        path.pop();
        maybe_child = unsafe { walker.GetNextSiblingElement(&child) }.ok();
        child_idx += 1;
    }
}

pub fn ax_press(fingerprint: &ElementFingerprint) -> Result<ElementNode, CapabilityError> {
    let _com = ComMtaGuard::new();
    let elem = resolve_element_by_fingerprint(fingerprint)?;
    ensure_not_sensitive(&elem)?;

    if let Ok(invoke) =
        unsafe { elem.GetCurrentPatternAs::<IUIAutomationInvokePattern>(UIA_InvokePatternId) }
    {
        unsafe { invoke.Invoke() }
            .map_err(|err| action_err(&format!("UIA Invoke failed: {err}")))?;
    } else if let Ok(toggle) =
        unsafe { elem.GetCurrentPatternAs::<IUIAutomationTogglePattern>(UIA_TogglePatternId) }
    {
        unsafe { toggle.Toggle() }
            .map_err(|err| action_err(&format!("UIA Toggle failed: {err}")))?;
    } else {
        return Err(action_err("Element does not support UIA Invoke or Toggle."));
    }
    Ok(element_to_node(
        &elem,
        fingerprint.pid,
        fingerprint.window_id,
        false,
    ))
}

pub fn ax_set_value(
    fingerprint: &ElementFingerprint,
    value: &str,
) -> Result<ElementNode, CapabilityError> {
    let _com = ComMtaGuard::new();
    let elem = resolve_element_by_fingerprint(fingerprint)?;
    ensure_not_sensitive(&elem)?;

    let pattern =
        unsafe { elem.GetCurrentPatternAs::<IUIAutomationValuePattern>(UIA_ValuePatternId) }
            .map_err(|_| action_err("Element does not support UIA ValuePattern."))?;
    let bstr = BSTR::from(value);
    unsafe { pattern.SetValue(&bstr) }
        .map_err(|err| action_err(&format!("UIA SetValue failed: {err}")))?;
    Ok(element_to_node(
        &elem,
        fingerprint.pid,
        fingerprint.window_id,
        false,
    ))
}

pub fn ax_select(
    fingerprint: &ElementFingerprint,
    _option: Option<&str>,
) -> Result<ElementNode, CapabilityError> {
    let _com = ComMtaGuard::new();
    let elem = resolve_element_by_fingerprint(fingerprint)?;
    ensure_not_sensitive(&elem)?;

    if let Ok(sel) = unsafe {
        elem.GetCurrentPatternAs::<IUIAutomationSelectionItemPattern>(UIA_SelectionItemPatternId)
    } {
        unsafe { sel.Select() }.map_err(|err| action_err(&format!("UIA Select failed: {err}")))?;
    } else if let Ok(invoke) =
        unsafe { elem.GetCurrentPatternAs::<IUIAutomationInvokePattern>(UIA_InvokePatternId) }
    {
        unsafe { invoke.Invoke() }
            .map_err(|err| action_err(&format!("UIA Invoke fallback failed: {err}")))?;
    } else {
        return Err(action_err(
            "Element does not support UIA SelectionItemPattern.",
        ));
    }
    Ok(element_to_node(
        &elem,
        fingerprint.pid,
        fingerprint.window_id,
        false,
    ))
}

pub fn ax_scroll(
    fingerprint: &ElementFingerprint,
    delta_x: i32,
    delta_y: i32,
) -> Result<ElementNode, CapabilityError> {
    let _com = ComMtaGuard::new();
    let elem = resolve_element_by_fingerprint(fingerprint)?;
    ensure_not_sensitive(&elem)?;

    let pattern =
        unsafe { elem.GetCurrentPatternAs::<IUIAutomationScrollPattern>(UIA_ScrollPatternId) }
            .map_err(|_| action_err("Element does not support UIA ScrollPattern."))?;

    let horiz = match delta_x {
        d if d > 200 => ScrollAmount_LargeIncrement,
        d if d > 0 => ScrollAmount_SmallIncrement,
        d if d < -200 => ScrollAmount_LargeDecrement,
        d if d < 0 => ScrollAmount_SmallDecrement,
        _ => ScrollAmount_NoAmount,
    };
    let vert = match delta_y {
        d if d > 200 => ScrollAmount_LargeIncrement,
        d if d > 0 => ScrollAmount_SmallIncrement,
        d if d < -200 => ScrollAmount_LargeDecrement,
        d if d < 0 => ScrollAmount_SmallDecrement,
        _ => ScrollAmount_NoAmount,
    };
    unsafe { pattern.Scroll(horiz, vert) }
        .map_err(|err| action_err(&format!("UIA Scroll failed: {err}")))?;
    Ok(element_to_node(
        &elem,
        fingerprint.pid,
        fingerprint.window_id,
        false,
    ))
}

fn resolve_element_by_fingerprint(
    fingerprint: &ElementFingerprint,
) -> Result<IUIAutomationElement, CapabilityError> {
    let window = resolve_target_window(Some(fingerprint.pid), fingerprint.window_id)?;
    let (automation, walker) = create_uia()?;
    let hwnd = hwnd_from_window_id(window.window_id);
    let mut current =
        unsafe { automation.ElementFromHandle(hwnd) }.map_err(|err| CapabilityError {
            code: CapabilityErrorCode::ElementNotFound,
            message: format!("Target window root could not be resolved: {err}"),
            retryable: true,
            recovery_hint: None,
        })?;

    for &idx in &fingerprint.path_indices {
        let mut cursor =
            unsafe { walker.GetFirstChildElement(&current) }.map_err(|_| CapabilityError {
                code: CapabilityErrorCode::ElementNotFound,
                message: "Element path is no longer valid (window UI changed).".to_string(),
                retryable: true,
                recovery_hint: None,
            })?;
        for _ in 0..idx {
            cursor =
                unsafe { walker.GetNextSiblingElement(&cursor) }.map_err(|_| CapabilityError {
                    code: CapabilityErrorCode::ElementNotFound,
                    message: "Element sibling index is no longer valid.".to_string(),
                    retryable: true,
                    recovery_hint: None,
                })?;
        }
        current = cursor;
    }

    Ok(current)
}

fn ensure_not_sensitive(elem: &IUIAutomationElement) -> Result<(), CapabilityError> {
    let is_password = unsafe { elem.CurrentIsPassword() }
        .map(|b| b.as_bool())
        .unwrap_or(false);
    let ct = unsafe { elem.CurrentControlType() }
        .map(|c| c.0)
        .unwrap_or(0);
    let aria_role = unsafe { elem.CurrentAriaRole() }
        .ok()
        .map(|b| b.to_string());
    let role = map_uia_control_type_to_ax_role(ct, aria_role.as_deref(), is_password);
    validate_element_role_not_sensitive(role)
}

fn element_to_node(
    elem: &IUIAutomationElement,
    pid: i32,
    window_id: Option<u32>,
    truncated_children: bool,
) -> ElementNode {
    let is_password = unsafe { elem.CurrentIsPassword() }
        .map(|b| b.as_bool())
        .unwrap_or(false);
    let ct = unsafe { elem.CurrentControlType() }
        .map(|c| c.0)
        .unwrap_or(0);
    let aria_role = unsafe { elem.CurrentAriaRole() }
        .ok()
        .map(|b| b.to_string());
    let role = map_uia_control_type_to_ax_role(ct, aria_role.as_deref(), is_password).to_string();

    let title = unsafe { elem.CurrentName() }
        .ok()
        .map(|b| b.to_string())
        .filter(|s| !s.trim().is_empty());
    let identifier = unsafe { elem.CurrentAutomationId() }
        .ok()
        .map(|b| b.to_string())
        .filter(|s| !s.trim().is_empty());

    // Defense-in-depth: never read or emit values from password fields.
    let value = if is_password {
        None
    } else {
        unsafe { elem.GetCurrentPatternAs::<IUIAutomationValuePattern>(UIA_ValuePatternId) }
            .ok()
            .and_then(|pat| unsafe { pat.CurrentValue() }.ok())
            .map(|b| b.to_string())
            .filter(|s| !s.trim().is_empty())
    };

    let enabled = unsafe { elem.CurrentIsEnabled() }
        .map(|b| b.as_bool())
        .unwrap_or(true);
    let focused = unsafe { elem.CurrentHasKeyboardFocus() }
        .map(|b| b.as_bool())
        .unwrap_or(false);
    let bounds = unsafe { elem.CurrentBoundingRectangle() }
        .ok()
        .map(|r| WindowBounds {
            x: r.left as f64,
            y: r.top as f64,
            width: (r.right - r.left).max(0) as f64,
            height: (r.bottom - r.top).max(0) as f64,
        });

    let mut actions = Vec::new();
    if unsafe { elem.GetCurrentPatternAs::<IUIAutomationInvokePattern>(UIA_InvokePatternId) }
        .is_ok()
    {
        actions.push("AXPress".to_string());
    }
    if unsafe { elem.GetCurrentPatternAs::<IUIAutomationValuePattern>(UIA_ValuePatternId) }.is_ok()
    {
        actions.push("AXSetValue".to_string());
    }
    if unsafe {
        elem.GetCurrentPatternAs::<IUIAutomationSelectionItemPattern>(UIA_SelectionItemPatternId)
    }
    .is_ok()
    {
        actions.push("AXSelect".to_string());
    }

    ElementNode {
        element_ref: generate_random_id("el").unwrap_or_else(|_| "el_fallback".to_string()),
        pid,
        window_id,
        role,
        subrole: aria_role.filter(|s| !s.trim().is_empty()),
        title: truncate_untrusted_text(title),
        label: None,
        identifier,
        value: truncate_untrusted_text(value),
        enabled,
        focused,
        bounds,
        actions,
        truncated_children,
        children: vec![],
    }
}

fn action_err(message: &str) -> CapabilityError {
    CapabilityError {
        code: CapabilityErrorCode::ActionNotSupported,
        message: message.to_string(),
        retryable: false,
        recovery_hint: None,
    }
}
