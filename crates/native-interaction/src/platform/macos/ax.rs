use std::ffi::c_void;

use core_foundation::array::{CFArray, CFArrayRef};
use core_foundation::base::{CFRelease, CFRetain, CFType, CFTypeRef, TCFType};
use core_foundation::boolean::CFBoolean;
use core_foundation::number::CFNumber;
use core_foundation::string::{CFString, CFStringRef};
use core_graphics::geometry::{CGPoint, CGSize};

use crate::contract::{
    CapabilityError, CapabilityErrorCode, ElementFingerprint, ElementNode, ElementSelector,
    WindowBounds,
};
use crate::lock::generate_random_id;
use crate::platform::common::selector::node_matches_selector;
use crate::platform::macos::permissions::ensure_accessibility_granted;
use crate::platform::macos::windows::resolve_target_window;
use crate::platform::{InspectTreeOutcome, ResolvedElementMatch};
use crate::scope::{truncate_untrusted_text, validate_element_role_not_sensitive};

type AXUIElementRef = *mut c_void;
type AXValueRef = *const c_void;
type AXError = i32;

const K_AX_ERROR_SUCCESS: AXError = 0;
const K_AX_VALUE_TYPE_CG_POINT: u32 = 1;
const K_AX_VALUE_TYPE_CG_SIZE: u32 = 2;

#[link(name = "ApplicationServices", kind = "framework")]
extern "C" {
    fn AXUIElementCreateApplication(pid: i32) -> AXUIElementRef;
    fn AXUIElementCopyAttributeValue(
        element: AXUIElementRef,
        attribute: CFStringRef,
        value: *mut CFTypeRef,
    ) -> AXError;
    fn AXUIElementSetAttributeValue(
        element: AXUIElementRef,
        attribute: CFStringRef,
        value: CFTypeRef,
    ) -> AXError;
    fn AXUIElementCopyActionNames(element: AXUIElementRef, names: *mut CFArrayRef) -> AXError;
    fn AXUIElementPerformAction(element: AXUIElementRef, action: CFStringRef) -> AXError;
    fn AXValueGetValue(value: AXValueRef, value_type: u32, value_ptr: *mut c_void) -> bool;
}

/// RAII wrapper for an owned `AXUIElementRef` ensuring `CFRelease` on drop.
struct AxElement {
    raw: AXUIElementRef,
}

impl AxElement {
    unsafe fn from_create(raw: AXUIElementRef) -> Option<Self> {
        if raw.is_null() {
            None
        } else {
            Some(Self { raw })
        }
    }

    unsafe fn from_borrowed(raw: AXUIElementRef) -> Option<Self> {
        if raw.is_null() {
            None
        } else {
            CFRetain(raw as CFTypeRef);
            Some(Self { raw })
        }
    }

    fn as_ptr(&self) -> AXUIElementRef {
        self.raw
    }

    fn copy_attr(&self, name: &str) -> Option<CFType> {
        let key = CFString::new(name);
        let mut out: CFTypeRef = std::ptr::null();
        // SAFETY: `self.raw` and `key` are valid Core Foundation objects.
        let err =
            unsafe { AXUIElementCopyAttributeValue(self.raw, key.as_concrete_TypeRef(), &mut out) };
        if err == K_AX_ERROR_SUCCESS && !out.is_null() {
            // SAFETY: AXUIElementCopyAttributeValue follows the Create Rule.
            Some(unsafe { CFType::wrap_under_create_rule(out) })
        } else {
            None
        }
    }

    fn string_attr(&self, name: &str) -> Option<String> {
        let cf = self.copy_attr(name)?;
        if let Some(s) = cf.downcast::<CFString>() {
            return Some(s.to_string());
        }
        if let Some(n) = cf.downcast::<CFNumber>() {
            return n.to_i64().map(|v| v.to_string());
        }
        if let Some(b) = cf.downcast::<CFBoolean>() {
            return Some(bool::from(b).to_string());
        }
        None
    }

    fn bool_attr(&self, name: &str) -> Option<bool> {
        let cf = self.copy_attr(name)?;
        cf.downcast::<CFBoolean>().map(bool::from)
    }

    fn bounds(&self) -> Option<WindowBounds> {
        let pos_cf = self.copy_attr("AXPosition")?;
        let size_cf = self.copy_attr("AXSize")?;
        let mut pt = CGPoint::default();
        let mut sz = CGSize::default();
        // SAFETY: `pos_cf` and `size_cf` are AXValueRefs; stack structs match CGPoint/CGSize layouts.
        let ok_pt = unsafe {
            AXValueGetValue(
                pos_cf.as_CFTypeRef(),
                K_AX_VALUE_TYPE_CG_POINT,
                (&mut pt as *mut CGPoint).cast::<c_void>(),
            )
        };
        let ok_sz = unsafe {
            AXValueGetValue(
                size_cf.as_CFTypeRef(),
                K_AX_VALUE_TYPE_CG_SIZE,
                (&mut sz as *mut CGSize).cast::<c_void>(),
            )
        };
        if ok_pt && ok_sz {
            Some(WindowBounds {
                x: pt.x,
                y: pt.y,
                width: sz.width,
                height: sz.height,
            })
        } else {
            None
        }
    }

    fn action_names(&self) -> Vec<String> {
        let mut arr_ref: CFArrayRef = std::ptr::null();
        // SAFETY: `self.raw` is a valid AXUIElementRef.
        let err = unsafe { AXUIElementCopyActionNames(self.raw, &mut arr_ref) };
        if err != K_AX_ERROR_SUCCESS || arr_ref.is_null() {
            return vec![];
        }
        // SAFETY: `arr_ref` follows the Create Rule.
        let arr: CFArray<CFString> = unsafe { CFArray::wrap_under_create_rule(arr_ref) };
        arr.iter().map(|s| s.to_string()).collect()
    }

    fn children(&self) -> Vec<AxElement> {
        let Some(cf) = self.copy_attr("AXChildren") else {
            return vec![];
        };
        let Some(arr) = cf.downcast::<CFArray<*const c_void>>() else {
            return vec![];
        };
        let mut out = Vec::with_capacity(arr.len() as usize);
        for raw in arr.iter() {
            let elem_ptr = *raw as AXUIElementRef;
            // SAFETY: Elements in AXChildren CFArray are valid AXUIElementRefs borrowed from the array.
            if let Some(child) = unsafe { AxElement::from_borrowed(elem_ptr) } {
                out.push(child);
            }
        }
        out
    }

    fn to_node(&self, pid: i32, window_id: Option<u32>, truncated_children: bool) -> ElementNode {
        let role = self
            .string_attr("AXRole")
            .unwrap_or_else(|| "AXUnknown".to_string());
        let is_secure = role.eq_ignore_ascii_case("AXSecureTextField");

        let value = if is_secure {
            None
        } else {
            truncate_untrusted_text(self.string_attr("AXValue"))
        };

        let element_ref = generate_random_id("el").unwrap_or_else(|_| "el_fallback".to_string());

        ElementNode {
            element_ref,
            pid,
            window_id,
            role,
            subrole: self.string_attr("AXSubrole"),
            title: truncate_untrusted_text(self.string_attr("AXTitle")),
            label: truncate_untrusted_text(self.string_attr("AXDescription")),
            identifier: self.string_attr("AXIdentifier"),
            value,
            enabled: self.bool_attr("AXEnabled").unwrap_or(true),
            focused: self.bool_attr("AXFocused").unwrap_or(false),
            bounds: self.bounds(),
            actions: self.action_names(),
            truncated_children,
            children: vec![],
        }
    }
}

impl Drop for AxElement {
    fn drop(&mut self) {
        if !self.raw.is_null() {
            // SAFETY: `self.raw` is owned/retained by this AxElement instance.
            unsafe { CFRelease(self.raw as CFTypeRef) };
        }
    }
}

const CHROMIUM_BROWSER_BUNDLE_IDS: &[&str] = &[
    "com.google.Chrome",
    "com.google.Chrome.beta",
    "com.google.Chrome.canary",
    "company.thebrowser.Browser",
    "com.brave.Browser",
    "com.microsoft.edgemac",
    "org.chromium.Chromium",
    "com.operasoftware.Opera",
    "com.vivaldi.Vivaldi",
];

fn is_chromium_browser(bundle_id: Option<&str>) -> bool {
    bundle_id.is_some_and(|id| {
        CHROMIUM_BROWSER_BUNDLE_IDS
            .iter()
            .any(|candidate| candidate.eq_ignore_ascii_case(id.trim()))
    })
}

fn enable_enhanced_ui_if_needed(app_elem: &AxElement, bundle_id: Option<&str>) {
    if !is_chromium_browser(bundle_id) {
        return;
    }
    let attr = CFString::new("AXEnhancedUserInterface");
    let already_enabled = app_elem
        .bool_attr("AXEnhancedUserInterface")
        .unwrap_or(false);
    if already_enabled {
        return;
    }
    let cf_true = CFBoolean::true_value();
    // Best-effort hint so Chromium/Electron browsers expose AXWebArea semantic content.
    // SAFETY: `app_elem.as_ptr()`, `attr`, and `cf_true` are valid Core Foundation objects.
    let _ = unsafe {
        AXUIElementSetAttributeValue(
            app_elem.as_ptr(),
            attr.as_concrete_TypeRef(),
            cf_true.as_CFTypeRef(),
        )
    };
}

pub fn inspect_window(
    pid: Option<i32>,
    window_id: Option<u32>,
    max_depth: usize,
    max_nodes: usize,
    compact: bool,
) -> Result<InspectTreeOutcome, CapabilityError> {
    ensure_accessibility_granted()?;
    let window = resolve_target_window(pid, window_id)?;
    let root_ax = resolve_ax_window_root(
        window.pid,
        &window.title,
        Some(window.bounds),
        window.bundle_id.as_deref(),
    )?;

    let mut count = 0usize;
    let mut truncated = false;
    let mut fingerprints = Vec::new();
    let mut path = Vec::new();

    let mut roots = build_node_tree(
        &root_ax,
        window.pid,
        Some(window.window_id),
        0,
        0,
        max_depth,
        max_nodes,
        compact,
        &mut count,
        &mut truncated,
        &mut path,
        &mut fingerprints,
    );

    let root = if roots.len() == 1 {
        roots.remove(0)
    } else {
        ElementNode {
            element_ref: generate_random_id("el").unwrap_or_else(|_| "el_root".to_string()),
            pid: window.pid,
            window_id: Some(window.window_id),
            role: "AXWindow".to_string(),
            subrole: None,
            title: Some(window.title.clone()),
            label: None,
            identifier: None,
            value: None,
            enabled: true,
            focused: window.is_focused,
            bounds: Some(window.bounds),
            actions: vec![],
            truncated_children: truncated,
            children: roots,
        }
    };

    Ok(InspectTreeOutcome {
        window,
        root,
        fingerprints,
        total_nodes: count,
        truncated,
    })
}

pub fn find_elements(
    selector: &ElementSelector,
    max_nodes: usize,
) -> Result<Vec<ResolvedElementMatch>, CapabilityError> {
    ensure_accessibility_granted()?;
    let window = resolve_target_window(selector.pid, selector.window_id)?;
    let root_ax = resolve_ax_window_root(
        window.pid,
        &window.title,
        Some(window.bounds),
        window.bundle_id.as_deref(),
    )?;

    let mut visited = 0usize;
    let mut path = Vec::new();
    let mut matches = Vec::new();

    search_tree(
        &root_ax,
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

pub fn ax_press(fingerprint: &ElementFingerprint) -> Result<ElementNode, CapabilityError> {
    ensure_accessibility_granted()?;
    let elem = resolve_element_by_fingerprint(fingerprint)?;
    let role = elem.string_attr("AXRole").unwrap_or_default();
    validate_element_role_not_sensitive(&role)?;

    let action = CFString::new("AXPress");
    // SAFETY: `elem` is a valid owned AXUIElementRef.
    let err = unsafe { AXUIElementPerformAction(elem.as_ptr(), action.as_concrete_TypeRef()) };
    if err != K_AX_ERROR_SUCCESS {
        return Err(CapabilityError {
            code: CapabilityErrorCode::ActionNotSupported,
            message: format!("AXPress failed with AXError {err}."),
            retryable: false,
            recovery_hint: None,
        });
    }
    Ok(elem.to_node(fingerprint.pid, fingerprint.window_id, false))
}

pub fn ax_set_value(
    fingerprint: &ElementFingerprint,
    value: &str,
) -> Result<ElementNode, CapabilityError> {
    ensure_accessibility_granted()?;
    let elem = resolve_element_by_fingerprint(fingerprint)?;
    let role = elem.string_attr("AXRole").unwrap_or_default();
    validate_element_role_not_sensitive(&role)?;

    let attr = CFString::new("AXValue");
    let cf_val = CFString::new(value);
    // SAFETY: `elem`, `attr`, and `cf_val` are valid Core Foundation instances.
    let err = unsafe {
        AXUIElementSetAttributeValue(
            elem.as_ptr(),
            attr.as_concrete_TypeRef(),
            cf_val.as_CFTypeRef(),
        )
    };
    if err != K_AX_ERROR_SUCCESS {
        return Err(CapabilityError {
            code: CapabilityErrorCode::ActionNotSupported,
            message: format!("AXSetValue failed with AXError {err}."),
            retryable: false,
            recovery_hint: None,
        });
    }
    Ok(elem.to_node(fingerprint.pid, fingerprint.window_id, false))
}

pub fn ax_select(
    fingerprint: &ElementFingerprint,
    _option: Option<&str>,
) -> Result<ElementNode, CapabilityError> {
    ensure_accessibility_granted()?;
    let elem = resolve_element_by_fingerprint(fingerprint)?;
    let role = elem.string_attr("AXRole").unwrap_or_default();
    validate_element_role_not_sensitive(&role)?;

    let attr = CFString::new("AXSelected");
    let cf_true = CFBoolean::true_value();
    // SAFETY: `elem` and `cf_true` are valid Core Foundation objects.
    let err = unsafe {
        AXUIElementSetAttributeValue(
            elem.as_ptr(),
            attr.as_concrete_TypeRef(),
            cf_true.as_CFTypeRef(),
        )
    };
    if err != K_AX_ERROR_SUCCESS {
        // Fallback to AXPress for controls like tabs/menu items.
        let action = CFString::new("AXPress");
        let press_err =
            unsafe { AXUIElementPerformAction(elem.as_ptr(), action.as_concrete_TypeRef()) };
        if press_err != K_AX_ERROR_SUCCESS {
            return Err(CapabilityError {
                code: CapabilityErrorCode::ActionNotSupported,
                message: format!("Selection failed with AXError {err} / {press_err}."),
                retryable: false,
                recovery_hint: None,
            });
        }
    }
    Ok(elem.to_node(fingerprint.pid, fingerprint.window_id, false))
}

pub fn ax_scroll(
    fingerprint: &ElementFingerprint,
    _delta_x: i32,
    delta_y: i32,
) -> Result<ElementNode, CapabilityError> {
    ensure_accessibility_granted()?;
    let elem = resolve_element_by_fingerprint(fingerprint)?;
    let role = elem.string_attr("AXRole").unwrap_or_default();
    validate_element_role_not_sensitive(&role)?;

    let action_name = if delta_y < 0 {
        "AXScrollUpByPage"
    } else {
        "AXScrollDownByPage"
    };
    let action = CFString::new(action_name);
    let err = unsafe { AXUIElementPerformAction(elem.as_ptr(), action.as_concrete_TypeRef()) };
    if err != K_AX_ERROR_SUCCESS {
        return Err(CapabilityError {
            code: CapabilityErrorCode::ActionNotSupported,
            message: format!("AX scroll action '{action_name}' failed with AXError {err}."),
            retryable: false,
            recovery_hint: None,
        });
    }
    Ok(elem.to_node(fingerprint.pid, fingerprint.window_id, false))
}

fn bounds_match(a: WindowBounds, b: WindowBounds) -> bool {
    const TOLERANCE: f64 = 24.0;
    (a.x - b.x).abs() <= TOLERANCE
        && (a.y - b.y).abs() <= TOLERANCE
        && (a.width - b.width).abs() <= TOLERANCE
        && (a.height - b.height).abs() <= TOLERANCE
}

fn resolve_ax_window_root(
    pid: i32,
    window_title: &str,
    expected_bounds: Option<WindowBounds>,
    bundle_id: Option<&str>,
) -> Result<AxElement, CapabilityError> {
    // SAFETY: AXUIElementCreateApplication returns an owned AXUIElementRef for `pid`.
    let app_elem = unsafe { AxElement::from_create(AXUIElementCreateApplication(pid)) }
        .ok_or_else(|| CapabilityError {
            code: CapabilityErrorCode::TargetAppNotRunning,
            message: format!("Could not create AXUIElement for PID {pid}."),
            retryable: false,
            recovery_hint: None,
        })?;

    enable_enhanced_ui_if_needed(&app_elem, bundle_id);

    if let Some(cf_windows) = app_elem.copy_attr("AXWindows") {
        if let Some(arr) = cf_windows.downcast::<CFArray<*const c_void>>() {
            let mut first_win: Option<AxElement> = None;
            let mut title_match: Option<AxElement> = None;
            let mut bounds_only_match: Option<AxElement> = None;

            for raw in arr.iter() {
                let win_ptr = *raw as AXUIElementRef;
                if let Some(win) = unsafe { AxElement::from_borrowed(win_ptr) } {
                    let title = win.string_attr("AXTitle").unwrap_or_default();
                    let win_bounds = win.bounds();
                    let matches_title = !window_title.is_empty() && title == window_title;
                    let matches_bounds = expected_bounds
                        .zip(win_bounds)
                        .is_some_and(|(exp, actual)| bounds_match(exp, actual));

                    if matches_title && matches_bounds {
                        return Ok(win);
                    }
                    if matches_title && title_match.is_none() {
                        title_match = Some(win);
                    } else if matches_bounds && bounds_only_match.is_none() {
                        bounds_only_match = Some(win);
                    } else if first_win.is_none() {
                        first_win = Some(win);
                    }
                }
            }
            if let Some(win) = title_match {
                return Ok(win);
            }
            if let Some(win) = bounds_only_match {
                return Ok(win);
            }
            if let Some(win) = first_win {
                return Ok(win);
            }
        }
    }

    if let Some(cf_focused) = app_elem.copy_attr("AXFocusedWindow") {
        let win_ptr = cf_focused.as_CFTypeRef() as AXUIElementRef;
        if let Some(win) = unsafe { AxElement::from_borrowed(win_ptr) } {
            return Ok(win);
        }
    }

    Ok(app_elem)
}

fn resolve_element_by_fingerprint(
    fingerprint: &ElementFingerprint,
) -> Result<AxElement, CapabilityError> {
    let window = resolve_target_window(Some(fingerprint.pid), fingerprint.window_id)?;
    let mut current = resolve_ax_window_root(
        window.pid,
        &window.title,
        Some(window.bounds),
        window.bundle_id.as_deref(),
    )?;
    for &idx in &fingerprint.path_indices {
        let mut children = current.children();
        if idx >= children.len() {
            return Err(CapabilityError {
                code: CapabilityErrorCode::ElementNotFound,
                message: "Element path is no longer valid in the target window.".to_string(),
                retryable: true,
                recovery_hint: None,
            });
        }
        current = children.swap_remove(idx);
    }
    Ok(current)
}

fn is_empty_container_wrapper(node: &ElementNode) -> bool {
    let collapsible_role = matches!(
        node.role.as_str(),
        "AXGroup" | "AXSplitGroup" | "AXGenericElement" | "AXLayoutArea"
    );
    if !collapsible_role {
        return false;
    }
    let has_text = |opt: &Option<String>| opt.as_ref().is_some_and(|s| !s.trim().is_empty());
    !has_text(&node.title) && !has_text(&node.label) && !has_text(&node.value)
}

#[allow(clippy::too_many_arguments)]
fn build_node_tree(
    elem: &AxElement,
    pid: i32,
    window_id: Option<u32>,
    depth: usize,
    raw_depth: usize,
    max_depth: usize,
    max_nodes: usize,
    compact: bool,
    count: &mut usize,
    truncated: &mut bool,
    path: &mut Vec<usize>,
    fingerprints: &mut Vec<(String, ElementFingerprint)>,
) -> Vec<ElementNode> {
    let max_raw_depth = max_depth.saturating_add(24);
    let can_descend = depth < max_depth && raw_depth < max_raw_depth;
    let children_raw = if can_descend { elem.children() } else { vec![] };
    let hit_depth_limit = !can_descend && elem.copy_attr("AXChildren").is_some();
    let mut node = elem.to_node(pid, window_id, hit_depth_limit);
    if hit_depth_limit {
        *truncated = true;
    }

    let collapse_wrapper =
        compact && depth > 0 && !children_raw.is_empty() && is_empty_container_wrapper(&node);

    if collapse_wrapper {
        let mut lifted = Vec::new();
        for (idx, child) in children_raw.iter().enumerate() {
            if *count >= max_nodes {
                *truncated = true;
                break;
            }
            path.push(idx);
            let mut sub_nodes = build_node_tree(
                child,
                pid,
                window_id,
                depth,
                raw_depth + 1,
                max_depth,
                max_nodes,
                compact,
                count,
                truncated,
                path,
                fingerprints,
            );
            path.pop();
            lifted.append(&mut sub_nodes);
        }
        return lifted;
    }

    *count += 1;
    fingerprints.push((
        node.element_ref.clone(),
        ElementFingerprint {
            pid,
            window_id,
            role: node.role.clone(),
            title: node.title.clone(),
            identifier: node.identifier.clone(),
            path_indices: path.clone(),
        },
    ));

    for (idx, child) in children_raw.iter().enumerate() {
        if *count >= max_nodes {
            node.truncated_children = true;
            *truncated = true;
            break;
        }
        path.push(idx);
        let mut sub_nodes = build_node_tree(
            child,
            pid,
            window_id,
            depth + 1,
            raw_depth + 1,
            max_depth,
            max_nodes,
            compact,
            count,
            truncated,
            path,
            fingerprints,
        );
        path.pop();
        node.children.append(&mut sub_nodes);
    }

    vec![node]
}

#[allow(clippy::too_many_arguments)]
fn search_tree(
    elem: &AxElement,
    pid: i32,
    window_id: Option<u32>,
    selector: &ElementSelector,
    max_nodes: usize,
    visited: &mut usize,
    path: &mut Vec<usize>,
    matches: &mut Vec<ResolvedElementMatch>,
) {
    if *visited >= max_nodes || matches.len() >= max_nodes {
        return;
    }
    *visited += 1;

    let node = elem.to_node(pid, window_id, false);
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

    for (idx, child) in elem.children().iter().enumerate() {
        path.push(idx);
        search_tree(
            child, pid, window_id, selector, max_nodes, visited, path, matches,
        );
        path.pop();
    }
}
