use image::RgbImage;
use serde::{Deserialize, Serialize};
use std::sync::Arc;

pub(crate) fn needs_screen_refresh(error: &str) -> bool {
    error.starts_with("Desktop input was not dispatched; refresh the screen")
}

#[derive(Debug, Clone, Serialize)]
pub struct ScreenCaptureTarget {
    pub id: String,
    pub title: String,
    pub kind: &'static str,
}

#[derive(Debug, Clone, Serialize)]
pub struct ScreenSessionStatus {
    pub id: String,
    pub conversation_id: Option<String>,
    pub agent_ids: Vec<String>,
    pub state: String,
    pub frame_sequence: u64,
    pub last_frame_at_ms: Option<u64>,
    pub error: Option<String>,
    pub started_at_ms: u64,
    pub desktop_control_enabled: bool,
    pub capture_bounds: Option<CaptureBounds>,
}

#[derive(Debug, Clone, Copy, Serialize)]
pub struct CaptureBounds {
    pub x: i32,
    pub y: i32,
    pub width: u32,
    pub height: u32,
}

#[derive(Debug, Clone, Serialize)]
pub struct ScreenFrame {
    pub sequence: u64,
    pub captured_at_ms: u64,
    pub width: u32,
    pub height: u32,
    pub data_url: String,
    #[serde(skip)]
    pub(crate) pixels: Arc<RgbImage>,
}

#[derive(Debug, Clone, Deserialize, Serialize)]
#[serde(tag = "action", rename_all = "snake_case")]
pub enum ScreenControlAction {
    Click {
        x: u32,
        y: u32,
        #[serde(default)]
        button: String,
        #[serde(default = "single_click")]
        count: u8,
    },
    Move {
        x: u32,
        y: u32,
    },
    Drag {
        x: u32,
        y: u32,
        to_x: u32,
        to_y: u32,
    },
    Type {
        text: String,
    },
    Key {
        key: String,
        #[serde(default)]
        modifiers: Vec<String>,
    },
    Scroll {
        x: u32,
        y: u32,
        direction: String,
        amount: i32,
    },
}

fn single_click() -> u8 {
    1
}

#[derive(Serialize)]
pub(crate) struct ControlDispatch {
    pub message: String,
    pub before_sequence: u64,
    pub input_dispatched: bool,
}

#[derive(Default)]
pub struct ScreenCaptureManager;

impl ScreenCaptureManager {
    pub fn supported(&self) -> bool {
        false
    }
    pub fn system_picker(&self) -> bool {
        false
    }
    pub fn desktop_control_supported(&self) -> bool {
        false
    }
    pub fn targets(&self) -> Vec<ScreenCaptureTarget> {
        Vec::new()
    }

    pub fn start(
        &self,
        _: Option<String>,
        _: Vec<String>,
        _: Option<&str>,
    ) -> Result<ScreenSessionStatus, String> {
        Err("Screen capture is not available on Android yet.".into())
    }

    pub fn start_with_control(
        &self,
        _: Option<String>,
        _: Vec<String>,
        _: Option<&str>,
        _: bool,
    ) -> Result<ScreenSessionStatus, String> {
        Err("Screen capture is not available on Android yet.".into())
    }

    pub fn desktop_control_allowed(&self, _: &str, _: &str, _: &[String]) -> bool {
        false
    }
    pub fn desktop_control_tool_available(&self, _: &str, _: &str, _: &[String]) -> bool {
        false
    }
    pub(crate) fn control_action(
        &self,
        _: &str,
        _: &str,
        _: &[String],
        _: u64,
        _: ScreenControlAction,
    ) -> Result<ControlDispatch, String> {
        Err("Desktop control is not available on Android.".into())
    }
    pub fn validate_scope(&self, _: &str, _: Option<&str>, _: &[String]) -> Result<(), String> {
        Err("Screen capture is not available on Android yet.".into())
    }
    pub fn latest_for_request(
        &self,
        _: &str,
        _: &str,
        _: &[String],
    ) -> Result<ScreenFrame, String> {
        Err("Screen capture is not available on Android yet.".into())
    }
    pub fn snapshot(&self, _: &str) -> Result<(ScreenSessionStatus, Option<ScreenFrame>), String> {
        Err("Screen capture is not available on Android yet.".into())
    }
    pub fn stop(&self, _: &str) -> Result<ScreenSessionStatus, String> {
        Err("Screen capture is not available on Android yet.".into())
    }
}
