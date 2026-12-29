//! Headless CrewBot server mode and its network access guard.

use axum::{
    extract::{Request, State},
    http::{header, HeaderValue, StatusCode},
    middleware::Next,
    response::{IntoResponse, Response},
};
use base64::{engine::general_purpose::STANDARD, Engine};
use reqwest::Url;
use std::{
    env,
    fs::OpenOptions,
    io::Write,
    net::{IpAddr, Ipv4Addr, UdpSocket},
    sync::Arc,
};

const DEFAULT_HOST: &str = "0.0.0.0";
const DEFAULT_PORT: u16 = 8787;
pub const MOBILE_ACCESS_PORT: u16 = 8788;
const MIN_TOKEN_LENGTH: usize = 32;

/// Create (or read) the desktop-to-mobile bearer secret without placing it in
/// the general Loom settings file. On Unix the file is private to the user.
pub fn load_or_create_mobile_token() -> anyhow::Result<String> {
    let config_dir = crate::db::config_dir();
    std::fs::create_dir_all(&config_dir)?;
    let path = config_dir.join("mobile-server-token");
    if path.exists() {
        let token = std::fs::read_to_string(&path)?.trim().to_string();
        if token.len() < MIN_TOKEN_LENGTH {
            anyhow::bail!("The saved mobile access token is invalid; remove it and restart Loom to create a new one.");
        }
        #[cfg(unix)]
        {
            use std::os::unix::fs::PermissionsExt;
            std::fs::set_permissions(&path, std::fs::Permissions::from_mode(0o600))?;
        }
        return Ok(token);
    }

    let token = format!(
        "{}{}",
        uuid::Uuid::new_v4().simple(),
        uuid::Uuid::new_v4().simple()
    );
    let mut options = OpenOptions::new();
    options.write(true).create_new(true);
    #[cfg(unix)]
    {
        use std::os::unix::fs::OpenOptionsExt;
        options.mode(0o600);
    }
    match options.open(&path) {
        Ok(mut file) => {
            file.write_all(token.as_bytes())?;
            file.sync_all()?;
            Ok(token)
        }
        Err(error) if error.kind() == std::io::ErrorKind::AlreadyExists => {
            let existing = std::fs::read_to_string(&path)?.trim().to_string();
            if existing.len() < MIN_TOKEN_LENGTH {
                anyhow::bail!("The saved mobile access token is invalid.");
            }
            Ok(existing)
        }
        Err(error) => Err(error.into()),
    }
}

/// Select the IPv4 address chosen for the machine's ordinary outbound route.
/// UDP connect only selects a route; it does not send a packet.
pub fn primary_lan_ipv4() -> Option<Ipv4Addr> {
    let socket = UdpSocket::bind((Ipv4Addr::UNSPECIFIED, 0)).ok()?;
    socket.connect((Ipv4Addr::new(192, 0, 2, 1), 9)).ok()?;
    match socket.local_addr().ok()?.ip() {
        IpAddr::V4(address) if !address.is_loopback() && !address.is_unspecified() => Some(address),
        _ => None,
    }
}

#[derive(Debug, Clone)]
pub struct ServeOptions {
    pub host: IpAddr,
    pub port: u16,
    pub public_url: Option<Url>,
    pub name: String,
    pub token: String,
}

impl ServeOptions {
    pub fn parse(args: &[String]) -> anyhow::Result<Self> {
        let mut host = env::var("CREWBOT_SERVER_HOST").unwrap_or_else(|_| DEFAULT_HOST.to_string());
        let mut port = env::var("CREWBOT_SERVER_PORT")
            .ok()
            .map(|value| value.parse::<u16>())
            .transpose()?
            .unwrap_or(DEFAULT_PORT);
        let mut public_url = env::var("CREWBOT_PUBLIC_URL").ok();

        let mut index = 0;
        while index < args.len() {
            let flag = args[index].as_str();
            let value = args.get(index + 1).ok_or_else(|| {
                anyhow::anyhow!("Missing value for {flag}. Run `crewbot serve --help` for usage.")
            })?;
            match flag {
                "--host" => host = value.clone(),
                "--port" => port = value.parse::<u16>()?,
                "--public-url" => public_url = Some(value.clone()),
                _ => anyhow::bail!(
                    "Unknown server option {flag}. Run `crewbot serve --help` for usage."
                ),
            }
            index += 2;
        }

        let host = host.parse::<IpAddr>().map_err(|_| {
            anyhow::anyhow!(
                "CREWBOT_SERVER_HOST must be an IP address, such as 0.0.0.0 or 127.0.0.1."
            )
        })?;
        let token = match env::var("CREWBOT_SERVER_TOKEN") {
            Ok(token) => token,
            Err(_) => {
                let token_file = env::var("CREWBOT_SERVER_TOKEN_FILE").map_err(|_| {
                    anyhow::anyhow!(
                        "Set CREWBOT_SERVER_TOKEN or CREWBOT_SERVER_TOKEN_FILE before starting server mode."
                    )
                })?;
                std::fs::read_to_string(token_file)?
            }
        };
        let token = token.trim().to_string();
        if token.len() < MIN_TOKEN_LENGTH {
            anyhow::bail!(
                "CREWBOT_SERVER_TOKEN must be at least {MIN_TOKEN_LENGTH} characters. Generate one with `openssl rand -hex 32`."
            );
        }

        let public_url = public_url
            .map(|value| parse_public_url(&value))
            .transpose()?;
        let name = env::var("CREWBOT_SERVER_NAME")
            .ok()
            .map(|value| value.trim().to_string())
            .filter(|value| !value.is_empty())
            .unwrap_or_else(|| "CrewBot Server".to_string());

        Ok(Self {
            host,
            port,
            public_url,
            name,
            token,
        })
    }
}

pub fn parse_public_url(value: &str) -> anyhow::Result<Url> {
    let url = Url::parse(value.trim())?;
    if !matches!(url.scheme(), "http" | "https")
        || url.host_str().is_none()
        || !url.username().is_empty()
        || url.password().is_some()
        || !matches!(url.path(), "" | "/")
        || url.query().is_some()
        || url.fragment().is_some()
    {
        anyhow::bail!(
            "CREWBOT_PUBLIC_URL must be an HTTP(S) origin, for example https://crewbot.example.com."
        );
    }
    Ok(url)
}

pub fn app_origin() -> String {
    if let Ok(configured) = env::var("CREWBOT_PUBLIC_URL") {
        if let Ok(url) = parse_public_url(&configured) {
            return url.origin().ascii_serialization();
        }
    }
    let port = env::var("CREWBOT_SERVER_PORT")
        .ok()
        .or_else(|| env::var("CREWBOT_PORT").ok())
        .and_then(|value| value.parse::<u16>().ok())
        .unwrap_or(DEFAULT_PORT);
    format!("http://127.0.0.1:{port}")
}

/// Origin used by the desktop UI itself. Unlike `app_origin`, this never
/// prefers the public URL configured for a headless server.
pub fn desktop_app_origin() -> String {
    let port = env::var("CREWBOT_PORT")
        .ok()
        .and_then(|value| value.parse::<u16>().ok())
        .unwrap_or(DEFAULT_PORT);
    format!("http://127.0.0.1:{port}")
}

pub fn neon_auth_origin() -> &'static str {
    // Requests to Neon Auth originate from CrewBot's backend process. Keep this
    // on the already trusted loopback origin rather than trusting a forwarded
    // Host header or requiring a registry deployment to edit Neon Auth config.
    "http://127.0.0.1:8787"
}

pub fn server_name() -> String {
    env::var("CREWBOT_SERVER_NAME")
        .ok()
        .map(|value| value.trim().to_string())
        .filter(|value| !value.is_empty())
        .unwrap_or_else(|| "CrewBot Server".to_string())
}

pub fn is_headless() -> bool {
    env::var("CREWBOT_HEADLESS").is_ok_and(|value| value == "1")
}

pub fn instance_id() -> std::io::Result<String> {
    use std::io::{Error, ErrorKind, Write};
    let path = crate::db::config_dir().join("server-id");
    std::fs::create_dir_all(crate::db::config_dir())?;
    match std::fs::read_to_string(&path) {
        Ok(value) => {
            let id = value.trim();
            if uuid::Uuid::parse_str(id).is_err() {
                return Err(Error::new(
                    ErrorKind::InvalidData,
                    "CrewBot server identity file is invalid.",
                ));
            }
            Ok(id.to_string())
        }
        Err(error) if error.kind() == ErrorKind::NotFound => {
            let id = uuid::Uuid::new_v4().to_string();
            let mut file = match std::fs::OpenOptions::new()
                .create_new(true)
                .write(true)
                .open(&path)
            {
                Ok(file) => file,
                Err(error) if error.kind() == ErrorKind::AlreadyExists => {
                    return instance_id();
                }
                Err(error) => return Err(error),
            };
            file.write_all(id.as_bytes())?;
            file.flush()?;
            #[cfg(unix)]
            {
                use std::os::unix::fs::PermissionsExt;
                std::fs::set_permissions(&path, std::fs::Permissions::from_mode(0o600))?;
            }
            Ok(id)
        }
        Err(error) => Err(error),
    }
}

#[derive(Clone, Default)]
pub struct ServerAuth {
    token: Option<Arc<str>>,
}

impl ServerAuth {
    pub fn with_token(token: String) -> Self {
        Self {
            token: Some(Arc::from(token)),
        }
    }
}

pub async fn require_auth(
    State(auth): State<ServerAuth>,
    request: Request,
    next: Next,
) -> Response {
    if request.uri().path() == "/healthz" {
        return next.run(request).await;
    }
    let Some(token) = auth.token.as_deref() else {
        return next.run(request).await;
    };
    if request
        .headers()
        .get(header::AUTHORIZATION)
        .and_then(|value| value.to_str().ok())
        .is_some_and(|authorization| basic_auth_matches(authorization, token))
    {
        return next.run(request).await;
    }

    let mut response = (
        StatusCode::UNAUTHORIZED,
        "CrewBot server authentication is required.",
    )
        .into_response();
    response.headers_mut().insert(
        header::WWW_AUTHENTICATE,
        HeaderValue::from_static("Basic realm=\"CrewBot Server\", charset=\"UTF-8\""),
    );
    response
}

fn basic_auth_matches(authorization: &str, token: &str) -> bool {
    let Some(encoded) = authorization.strip_prefix("Basic ") else {
        return false;
    };
    let Ok(decoded) = STANDARD.decode(encoded) else {
        return false;
    };
    let Ok(credentials) = std::str::from_utf8(&decoded) else {
        return false;
    };
    let Some((username, password)) = credentials.split_once(':') else {
        return false;
    };
    username == "crewbot" && constant_time_equal(password.as_bytes(), token.as_bytes())
}

fn constant_time_equal(left: &[u8], right: &[u8]) -> bool {
    let mut diff = u8::from(left.len() != right.len());
    for index in 0..left.len().max(right.len()) {
        diff |= left.get(index).copied().unwrap_or_default()
            ^ right.get(index).copied().unwrap_or_default();
    }
    diff == 0
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn public_url_accepts_only_an_origin() {
        assert_eq!(
            parse_public_url("https://crewbot.example.com/")
                .unwrap()
                .origin()
                .ascii_serialization(),
            "https://crewbot.example.com"
        );
        for value in [
            "ftp://crewbot.example.com",
            "https://user:secret@crewbot.example.com",
            "https://crewbot.example.com/path",
            "https://crewbot.example.com?token=x",
            "https://crewbot.example.com/#fragment",
        ] {
            assert!(parse_public_url(value).is_err(), "{value}");
        }
    }

    #[test]
    fn basic_auth_requires_the_fixed_user_and_matching_token() {
        let accepted = STANDARD.encode("crewbot:a long random token value");
        let other_user = STANDARD.encode("admin:a long random token value");
        let wrong_token = STANDARD.encode("crewbot:a long random token values");
        assert!(basic_auth_matches(
            &format!("Basic {accepted}"),
            "a long random token value"
        ));
        assert!(!basic_auth_matches(
            &format!("Basic {other_user}"),
            "a long random token value"
        ));
        assert!(!basic_auth_matches(
            &format!("Basic {wrong_token}"),
            "a long random token value"
        ));
        assert!(!basic_auth_matches(
            "Bearer a long random token value",
            "a long random token value"
        ));
    }
}
