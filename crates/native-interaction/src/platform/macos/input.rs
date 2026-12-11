use core_graphics::event::{
    CGEvent, CGEventFlags, CGEventTapLocation, CGEventType, CGKeyCode, CGMouseButton,
    ScrollEventUnit,
};
use core_graphics::event_source::{CGEventSource, CGEventSourceStateID};
use core_graphics::geometry::CGPoint;

use crate::contract::{
    CapabilityError, CapabilityErrorCode, InputClickRequest, InputHotkeyRequest,
    InputScrollRequest, InputTypeRequest, MouseButton,
};
use crate::platform::macos::permissions::ensure_accessibility_granted;

pub fn click(request: &InputClickRequest) -> Result<(), CapabilityError> {
    ensure_accessibility_granted()?;
    let source = event_source()?;
    let point = CGPoint::new(request.x, request.y);
    let button = request.button.unwrap_or(MouseButton::Left);
    let (down_type, up_type, cg_button) = match button {
        MouseButton::Left => (
            CGEventType::LeftMouseDown,
            CGEventType::LeftMouseUp,
            CGMouseButton::Left,
        ),
        MouseButton::Right => (
            CGEventType::RightMouseDown,
            CGEventType::RightMouseUp,
            CGMouseButton::Right,
        ),
    };

    let clicks = request.click_count.unwrap_or(1).clamp(1, 3);
    for idx in 1..=clicks {
        let down = CGEvent::new_mouse_event(source.clone(), down_type, point, cg_button)
            .map_err(|_| event_err("Failed to create mouse down event."))?;
        down.set_integer_value_field(1, idx as i64); // kCGMouseEventClickState = 1
        down.post(CGEventTapLocation::HID);

        let up = CGEvent::new_mouse_event(source.clone(), up_type, point, cg_button)
            .map_err(|_| event_err("Failed to create mouse up event."))?;
        up.set_integer_value_field(1, idx as i64);
        up.post(CGEventTapLocation::HID);
    }

    Ok(())
}

pub fn type_text(request: &InputTypeRequest) -> Result<(), CapabilityError> {
    ensure_accessibility_granted()?;
    let source = event_source()?;

    for ch in request.text.chars() {
        let mut buf = [0u16; 2];
        let encoded = ch.encode_utf16(&mut buf);

        let down = CGEvent::new_keyboard_event(source.clone(), 0, true)
            .map_err(|_| event_err("Failed to create keyboard down event."))?;
        down.set_string_from_utf16_unchecked(encoded);
        down.post(CGEventTapLocation::HID);

        let up = CGEvent::new_keyboard_event(source.clone(), 0, false)
            .map_err(|_| event_err("Failed to create keyboard up event."))?;
        up.set_string_from_utf16_unchecked(encoded);
        up.post(CGEventTapLocation::HID);
    }

    Ok(())
}

pub fn hotkey(request: &InputHotkeyRequest) -> Result<(), CapabilityError> {
    ensure_accessibility_granted()?;
    let keycode = keycode_for_name(&request.key).ok_or_else(|| CapabilityError {
        code: CapabilityErrorCode::InvalidRequest,
        message: format!("Unsupported hotkey key '{}'.", request.key),
        retryable: false,
        recovery_hint: None,
    })?;

    let mut flags = CGEventFlags::CGEventFlagNull;
    for modifier in &request.modifiers {
        match modifier.to_ascii_lowercase().as_str() {
            "cmd" | "command" | "meta" => flags |= CGEventFlags::CGEventFlagCommand,
            "shift" => flags |= CGEventFlags::CGEventFlagShift,
            "ctrl" | "control" => flags |= CGEventFlags::CGEventFlagControl,
            "alt" | "option" => flags |= CGEventFlags::CGEventFlagAlternate,
            other => {
                return Err(CapabilityError {
                    code: CapabilityErrorCode::InvalidRequest,
                    message: format!("Unsupported hotkey modifier '{other}'."),
                    retryable: false,
                    recovery_hint: None,
                })
            }
        }
    }

    let source = event_source()?;
    let down = CGEvent::new_keyboard_event(source.clone(), keycode, true)
        .map_err(|_| event_err("Failed to create hotkey down event."))?;
    down.set_flags(flags);
    down.post(CGEventTapLocation::HID);

    let up = CGEvent::new_keyboard_event(source, keycode, false)
        .map_err(|_| event_err("Failed to create hotkey up event."))?;
    up.set_flags(flags);
    up.post(CGEventTapLocation::HID);

    Ok(())
}

pub fn scroll(request: &InputScrollRequest) -> Result<(), CapabilityError> {
    ensure_accessibility_granted()?;
    let source = event_source()?;

    let move_ev = CGEvent::new_mouse_event(
        source.clone(),
        CGEventType::MouseMoved,
        CGPoint::new(request.x, request.y),
        CGMouseButton::Left,
    )
    .map_err(|_| event_err("Failed to create mouse move event."))?;
    move_ev.post(CGEventTapLocation::HID);

    let scroll_ev = CGEvent::new_scroll_event(
        source,
        ScrollEventUnit::PIXEL,
        2,
        request.delta_y,
        request.delta_x,
        0,
    )
    .map_err(|_| event_err("Failed to create scroll event."))?;
    scroll_ev.post(CGEventTapLocation::HID);

    Ok(())
}

fn event_source() -> Result<CGEventSource, CapabilityError> {
    CGEventSource::new(CGEventSourceStateID::HIDSystemState)
        .map_err(|_| event_err("Failed to create macOS CGEventSource."))
}

fn event_err(message: &str) -> CapabilityError {
    CapabilityError {
        code: CapabilityErrorCode::InternalError,
        message: message.to_string(),
        retryable: false,
        recovery_hint: None,
    }
}

fn keycode_for_name(name: &str) -> Option<CGKeyCode> {
    match name.trim().to_ascii_lowercase().as_str() {
        "a" => Some(0),
        "s" => Some(1),
        "d" => Some(2),
        "f" => Some(3),
        "h" => Some(4),
        "g" => Some(5),
        "z" => Some(6),
        "x" => Some(7),
        "c" => Some(8),
        "v" => Some(9),
        "b" => Some(11),
        "q" => Some(12),
        "w" => Some(13),
        "e" => Some(14),
        "r" => Some(15),
        "y" => Some(16),
        "t" => Some(17),
        "1" => Some(18),
        "2" => Some(19),
        "3" => Some(20),
        "4" => Some(21),
        "6" => Some(22),
        "5" => Some(23),
        "=" => Some(24),
        "9" => Some(25),
        "7" => Some(26),
        "-" => Some(27),
        "8" => Some(28),
        "0" => Some(29),
        "]" => Some(30),
        "o" => Some(31),
        "u" => Some(32),
        "[" => Some(33),
        "i" => Some(34),
        "p" => Some(35),
        "return" | "enter" => Some(36),
        "l" => Some(37),
        "j" => Some(38),
        "'" => Some(39),
        "k" => Some(40),
        ";" => Some(41),
        "\\" => Some(42),
        "," => Some(43),
        "/" => Some(44),
        "n" => Some(45),
        "m" => Some(46),
        "." => Some(47),
        "tab" => Some(48),
        "space" => Some(49),
        "`" => Some(50),
        "backspace" | "delete" => Some(51),
        "escape" | "esc" => Some(53),
        "left" => Some(123),
        "right" => Some(124),
        "down" => Some(125),
        "up" => Some(126),
        _ => None,
    }
}
