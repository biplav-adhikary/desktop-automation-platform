use windows::Win32::UI::Input::KeyboardAndMouse::{
    SendInput, INPUT, INPUT_0, INPUT_KEYBOARD, INPUT_MOUSE, KEYBDINPUT, KEYEVENTF_KEYUP,
    KEYEVENTF_UNICODE, MOUSEEVENTF_ABSOLUTE, MOUSEEVENTF_HWHEEL, MOUSEEVENTF_LEFTDOWN,
    MOUSEEVENTF_LEFTUP, MOUSEEVENTF_MOVE, MOUSEEVENTF_RIGHTDOWN, MOUSEEVENTF_RIGHTUP,
    MOUSEEVENTF_VIRTUALDESK, MOUSEEVENTF_WHEEL, MOUSEINPUT, VIRTUAL_KEY,
};
use windows::Win32::UI::WindowsAndMessaging::{
    GetSystemMetrics, SM_CXVIRTUALSCREEN, SM_CYVIRTUALSCREEN, SM_XVIRTUALSCREEN, SM_YVIRTUALSCREEN,
};

use crate::contract::{
    CapabilityError, CapabilityErrorCode, InputClickRequest, InputHotkeyRequest,
    InputScrollRequest, InputTypeRequest, MouseButton,
};
use crate::platform::common::windows_helpers::{
    map_key_name_to_windows_vk, map_modifier_to_windows_vk, normalize_virtual_screen_coord,
};

pub fn click(request: &InputClickRequest) -> Result<(), CapabilityError> {
    let (dx, dy) = to_virtual_coords(request.x, request.y);
    let button = request.button.unwrap_or(MouseButton::Left);
    let (down_flag, up_flag) = match button {
        MouseButton::Left => (MOUSEEVENTF_LEFTDOWN, MOUSEEVENTF_LEFTUP),
        MouseButton::Right => (MOUSEEVENTF_RIGHTDOWN, MOUSEEVENTF_RIGHTUP),
    };

    let clicks = request.click_count.unwrap_or(1).clamp(1, 3);
    let mut events = Vec::with_capacity(1 + (clicks as usize) * 2);
    events.push(mouse_input(
        dx,
        dy,
        0,
        MOUSEEVENTF_MOVE | MOUSEEVENTF_ABSOLUTE | MOUSEEVENTF_VIRTUALDESK,
    ));
    for _ in 0..clicks {
        events.push(mouse_input(
            dx,
            dy,
            0,
            down_flag | MOUSEEVENTF_ABSOLUTE | MOUSEEVENTF_VIRTUALDESK,
        ));
        events.push(mouse_input(
            dx,
            dy,
            0,
            up_flag | MOUSEEVENTF_ABSOLUTE | MOUSEEVENTF_VIRTUALDESK,
        ));
    }

    dispatch_inputs(&events)
}

pub fn type_text(request: &InputTypeRequest) -> Result<(), CapabilityError> {
    let mut events = Vec::new();
    for unit in request.text.encode_utf16() {
        events.push(INPUT {
            r#type: INPUT_KEYBOARD,
            Anonymous: INPUT_0 {
                ki: KEYBDINPUT {
                    wVk: VIRTUAL_KEY(0),
                    wScan: unit,
                    dwFlags: KEYEVENTF_UNICODE,
                    time: 0,
                    dwExtraInfo: 0,
                },
            },
        });
        events.push(INPUT {
            r#type: INPUT_KEYBOARD,
            Anonymous: INPUT_0 {
                ki: KEYBDINPUT {
                    wVk: VIRTUAL_KEY(0),
                    wScan: unit,
                    dwFlags: KEYEVENTF_UNICODE | KEYEVENTF_KEYUP,
                    time: 0,
                    dwExtraInfo: 0,
                },
            },
        });
    }
    if events.is_empty() {
        return Ok(());
    }
    dispatch_inputs(&events)
}

pub fn hotkey(request: &InputHotkeyRequest) -> Result<(), CapabilityError> {
    let key_vk = map_key_name_to_windows_vk(&request.key).ok_or_else(|| CapabilityError {
        code: CapabilityErrorCode::InvalidRequest,
        message: format!("Unsupported hotkey key '{}'.", request.key),
        retryable: false,
        recovery_hint: None,
    })?;

    let mut modifier_vks = Vec::with_capacity(request.modifiers.len());
    for modifier in &request.modifiers {
        let vk = map_modifier_to_windows_vk(modifier).ok_or_else(|| CapabilityError {
            code: CapabilityErrorCode::InvalidRequest,
            message: format!("Unsupported hotkey modifier '{modifier}'."),
            retryable: false,
            recovery_hint: None,
        })?;
        modifier_vks.push(vk);
    }

    let mut events = Vec::with_capacity((modifier_vks.len() + 1) * 2);
    for &mod_vk in &modifier_vks {
        events.push(vk_input(mod_vk, false));
    }
    events.push(vk_input(key_vk, false));
    events.push(vk_input(key_vk, true));
    for &mod_vk in modifier_vks.iter().rev() {
        events.push(vk_input(mod_vk, true));
    }
    dispatch_inputs(&events)
}

pub fn scroll(request: &InputScrollRequest) -> Result<(), CapabilityError> {
    let (dx, dy) = to_virtual_coords(request.x, request.y);
    let mut events = Vec::with_capacity(3);
    events.push(mouse_input(
        dx,
        dy,
        0,
        MOUSEEVENTF_MOVE | MOUSEEVENTF_ABSOLUTE | MOUSEEVENTF_VIRTUALDESK,
    ));
    if request.delta_y != 0 {
        events.push(mouse_input(
            dx,
            dy,
            request.delta_y as u32,
            MOUSEEVENTF_WHEEL,
        ));
    }
    if request.delta_x != 0 {
        events.push(mouse_input(
            dx,
            dy,
            request.delta_x as u32,
            MOUSEEVENTF_HWHEEL,
        ));
    }
    dispatch_inputs(&events)
}

fn to_virtual_coords(x: f64, y: f64) -> (i32, i32) {
    // SAFETY: `GetSystemMetrics` is thread-safe and has no side effects.
    let (vx, vy, vw, vh) = unsafe {
        (
            GetSystemMetrics(SM_XVIRTUALSCREEN),
            GetSystemMetrics(SM_YVIRTUALSCREEN),
            GetSystemMetrics(SM_CXVIRTUALSCREEN),
            GetSystemMetrics(SM_CYVIRTUALSCREEN),
        )
    };
    (
        normalize_virtual_screen_coord(x, vx, vw),
        normalize_virtual_screen_coord(y, vy, vh),
    )
}

fn mouse_input(
    dx: i32,
    dy: i32,
    mouse_data: u32,
    flags: windows::Win32::UI::Input::KeyboardAndMouse::MOUSE_EVENT_FLAGS,
) -> INPUT {
    INPUT {
        r#type: INPUT_MOUSE,
        Anonymous: INPUT_0 {
            mi: MOUSEINPUT {
                dx,
                dy,
                mouseData: mouse_data,
                dwFlags: flags,
                time: 0,
                dwExtraInfo: 0,
            },
        },
    }
}

fn vk_input(vk: u16, key_up: bool) -> INPUT {
    let flags = if key_up {
        KEYEVENTF_KEYUP
    } else {
        Default::default()
    };
    INPUT {
        r#type: INPUT_KEYBOARD,
        Anonymous: INPUT_0 {
            ki: KEYBDINPUT {
                wVk: VIRTUAL_KEY(vk),
                wScan: 0,
                dwFlags: flags,
                time: 0,
                dwExtraInfo: 0,
            },
        },
    }
}

fn dispatch_inputs(events: &[INPUT]) -> Result<(), CapabilityError> {
    let expected = events.len() as u32;
    // SAFETY: `events` slice is contiguous and matches `size_of::<INPUT>()`.
    let sent = unsafe { SendInput(events, std::mem::size_of::<INPUT>() as i32) };
    if sent != expected {
        return Err(CapabilityError {
            code: CapabilityErrorCode::InternalError,
            message: format!("Windows SendInput injected {sent}/{expected} events."),
            retryable: true,
            recovery_hint: Some(
                "Elevated (Administrator) windows block input from non-elevated processes (UIPI)."
                    .to_string(),
            ),
        });
    }
    Ok(())
}
