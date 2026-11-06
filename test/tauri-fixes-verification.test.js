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

  await t.test('5. Track row and list layout prevents 1-letter truncation bug in WebKitGTK', () => {
    const css = fs.readFileSync(path.join(root, 'src/styles.css'), 'utf8');

    assert.ok(css.includes('.track-row-info {\n  display: flex;\n  flex-direction: column;\n  align-items: stretch;'), 'track-row-info must stretch children horizontally');
    assert.ok(css.includes('.track-row-title {\n  display: block;\n  width: 100%;'), 'track-row-title must have width: 100%');
    assert.ok(css.includes('.track-row-artist {\n  display: block;\n  width: 100%;'), 'track-row-artist must have width: 100% and not fit-content');
    assert.ok(css.includes('.track-row-duration {\n  font-size: calc(12px * var(--font-scale, 1));\n  color: var(--md-sys-color-outline);\n  flex-shrink: 0;\n  font-variant-numeric: tabular-nums;\n  margin-left: auto;'), 'track-row-duration must have margin-left: auto');
  });

  await t.test('6. Virtual scrolling performance eliminates per-row canvas color calculation stalls', () => {
    const appJs = fs.readFileSync(path.join(root, 'src/app.js'), 'utf8');

    assert.ok(!appJs.includes('getCoverDominantColors(colorSource).then'), 'createTrackRow must not invoke getCoverDominantColors per row on virtual scroll');
    assert.ok(appJs.includes('highlightPlayingRow(container);'), 'renderChunk must pass container to highlightPlayingRow to avoid full-document thrashing');
    assert.ok(appJs.includes('function highlightPlayingRow(targetContainer = null)'), 'highlightPlayingRow must accept targetContainer for scoped updates');
  });

  await t.test('7. Google Sign-In routes to native desktop loopback and avoids popup-blocked in WebKitGTK', () => {
    const fbClient = fs.readFileSync(path.join(root, 'src/firebase-client.js'), 'utf8');

    assert.ok(fbClient.includes('function getBackendBaseUrl()'), 'firebase-client.js must define getBackendBaseUrl helper');
    assert.ok(fbClient.includes('${getBackendBaseUrl()}/api/auth/google'), 'signInWithGoogle must request backend OAuth endpoint via getBackendBaseUrl');
    assert.ok(fbClient.includes('if (!isDesktop && window.firebase?.auth?.GoogleAuthProvider)'), 'signInWithPopup must be guarded against running in desktop environments');
  });

  await t.test('8. Artist search candidate scoring and Deezer placeholder detection are enforced', () => {
    const artistRs = fs.readFileSync(path.join(root, 'src-tauri/src/server/artist.rs'), 'utf8');
    const appJs = fs.readFileSync(path.join(root, 'src/app.js'), 'utf8');

    assert.ok(artistRs.includes('score_artist_candidate'), 'artist.rs must define score_artist_candidate function');
    assert.ok(artistRs.includes('is_deezer_placeholder_avatar'), 'artist.rs must detect Deezer placeholder images');
    assert.ok(appJs.includes('1a93a1a317e2383aeae098261b38bc38'), 'app.js fetchArtistCardForSearch must filter default Deezer placeholder hash');
  });

  await t.test('9. Playlist header play button is nested in action bar to prevent overlap with delete button', () => {
    const html = fs.readFileSync(path.join(root, 'src/index.html'), 'utf8');
    const css = fs.readFileSync(path.join(root, 'src/styles.css'), 'utf8');

    // #btn-play-playlist must be inside .playlist-actions
    const actionsIdx = html.indexOf('<div class="action-bar playlist-actions">');
    const playBtnIdx = html.indexOf('id="btn-play-playlist"');
    const deleteBtnIdx = html.indexOf('id="btn-delete-playlist"');

    assert.ok(actionsIdx !== -1 && playBtnIdx > actionsIdx && deleteBtnIdx > playBtnIdx, 'Play button must be inside playlist-actions before delete button');
    assert.ok(css.includes('.playlist-actions {\n  display: flex !important;\n  align-items: center !important;\n  gap: 14px !important;\n  margin-top: 14px !important;\n  flex-wrap: wrap !important;'), 'playlist-actions must have flex-wrap and gap');
  });

  await t.test('10. Bottom playbar layout uses flexible columns and unmasked marquee text', () => {
    const css = fs.readFileSync(path.join(root, 'src/styles.css'), 'utf8');

    assert.ok(css.includes('.playbar {\n  grid-template-columns: minmax(0, 1.2fr) auto minmax(0, 1fr) !important;'), 'playbar must use flexible minmax(0, ...) columns');
    assert.ok(css.includes('.track-title-marquee {\n  white-space: nowrap;\n  overflow: hidden;\n  text-overflow: ellipsis;'), 'track-title-marquee must have ellipsis');
  });
});
