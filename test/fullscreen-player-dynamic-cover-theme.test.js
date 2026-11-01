import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);

test('Fullscreen Player dynamic cover theme and 50% window alignment verification', async (t) => {
  const root = path.join(__dirname, '..');
  const stylesCss = fs.readFileSync(path.join(root, 'src/styles.css'), 'utf8');
  const indexHtml = fs.readFileSync(path.join(root, 'src/index.html'), 'utf8');
  const appJs = fs.readFileSync(path.join(root, 'src/app.js'), 'utf8');

  await t.test('1. Fullscreen player CSS variables support dynamic cover adaptation', () => {
    // Check .tv-karaoke variables
    assert.match(stylesCss, /--pri:\s*var\(--tvk-accent,/);
    assert.match(stylesCss, /--on-pri:\s*var\(--tvk-on-accent,/);
    assert.match(stylesCss, /--sec-c:\s*var\(--tvk-sec,/);
    assert.match(stylesCss, /--on-sec-c:\s*var\(--tvk-on-sec,/);

    // Check ambient mesh orbs use dynamic variables
    assert.match(stylesCss, /\.tv-karaoke \.bg i:nth-child\(1\)\s*\{[^}]*background:\s*var\(--tvk-orb-1,/);
    assert.match(stylesCss, /\.tv-karaoke \.bg i:nth-child\(2\)\s*\{[^}]*background:\s*var\(--tvk-orb-2,/);
    assert.match(stylesCss, /\.tv-karaoke \.bg i:nth-child\(3\)\s*\{[^}]*background:\s*var\(--tvk-orb-3,/);
    assert.match(stylesCss, /\.tv-karaoke \.bg i\s*\{[^}]*transition:\s*background 0\.8s ease;/);
  });

  await t.test('2. applyTvKaraokeCoverTheme is implemented and wired in app.js', () => {
    // Function exists in app.js
    assert.match(appJs, /async function applyTvKaraokeCoverTheme\(coverUrl\)/);
    // Analyzes cover using analyzeCover
    assert.match(appJs, /analysis = await analyzeCover\(coverUrl\)/);
    // Sets CSS variables on tv-karaoke
    assert.match(appJs, /tvEl\.style\.setProperty\('--tvk-accent'/);
    assert.match(appJs, /tvEl\.style\.setProperty\('--tvk-on-accent'/);
    assert.match(appJs, /tvEl\.style\.setProperty\('--tvk-sec'/);
    assert.match(appJs, /tvEl\.style\.setProperty\('--tvk-orb-1'/);
    assert.match(appJs, /tvEl\.style\.setProperty\('--tvk-orb-2'/);
    assert.match(appJs, /tvEl\.style\.setProperty\('--tvk-orb-3'/);
    // Called when candidate loads and on fallback
    assert.match(appJs, /applyTvKaraokeCoverTheme\(candidateUrl\)/);
    assert.match(appJs, /applyTvKaraokeCoverTheme\(thumbCandidates\[0\]\)/);
    assert.match(appJs, /applyTvKaraokeCoverTheme\(null\)/);
    // Exported on window
    assert.match(appJs, /window\.applyTvKaraokeCoverTheme = applyTvKaraokeCoverTheme;/);
  });

  await t.test('3. Controls, seek bar, and volume slider use --pri from album cover', () => {
    // Play button uses --pri
    assert.match(stylesCss, /\.tvk-controls \.play\s*\{[^}]*background:\s*var\(--pri,/);
    assert.match(stylesCss, /\.tvk-controls \.btn-play-pause\s*\{[^}]*background:\s*var\(--pri,/);
    // Prev / Next tonal buttons use --sec-c
    assert.match(stylesCss, /\.tvk-controls \.tonal\s*\{[^}]*background:\s*var\(--sec-c,/);
    // Seek bar track fill and thumb use --pri
    assert.match(stylesCss, /\.tv-karaoke input\[type=range\]::-webkit-slider-runnable-track\s*\{[^}]*var\(--pri,/);
    assert.match(stylesCss, /\.tv-karaoke input\[type=range\]::-webkit-slider-thumb\s*\{[^}]*background:\s*var\(--pri,/);
    // Volume slider track fill and thumb use --pri
    assert.match(stylesCss, /\.tv-karaoke \.slim::-webkit-slider-runnable-track\s*\{[^}]*var\(--pri,/);
    assert.match(stylesCss, /\.tv-karaoke \.slim::-webkit-slider-thumb\s*\{[^}]*background:\s*var\(--pri,/);
  });

  await t.test('4. Timeline bar and volume bar have identical 320px max-width and centered margins', () => {
    // Timeline bar styling
    assert.match(stylesCss, /\.tvk-timeline-bar\s*\{[^}]*max-width:\s*320px\s*!important/);
    assert.match(stylesCss, /\.tvk-timeline-bar\s*\{[^}]*margin:\s*4px auto 0 auto\s*!important/);
    assert.match(stylesCss, /\.tvk-timeline-bar\s*\{[^}]*display:\s*flex\s*!important/);
    assert.match(stylesCss, /\.tvk-timeline-bar\s*\{[^}]*flex-direction:\s*column\s*!important/);

    // Volume bar styling
    assert.match(stylesCss, /\.tvk-volume-bar\s*\{[^}]*max-width:\s*320px\s*!important/);
    assert.match(stylesCss, /\.tvk-volume-bar\s*\{[^}]*margin:\s*2px auto 0 auto\s*!important/);
    assert.match(stylesCss, /\.tvk-volume-bar\s*\{[^}]*justify-content:\s*center\s*!important/);

    // Centered / no-lyrics mode has identical max-width
    assert.match(stylesCss, /\.tv-karaoke\.tv-player-centered \.tvk-timeline-bar,[^}]*max-width:\s*320px\s*!important/);
    assert.match(stylesCss, /\.tv-karaoke\.tv-player-centered \.tvk-volume-bar,[^}]*max-width:\s*320px\s*!important/);

    // No leftover clamp duplicate that broke 50% width windows
    assert.doesNotMatch(stylesCss, /\.tvk-timeline-bar\s*\{[^}]*max-width:\s*clamp\(260px,\s*24vw/);
  });

  await t.test('5. Symmetrical volume icons ensure volume slider track is centered with seek bar', () => {
    // Both left mute button and right speaker icon have 32px footprint
    assert.match(stylesCss, /\.tvk-volume-bar \.tvk-icon-btn\s*\{[^}]*width:\s*32px\s*!important/);
    assert.match(stylesCss, /\.tvk-volume-bar > svg:last-child\s*\{[^}]*width:\s*32px\s*!important/);
  });
});
