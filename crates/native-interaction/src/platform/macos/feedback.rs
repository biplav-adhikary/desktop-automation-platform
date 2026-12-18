use std::cell::RefCell;
use std::path::Path;
use std::process::{Command, Stdio};

use objc2::rc::Retained;
use objc2::MainThreadMarker;
use objc2_app_kit::{
    NSBackingStoreType, NSColor, NSScreen, NSWindow, NSWindowCollectionBehavior, NSWindowStyleMask,
};
use objc2_foundation::{NSPoint, NSRect, NSSize};

const SOUND_ALLOWLIST: &[&str] = &[
    "/System/Library/Components/CoreAudio.component/Contents/SharedSupport/SystemSounds/system/Screen Capture.aif",
    "/System/Library/Sounds/Glass.aiff",
    "/System/Library/Sounds/Pop.aiff",
];

const FLASH_BORDER_THICKNESS: f64 = 8.0;

thread_local! {
    static FLASH_STATE: RefCell<(u64, Vec<Retained<NSWindow>>)> = const { RefCell::new((0, Vec::new())) };
}

/// Plays a native macOS shutter/capture sound in a detached background thread using `/usr/bin/afplay`.
pub fn play_capture_sound() {
    let Some(sound_path) = SOUND_ALLOWLIST
        .iter()
        .copied()
        .find(|p| Path::new(p).exists())
    else {
        return;
    };

    let _ = std::thread::Builder::new()
        .name("capture-sound".to_string())
        .spawn(move || {
            if let Ok(mut child) = Command::new("/usr/bin/afplay")
                .args(["-v", "0.50", sound_path])
                .stdin(Stdio::null())
                .stdout(Stdio::null())
                .stderr(Stdio::null())
                .spawn()
            {
                let _ = child.wait();
            }
        });
}

/// Displays 4 non-activating, click-through translucent borderless windows framing the active display.
/// Must be called from the macOS main thread.
pub fn show_screen_edge_flash_on_main_thread(generation: u64) {
    let Some(mtm) = MainThreadMarker::new() else {
        return;
    };

    close_existing_flash_windows(generation);

    let Some(screen) = NSScreen::mainScreen(mtm).or_else(|| NSScreen::screens(mtm).firstObject())
    else {
        return;
    };

    let frame = screen.frame();
    let t = FLASH_BORDER_THICKNESS;
    if frame.size.width <= t * 2.0 || frame.size.height <= t * 2.0 {
        return;
    }

    let edge_rects = [
        // Top bar
        NSRect::new(
            NSPoint::new(frame.origin.x, frame.origin.y + frame.size.height - t),
            NSSize::new(frame.size.width, t),
        ),
        // Bottom bar
        NSRect::new(
            NSPoint::new(frame.origin.x, frame.origin.y),
            NSSize::new(frame.size.width, t),
        ),
        // Left bar (inset vertically to avoid overlapping corners)
        NSRect::new(
            NSPoint::new(frame.origin.x, frame.origin.y + t),
            NSSize::new(t, frame.size.height - t * 2.0),
        ),
        // Right bar (inset vertically to avoid overlapping corners)
        NSRect::new(
            NSPoint::new(frame.origin.x + frame.size.width - t, frame.origin.y + t),
            NSSize::new(t, frame.size.height - t * 2.0),
        ),
    ];

    let color = NSColor::colorWithSRGBRed_green_blue_alpha(0.39, 0.46, 0.98, 0.95);
    let mut windows = Vec::with_capacity(4);

    for rect in edge_rects {
        // SAFETY: Called strictly on macOS main thread (verified by MainThreadMarker above).
        // `setReleasedWhenClosed(false)` prevents double-release when `Retained<NSWindow>` drops.
        let window = unsafe {
            let win = NSWindow::initWithContentRect_styleMask_backing_defer(
                mtm.alloc(),
                rect,
                NSWindowStyleMask::Borderless,
                NSBackingStoreType::Buffered,
                false,
            );
            win.setReleasedWhenClosed(false);
            win
        };
        window.setOpaque(false);
        window.setHasShadow(false);
        window.setBackgroundColor(Some(&color));
        window.setIgnoresMouseEvents(true);
        window.setLevel(1000);
        window.setCollectionBehavior(
            NSWindowCollectionBehavior::CanJoinAllSpaces
                | NSWindowCollectionBehavior::Stationary
                | NSWindowCollectionBehavior::IgnoresCycle,
        );
        window.setAlphaValue(0.92);
        window.orderFrontRegardless();
        windows.push(window);
    }

    FLASH_STATE.with(|state| {
        *state.borrow_mut() = (generation, windows);
    });
}

/// Fades active screen-edge flash windows if `generation` is still current.
/// Must be called from the macOS main thread.
pub fn update_screen_edge_flash_alpha_on_main_thread(generation: u64, alpha: f64) {
    if MainThreadMarker::new().is_none() {
        return;
    }
    FLASH_STATE.with(|state| {
        let borrow = state.borrow();
        if borrow.0 != generation {
            return;
        }
        for win in &borrow.1 {
            win.setAlphaValue(alpha);
        }
    });
}

/// Closes and clears screen-edge flash windows if `generation` is still current.
/// Must be called from the macOS main thread.
pub fn clear_screen_edge_flash_on_main_thread(generation: u64) {
    if MainThreadMarker::new().is_none() {
        return;
    }
    FLASH_STATE.with(|state| {
        let mut borrow = state.borrow_mut();
        if borrow.0 != generation {
            return;
        }
        for win in borrow.1.drain(..) {
            win.orderOut(None);
            win.close();
        }
    });
}

fn close_existing_flash_windows(next_generation: u64) {
    FLASH_STATE.with(|state| {
        let mut borrow = state.borrow_mut();
        for win in borrow.1.drain(..) {
            win.orderOut(None);
            win.close();
        }
        borrow.0 = next_generation;
    });
}
