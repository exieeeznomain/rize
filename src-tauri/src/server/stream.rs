use axum::{
    extract::Query,
    response::{IntoResponse, Redirect, Response},
    http::StatusCode,
};
use serde::{Deserialize, Serialize};
use std::path::PathBuf;
use std::process::Command;

#[derive(Debug, Deserialize)]
pub struct StreamQuery {
    pub id: Option<String>,
    pub engine: Option<String>,
    pub title: Option<String>,
    pub artist: Option<String>,
}

#[derive(Debug, Serialize)]
pub struct StreamInfoResponse {
    pub success: bool,
    pub id: String,
    pub url: String,
    pub format: String,
}

#[derive(Clone)]
pub struct StreamService {
    client: reqwest::Client,
}

impl StreamService {
    pub fn new() -> Self {
        let client = reqwest::Client::builder()
            .timeout(std::time::Duration::from_secs(12))
            .user_agent("Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
            .build()
            .unwrap_or_default();
        Self { client }
    }

    fn find_ytdlp() -> PathBuf {
        let bin_name = if cfg!(windows) { "yt-dlp.exe" } else { "yt-dlp" };
        let candidates = [
            PathBuf::from("bin").join(bin_name),
            PathBuf::from("../bin").join(bin_name),
            PathBuf::from("/usr/bin").join(bin_name),
            PathBuf::from("/usr/local/bin").join(bin_name),
        ];

        for c in candidates {
            if c.exists() {
                return c;
            }
        }
        PathBuf::from(bin_name)
    }

    pub fn resolve_youtube_stream_url(&self, video_id: &str) -> Option<String> {
        let ytdlp = Self::find_ytdlp();
        let target_url = format!("https://www.youtube.com/watch?v={}", video_id);

        let output = Command::new(&ytdlp)
            .args(["-g", "-f", "bestaudio/best", "--no-warnings", &target_url])
            .output()
            .ok()?;

        if output.status.success() {
            let out = String::from_utf8_lossy(&output.stdout).trim().to_string();
            if let Some(first_url) = out.lines().next() {
                if first_url.starts_with("http") {
                    return Some(first_url.to_string());
                }
            }
        }
        None
    }

    pub async fn resolve_soundcloud_stream_url(&self, sc_id: &str) -> Option<String> {
        let numeric_id = sc_id.trim_start_matches("sc_");
        // Public SoundCloud client ID
        let client_id = "a3dd183a579fc1b8bbf880aa0f3fd6b1";
        let meta_url = format!(
            "https://api-v2.soundcloud.com/tracks/{}?client_id={}",
            numeric_id, client_id
        );

        let resp = self.client.get(&meta_url).send().await.ok()?;
        let val: serde_json::Value = resp.json().await.ok()?;
        let trans = val["media"]["transcodings"].as_array()?;

        // Pick progressive mp3 or hls
        for t in trans {
            let protocol = t["format"]["protocol"].as_str().unwrap_or("");
            if protocol == "progressive" || protocol == "hls" {
                if let Some(stream_url) = t["url"].as_str() {
                    let sub_res = self.client
                        .get(&format!("{}?client_id={}", stream_url, client_id))
                        .send()
                        .await
                        .ok()?;
                    let sub_val: serde_json::Value = sub_res.json().await.ok()?;
                    if let Some(final_url) = sub_val["url"].as_str() {
                        return Some(final_url.to_string());
                    }
                }
            }
        }
        None
    }
}

pub async fn handle_stream(
    axum::extract::State(service): axum::extract::State<StreamService>,
    Query(q): Query<StreamQuery>,
) -> Response {
    let id = q.id.as_deref().unwrap_or("").trim();
    if id.is_empty() {
        return (StatusCode::BAD_REQUEST, "Missing track id").into_response();
    }

    if id.starts_with("sc_") {
        if let Some(direct_url) = service.resolve_soundcloud_stream_url(id).await {
            return Redirect::temporary(&direct_url).into_response();
        }
    } else {
        if let Some(direct_url) = service.resolve_youtube_stream_url(id) {
            return Redirect::temporary(&direct_url).into_response();
        }
    }

    (StatusCode::NOT_FOUND, "Failed to resolve stream").into_response()
}

pub async fn handle_stream_info(
    axum::extract::State(service): axum::extract::State<StreamService>,
    Query(q): Query<StreamQuery>,
) -> Response {
    let id = q.id.as_deref().unwrap_or("").trim();
    if id.is_empty() {
        return (StatusCode::BAD_REQUEST, "Missing track id").into_response();
    }

    let url_opt = if id.starts_with("sc_") {
        service.resolve_soundcloud_stream_url(id).await
    } else {
        service.resolve_youtube_stream_url(id)
    };

    match url_opt {
        Some(url) => axum::response::Json(StreamInfoResponse {
            success: true,
            id: id.to_string(),
            url,
            format: "audio".to_string(),
        }).into_response(),
        None => (StatusCode::NOT_FOUND, "Failed to resolve stream info").into_response(),
    }
}

#[derive(Debug, Serialize)]
pub struct EngineStatusResponse {
    #[serde(rename = "hasAudius")]
    pub has_audius: bool,
    #[serde(rename = "activeEngine")]
    pub active_engine: String,
    pub badge: String,
    pub bitrate: u32,
    pub message: String,
}

pub async fn handle_engine_status() -> axum::response::Json<EngineStatusResponse> {
    axum::response::Json(EngineStatusResponse {
        has_audius: false,
        active_engine: "ytdlp-hq".to_string(),
        badge: "OPUS HQ 256K".to_string(),
        bitrate: 256,
        message: "Аудио-движок: yt-dlp Opus HQ (256 kbps)".to_string(),
    })
}

#[derive(Debug, Serialize)]
pub struct AudioOutputInfoResponse {
    pub name: String,
    #[serde(rename = "isBluetooth")]
    pub is_bluetooth: bool,
    pub battery: Option<u32>,
}

pub async fn handle_audio_output_info() -> axum::response::Json<AudioOutputInfoResponse> {
    axum::response::Json(AudioOutputInfoResponse {
        name: "Системный вывод".to_string(),
        is_bluetooth: false,
        battery: None,
    })
}

#[derive(Debug, Deserialize)]
pub struct LocalMediaQuery {
    pub file: Option<String>,
    pub path: Option<String>,
}

pub async fn handle_local_media(
    Query(q): Query<LocalMediaQuery>,
) -> Response {
    let raw = q.file.or(q.path).unwrap_or_default();
    let mut file_path = raw.trim().to_string();
    if file_path.starts_with("file://") {
        file_path = file_path.trim_start_matches("file://").to_string();
    }
    if file_path.is_empty() {
        return (StatusCode::BAD_REQUEST, "Missing file path").into_response();
    }
    let p = std::path::Path::new(&file_path);
    if !p.exists() || !p.is_file() {
        return (StatusCode::NOT_FOUND, "File not found").into_response();
    }

    match tokio::fs::read(p).await {
        Ok(bytes) => {
            let mime = match p.extension().and_then(|e| e.to_str()).unwrap_or("").to_lowercase().as_str() {
                "jpg" | "jpeg" => "image/jpeg",
                "png" => "image/png",
                "webp" => "image/webp",
                "gif" => "image/gif",
                "mp3" => "audio/mpeg",
                "flac" => "audio/flac",
                "wav" => "audio/wav",
                "mp4" => "video/mp4",
                "webm" => "video/webm",
                _ => "application/octet-stream",
            };
            (
                [
                    (axum::http::header::CONTENT_TYPE, mime),
                    (axum::http::header::CACHE_CONTROL, "no-cache, must-revalidate"),
                ],
                bytes,
            ).into_response()
        }
        Err(_) => (StatusCode::INTERNAL_SERVER_ERROR, "Failed to read file").into_response(),
    }
}
