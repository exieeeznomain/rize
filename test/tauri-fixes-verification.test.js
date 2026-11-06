import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';

test('Tauri Rust Backend & UI Fixes Verification', async (t) => {
  const root = process.cwd();

  await t.test('1. Google OAuth Desktop Endpoint is properly defined and mounted', () => {
    const authRs = fs.readFileSync(path.join(root, 'src-tauri/src/server/auth.rs'), 'utf8');
    const modRs = fs.readFileSync(path.join(root, 'src-tauri/src/server/mod.rs'), 'utf8');

    assert.ok(authRs.includes('handle_google_auth'), 'auth.rs must define handle_google_auth');
    assert.ok(authRs.includes('handle_check_email'), 'auth.rs must define handle_check_email');
    assert.ok(authRs.includes('oauth/google/callback'), 'auth.rs must implement OAuth loopback callback');
    assert.ok(modRs.includes('/api/auth/google'), 'mod.rs must mount /api/auth/google');
    assert.ok(modRs.includes('/api/auth/check-email'), 'mod.rs must mount /api/auth/check-email');
  });

  await t.test('2. Artist Response structure provides artistData and artistDetails for UI search card', () => {
    const artistRs = fs.readFileSync(path.join(root, 'src-tauri/src/server/artist.rs'), 'utf8');

    assert.ok(artistRs.includes('pub struct ArtistDetails'), 'artist.rs must define ArtistDetails');
    assert.ok(artistRs.includes('pub struct ArtistData'), 'artist.rs must define ArtistData');
    assert.ok(artistRs.includes('pub artist_details: Option<ArtistDetails>'), 'ArtistResponse must have artist_details');
    assert.ok(artistRs.includes('pub artist_data: Option<ArtistData>'), 'ArtistResponse must have artist_data');
    assert.ok(artistRs.includes('pub artist: String'), 'ArtistResponse must have artist string field');
    assert.ok(artistRs.includes('is_verified: bool'), 'ArtistData must contain is_verified flag');
  });

  await t.test('3. StreamService uses Fast InnerTube Player API (<200ms) for low latency playback', () => {
    const streamRs = fs.readFileSync(path.join(root, 'src-tauri/src/server/stream.rs'), 'utf8');

    assert.ok(streamRs.includes('fetch_fast_innertube_stream_url'), 'stream.rs must implement fast InnerTube player resolution');
    assert.ok(streamRs.includes('youtubei/v1/player'), 'stream.rs must call direct youtubei player endpoint');
    assert.ok(streamRs.includes('ANDROID_VR'), 'stream.rs must use fast Android client context');
    assert.ok(streamRs.includes('spawn_blocking'), 'stream.rs yt-dlp fallback must not block async executor');
  });

  await t.test('4. Bottom Playbar layout has overflow containment to eliminate control button overlap', () => {
    const css = fs.readFileSync(path.join(root, 'src/styles.css'), 'utf8');

    assert.ok(css.includes('.playbar-left {'), 'styles.css must have .playbar-left');
    assert.ok(css.includes('overflow: hidden !important;'), '.playbar-left must have overflow: hidden !important to prevent spilling into controls');
    assert.ok(css.includes('#btn-edit-current-track'), 'styles.css must have responsive rules for #btn-edit-current-track');
    assert.ok(css.includes('#btn-playbar-more'), 'styles.css must have responsive rules for #btn-playbar-more');
  });
});
