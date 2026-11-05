use axum::{extract::Query, response::Json};
use serde::{Deserialize, Serialize};
use std::collections::HashMap;
use std::sync::{Arc, RwLock};

#[derive(Debug, Deserialize)]
pub struct LyricsQuery {
    pub track: Option<String>,
    pub artist: Option<String>,
    pub duration: Option<f64>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct LyricsResponse {
    pub success: bool,
    #[serde(rename = "syncedLyrics")]
    pub synced_lyrics: Option<String>,
    #[serde(rename = "plainLyrics")]
    pub plain_lyrics: Option<String>,
    pub track: String,
    pub artist: String,
}

#[derive(Debug, Deserialize)]
struct LrclibResponse {
    #[serde(rename = "syncedLyrics")]
    synced_lyrics: Option<String>,
    #[serde(rename = "plainLyrics")]
    plain_lyrics: Option<String>,
}

#[derive(Clone)]
pub struct LyricsService {
    client: reqwest::Client,
    cache: Arc<RwLock<HashMap<String, LyricsResponse>>>,
}

impl LyricsService {
    pub fn new() -> Self {
        let client = reqwest::Client::builder()
            .timeout(std::time::Duration::from_secs(6))
            .user_agent("RIZE/1.3.0 (Linux; x86_64)")
            .build()
            .unwrap_or_default();
        Self {
            client,
            cache: Arc::new(RwLock::new(HashMap::new())),
        }
    }

    fn clean_string(s: &str) -> String {
        s.trim().to_string()
    }

    pub async fn fetch_lyrics(&self, q: LyricsQuery) -> LyricsResponse {
        let raw_track = q.track.as_deref().unwrap_or("").trim();
        let raw_artist = q.artist.as_deref().unwrap_or("").trim();

        if raw_track.is_empty() {
            return LyricsResponse {
                success: false,
                synced_lyrics: None,
                plain_lyrics: None,
                track: raw_track.to_string(),
                artist: raw_artist.to_string(),
            };
        }

        let cache_key = format!("{}|{}", raw_track.to_lowercase(), raw_artist.to_lowercase());
        if let Ok(c) = self.cache.read() {
            if let Some(cached) = c.get(&cache_key) {
                return cached.clone();
            }
        }

        // Clean featuring tokens from title
        let clean_track = Self::clean_string(raw_track);
        let clean_artist = Self::clean_string(raw_artist);

        // 1. Direct GET request to LRCLIB
        let mut get_url = format!(
            "https://lrclib.net/api/get?track_name={}&artist_name={}",
            urlencoding::encode(&clean_track),
            urlencoding::encode(&clean_artist)
        );
        if let Some(dur) = q.duration {
            if dur > 0.0 {
                get_url.push_str(&format!("&duration={}", dur.round() as u64));
            }
        }

        if let Ok(res) = self.client.get(&get_url).send().await {
            if res.status().is_success() {
                if let Ok(data) = res.json::<LrclibResponse>().await {
                    let has_synced = data.synced_lyrics.as_ref().map_or(false, |s| !s.trim().is_empty());
                    let has_plain = data.plain_lyrics.as_ref().map_or(false, |s| !s.trim().is_empty());
                    if has_synced || has_plain {
                        let result = LyricsResponse {
                            success: true,
                            synced_lyrics: data.synced_lyrics,
                            plain_lyrics: data.plain_lyrics,
                            track: raw_track.to_string(),
                            artist: raw_artist.to_string(),
                        };
                        if let Ok(mut c) = self.cache.write() {
                            c.insert(cache_key, result.clone());
                        }
                        return result;
                    }
                }
            }
        }

        // 2. Search fallback
        let search_url = format!(
            "https://lrclib.net/api/search?q={}",
            urlencoding::encode(&format!("{} {}", clean_artist, clean_track).trim())
        );

        if let Ok(res) = self.client.get(&search_url).send().await {
            if res.status().is_success() {
                if let Ok(items) = res.json::<Vec<LrclibResponse>>().await {
                    for item in items {
                        let has_synced = item.synced_lyrics.as_ref().map_or(false, |s| !s.trim().is_empty());
                        let has_plain = item.plain_lyrics.as_ref().map_or(false, |s| !s.trim().is_empty());
                        if has_synced || has_plain {
                            let result = LyricsResponse {
                                success: true,
                                synced_lyrics: item.synced_lyrics,
                                plain_lyrics: item.plain_lyrics,
                                track: raw_track.to_string(),
                                artist: raw_artist.to_string(),
                            };
                            if let Ok(mut c) = self.cache.write() {
                                c.insert(cache_key, result.clone());
                            }
                            return result;
                        }
                    }
                }
            }
        }

        LyricsResponse {
            success: false,
            synced_lyrics: None,
            plain_lyrics: None,
            track: raw_track.to_string(),
            artist: raw_artist.to_string(),
        }
    }
}

pub async fn handle_lyrics(
    axum::extract::State(service): axum::extract::State<LyricsService>,
    Query(q): Query<LyricsQuery>,
) -> Json<LyricsResponse> {
    let resp = service.fetch_lyrics(q).await;
    Json(resp)
}
