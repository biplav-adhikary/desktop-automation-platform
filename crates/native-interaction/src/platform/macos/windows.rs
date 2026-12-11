use std::collections::HashMap;

use core_foundation::base::{CFType, TCFType};
use core_foundation::boolean::CFBoolean;
use core_foundation::dictionary::{CFDictionary, CFDictionaryRef};
use core_foundation::number::CFNumber;
use core_foundation::string::CFString;
use core_graphics::geometry::CGRect;
use core_graphics::window::{
    copy_window_info, kCGNullWindowID, kCGWindowBounds, kCGWindowIsOnscreen, kCGWindowLayer,
    kCGWindowListExcludeDesktopElements, kCGWindowListOptionOnScreenOnly, kCGWindowName,
    kCGWindowNumber, kCGWindowOwnerName, kCGWindowOwnerPID,
};
use objc2_app_kit::{NSApplicationActivationOptions, NSRunningApplication, NSWorkspace};

use crate::contract::{
    AppDescriptor, CapabilityError, CapabilityErrorCode, WindowBounds, WindowDescriptor,
};

#[link(name = "CoreGraphics", kind = "framework")]
extern "C" {
    fn CGRectMakeWithDictionaryRepresentation(dict: CFDictionaryRef, rect: *mut CGRect) -> bool;
}

pub fn list_applications() -> Result<Vec<AppDescriptor>, CapabilityError> {
    let workspace = NSWorkspace::sharedWorkspace();
    let running = workspace.runningApplications();
    let mut apps = Vec::with_capacity(running.count());

    for app in running.iter() {
        let pid = app.processIdentifier();
        let bundle_id = app.bundleIdentifier().map(|s| s.to_string());
        let name = app
            .localizedName()
            .map(|s| s.to_string())
            .or_else(|| bundle_id.clone())
            .unwrap_or_else(|| format!("pid:{pid}"));
        apps.push(AppDescriptor {
            pid,
            bundle_id,
            name,
            is_active: app.isActive(),
            is_hidden: app.isHidden(),
        });
    }

    Ok(apps)
}

pub fn list_windows() -> Result<Vec<WindowDescriptor>, CapabilityError> {
    let apps = list_applications()?;
    let active_pid = apps.iter().find(|a| a.is_active).map(|a| a.pid);
    let bundle_by_pid: HashMap<i32, Option<String>> =
        apps.into_iter().map(|a| (a.pid, a.bundle_id)).collect();

    let options = kCGWindowListOptionOnScreenOnly | kCGWindowListExcludeDesktopElements;
    let array = copy_window_info(options, kCGNullWindowID).ok_or_else(|| CapabilityError {
        code: CapabilityErrorCode::InternalError,
        message: "Failed to query macOS window list.".to_string(),
        retryable: true,
        recovery_hint: None,
    })?;

    let mut windows = Vec::new();
    let mut focused_assigned = false;

    for raw_ptr in array.iter() {
        let ptr = *raw_ptr as CFDictionaryRef;
        if ptr.is_null() {
            continue;
        }
        // SAFETY: Elements of CGWindowListCopyWindowInfo array are CFDictionaryRefs borrowed from the array.
        let dict: CFDictionary<CFString, CFType> =
            unsafe { CFDictionary::wrap_under_get_rule(ptr) };

        let layer = dict_i64(&dict, unsafe { kCGWindowLayer }).unwrap_or(0);
        if layer != 0 {
            continue;
        }

        let Some(window_id) =
            dict_i64(&dict, unsafe { kCGWindowNumber }).and_then(|v| u32::try_from(v).ok())
        else {
            continue;
        };
        let Some(pid) =
            dict_i64(&dict, unsafe { kCGWindowOwnerPID }).and_then(|v| i32::try_from(v).ok())
        else {
            continue;
        };
        let owner_name = dict_string(&dict, unsafe { kCGWindowOwnerName }).unwrap_or_default();
        let title = dict_string(&dict, unsafe { kCGWindowName }).unwrap_or_default();
        let is_on_screen = dict_bool(&dict, unsafe { kCGWindowIsOnscreen }).unwrap_or(true);
        let bounds = dict_bounds(&dict, unsafe { kCGWindowBounds }).unwrap_or(WindowBounds {
            x: 0.0,
            y: 0.0,
            width: 0.0,
            height: 0.0,
        });

        let is_focused = if !focused_assigned && active_pid == Some(pid) && is_on_screen {
            focused_assigned = true;
            true
        } else {
            false
        };

        let bundle_id = bundle_by_pid.get(&pid).cloned().flatten();

        windows.push(WindowDescriptor {
            window_id,
            pid,
            bundle_id,
            owner_name,
            title,
            bounds,
            is_focused,
            is_minimized: !is_on_screen,
            is_on_screen,
        });
    }

    Ok(windows)
}

pub fn focused_window() -> Result<WindowDescriptor, CapabilityError> {
    let windows = list_windows()?;
    windows
        .into_iter()
        .find(|w| w.is_focused)
        .ok_or_else(|| CapabilityError {
            code: CapabilityErrorCode::WindowNotFound,
            message: "No focused on-screen application window found.".to_string(),
            retryable: true,
            recovery_hint: None,
        })
}

#[allow(deprecated)]
pub fn focus_window(
    pid: Option<i32>,
    window_id: Option<u32>,
) -> Result<WindowDescriptor, CapabilityError> {
    let target = resolve_target_window(pid, window_id)?;

    let app = NSRunningApplication::runningApplicationWithProcessIdentifier(target.pid)
        .ok_or_else(|| CapabilityError {
            code: CapabilityErrorCode::TargetAppNotRunning,
            message: format!("Application with PID {} is not running.", target.pid),
            retryable: false,
            recovery_hint: None,
        })?;

    let activated = app.activateWithOptions(NSApplicationActivationOptions::ActivateAllWindows);
    if !activated {
        return Err(CapabilityError {
            code: CapabilityErrorCode::ActionNotSupported,
            message: format!("macOS refused activation for PID {}.", target.pid),
            retryable: true,
            recovery_hint: None,
        });
    }

    std::thread::sleep(std::time::Duration::from_millis(80));
    resolve_target_window(Some(target.pid), Some(target.window_id))
}

pub fn resolve_target_window(
    pid: Option<i32>,
    window_id: Option<u32>,
) -> Result<WindowDescriptor, CapabilityError> {
    let windows = list_windows()?;
    if let Some(wid) = window_id {
        return windows
            .into_iter()
            .find(|w| w.window_id == wid && pid.is_none_or(|p| w.pid == p))
            .ok_or_else(|| CapabilityError {
                code: CapabilityErrorCode::WindowNotFound,
                message: format!("Window {wid} was not found on screen."),
                retryable: true,
                recovery_hint: None,
            });
    }
    if let Some(target_pid) = pid {
        return windows
            .into_iter()
            .find(|w| w.pid == target_pid)
            .ok_or_else(|| CapabilityError {
                code: CapabilityErrorCode::WindowNotFound,
                message: format!("No on-screen window found for PID {target_pid}."),
                retryable: true,
                recovery_hint: None,
            });
    }
    windows
        .into_iter()
        .find(|w| w.is_focused)
        .ok_or_else(|| CapabilityError {
            code: CapabilityErrorCode::WindowNotFound,
            message: "No focused window available.".to_string(),
            retryable: true,
            recovery_hint: None,
        })
}

fn dict_i64(
    dict: &CFDictionary<CFString, CFType>,
    key_ref: core_foundation::string::CFStringRef,
) -> Option<i64> {
    // SAFETY: kCGWindow* keys are static valid CFStringRefs.
    let key = unsafe { CFString::wrap_under_get_rule(key_ref) };
    let val = dict.find(&key)?;
    val.downcast::<CFNumber>()?.to_i64()
}

fn dict_bool(
    dict: &CFDictionary<CFString, CFType>,
    key_ref: core_foundation::string::CFStringRef,
) -> Option<bool> {
    let key = unsafe { CFString::wrap_under_get_rule(key_ref) };
    let val = dict.find(&key)?;
    Some(bool::from(val.downcast::<CFBoolean>()?))
}

fn dict_string(
    dict: &CFDictionary<CFString, CFType>,
    key_ref: core_foundation::string::CFStringRef,
) -> Option<String> {
    let key = unsafe { CFString::wrap_under_get_rule(key_ref) };
    let val = dict.find(&key)?;
    Some(val.downcast::<CFString>()?.to_string())
}

fn dict_bounds(
    dict: &CFDictionary<CFString, CFType>,
    key_ref: core_foundation::string::CFStringRef,
) -> Option<WindowBounds> {
    let key = unsafe { CFString::wrap_under_get_rule(key_ref) };
    let val = dict.find(&key)?;
    let dict_ref = val.as_CFTypeRef() as CFDictionaryRef;
    let mut rect = CGRect::default();
    // SAFETY: dict_ref is a valid CFDictionary entry from kCGWindowBounds and rect is stack-allocated.
    let ok = unsafe { CGRectMakeWithDictionaryRepresentation(dict_ref, &mut rect) };
    if ok {
        Some(WindowBounds {
            x: rect.origin.x,
            y: rect.origin.y,
            width: rect.size.width,
            height: rect.size.height,
        })
    } else {
        None
    }
}
