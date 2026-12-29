use axum::{extract::State, http::StatusCode, Json};
use serde::{Deserialize, Serialize};
use serde_json::{json, Value};
use std::sync::Arc;

pub const BROWSER_SKILL_ID: &str = "browser-control";
pub const BROWSER_STATE_EVENT: &str = "crewbot-browser-state";
pub const BROWSER_ACTIVATE_EVENT: &str = "crewbot-browser-activate";
pub const BROWSER_WEBVIEW_LABEL: &str = "crewbot-browser";
pub const BROWSER_HANDOFF_TIMEOUT_SECS: u64 = 60;
pub const OPEN_TOOL: &str = "crewbot_browser_open";
pub const SYSTEM_OPEN_TOOL: &str = "crewbot_system_browser_open";
pub const NAVIGATE_TOOL: &str = "crewbot_browser_navigate";
pub const SNAPSHOT_TOOL: &str = "crewbot_browser_snapshot";
pub const CLICK_TOOL: &str = "crewbot_browser_click";
pub const TYPE_TOOL: &str = "crewbot_browser_type";
pub const SCROLL_TOOL: &str = "crewbot_browser_scroll";
pub const HISTORY_TOOL: &str = "crewbot_browser_history";
pub const REQUEST_USER_TOOL: &str = "crewbot_browser_request_user";
pub const CLOSE_TOOL: &str = "crewbot_browser_close";

#[derive(Debug, Clone, Serialize, Default)]
pub struct BrowserTabState {
    pub open: bool,
    pub url: String,
    pub title: String,
    pub loading: bool,
    pub error: String,
    #[serde(default)]
    pub local_preview: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
pub struct BrowserPreview {
    pub url: String,
    pub title: String,
    #[serde(default)]
    pub description: String,
    #[serde(default)]
    pub text: String,
}

#[derive(Debug, Clone, Deserialize)]
pub struct BrowserHandoffDecision {
    pub action: String,
    #[serde(default)]
    pub note: String,
}

#[derive(Default)]
pub struct BrowserBridge;

impl BrowserBridge {
    pub fn is_available(&self) -> bool {
        false
    }
    pub fn tab_state(&self) -> BrowserTabState {
        BrowserTabState::default()
    }
    pub fn activate_tab(&self) {}
    pub fn open(self: &Arc<Self>, _: &str, _: bool) -> Result<BrowserTabState, String> {
        Err(unavailable())
    }
    pub fn navigate(&self, _: &str) -> Result<BrowserTabState, String> {
        Err(unavailable())
    }
    pub fn set_bounds(&self, _: f64, _: f64, _: f64, _: f64, _: bool) -> Result<(), String> {
        Err(unavailable())
    }
    pub fn hide(&self) -> Result<(), String> {
        Err(unavailable())
    }
    pub fn history(&self, _: &str) -> Result<(), String> {
        Err(unavailable())
    }
    pub fn close_tab(&self) -> Result<(), String> {
        Err(unavailable())
    }
    pub fn open_in_system_browser(&self, _: &str) -> Result<(), String> {
        Err(unavailable())
    }
    pub fn snapshot(&self) -> Result<Value, String> {
        Err(unavailable())
    }
    pub fn preview(&self) -> Result<BrowserPreview, String> {
        Err(unavailable())
    }
    pub fn eval_json(&self, _: String) -> Result<Value, String> {
        Err(unavailable())
    }
}

fn unavailable() -> String {
    "Browser controls are not available on Android yet.".into()
}

#[derive(Deserialize)]
pub struct BrowserUrlRequest {
    url: String,
}

#[derive(Deserialize)]
pub struct BrowserLayoutRequest {
    visible: bool,
    x: f64,
    y: f64,
    width: f64,
    height: f64,
    #[serde(default)]
    focus: bool,
}

#[derive(Deserialize)]
pub struct BrowserHistoryRequest {
    action: String,
}

pub async fn state(State(state): State<Arc<crate::AppState>>) -> Json<Value> {
    Json(json!({ "tab": state.browser.tab_state() }))
}

pub async fn open(
    State(state): State<Arc<crate::AppState>>,
    Json(input): Json<BrowserUrlRequest>,
) -> Result<Json<Value>, crate::routes::ApiError> {
    let _ = (state, input);
    Err(api_unavailable())
}

pub async fn navigate(
    State(state): State<Arc<crate::AppState>>,
    Json(input): Json<BrowserUrlRequest>,
) -> Result<Json<Value>, crate::routes::ApiError> {
    let _ = (state, input);
    Err(api_unavailable())
}

pub async fn layout(
    State(state): State<Arc<crate::AppState>>,
    Json(input): Json<BrowserLayoutRequest>,
) -> Result<Json<Value>, crate::routes::ApiError> {
    let _ = (
        state,
        input.visible,
        input.x,
        input.y,
        input.width,
        input.height,
        input.focus,
    );
    Err(api_unavailable())
}

pub async fn history(
    State(state): State<Arc<crate::AppState>>,
    Json(input): Json<BrowserHistoryRequest>,
) -> Result<Json<Value>, crate::routes::ApiError> {
    let _ = (state, input.action);
    Err(api_unavailable())
}

pub async fn close(
    State(state): State<Arc<crate::AppState>>,
) -> Result<Json<Value>, crate::routes::ApiError> {
    let _ = state;
    Err(api_unavailable())
}

pub async fn open_external(
    State(state): State<Arc<crate::AppState>>,
    Json(input): Json<BrowserUrlRequest>,
) -> Result<Json<Value>, crate::routes::ApiError> {
    let _ = (state, input);
    Err(api_unavailable())
}

pub async fn preview(
    State(state): State<Arc<crate::AppState>>,
) -> Result<Json<Value>, crate::routes::ApiError> {
    let _ = state;
    Err(api_unavailable())
}

fn api_unavailable() -> crate::routes::ApiError {
    crate::routes::ApiError(StatusCode::NOT_IMPLEMENTED, unavailable())
}

pub fn is_tool(_: &str) -> bool {
    false
}
pub fn is_read_only(_: &str) -> bool {
    false
}
pub fn runs_without_balanced_approval(_: &str) -> bool {
    false
}
pub fn tool_description(_: &str) -> Option<&'static str> {
    None
}
pub fn tool_definitions() -> Vec<Value> {
    Vec::new()
}
pub fn system_open_tool_definition() -> Value {
    json!({ "type": "function", "function": { "name": SYSTEM_OPEN_TOOL, "description": unavailable(), "parameters": { "type": "object", "properties": {}, "required": [] } } })
}

pub async fn execute(_: &Arc<crate::AppState>, _: &str, _: &Value) -> Result<Value, String> {
    Err(unavailable())
}
