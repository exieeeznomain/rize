const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

test('Fullscreen / TV Karaoke Player Half-Window Layout Verification', async (t) => {
  const stylesPath = path.join(__dirname, '..', 'src', 'styles.css');
  const styles = fs.readFileSync(stylesPath, 'utf8');

  await t.test('1. When lyrics are active, 50% window (< 1024px) keeps 2-column row layout (no vertical tower squashing lyrics)', () => {
    assert.match(
      styles,
      /\.tv-karaoke:not\(\.tv-player-centered\):not\(\.tv-nolyrics\)\s+\.tv-karaoke-layout\s*\{[^}]*flex-direction:\s*row\s*!important/
    );
  });

  await t.test('2. When lyrics are active, .tv-side is compact and proportional in half-window', () => {
    assert.match(
      styles,
      /\.tv-karaoke:not\(\.tv-player-centered\):not\(\.tv-nolyrics\)\s+\.tv-side\s*\{[^}]*width:\s*clamp\(160px,\s*24vw,\s*240px\)\s*!important/
    );
  });

  await t.test('2b. Cover artwork is made noticeably smaller in 50% window', () => {
    assert.match(
      styles,
      /\.tv-karaoke:not\(\.tv-player-centered\):not\(\.tv-nolyrics\)\s+\.tv-cover-container\s*\{[^}]*width:\s*clamp\(110px,\s*15vw,\s*170px\)\s*!important/
    );
  });

  await t.test('3. When lyrics are active, .tv-karaoke-content gets full height flex: 1 for smooth lyrics scrolling', () => {
    assert.match(
      styles,
      /\.tv-karaoke:not\(\.tv-player-centered\):not\(\.tv-nolyrics\)\s+\.tv-karaoke-content\s*\{[^}]*flex:\s*1\s*!important/
    );
  });

  await t.test('4. Player-centered mode (lyrics hidden) remains properly centered in column mode', () => {
    assert.match(
      styles,
      /\.tv-karaoke\.tv-player-centered\s+\.tv-karaoke-layout[^}]*\{[^}]*flex-direction:\s*column\s*!important/
    );
  });

  await t.test('5. Opening fullscreen player from cover defaults to showing lyrics', () => {
    const appPath = path.join(__dirname, '..', 'src', 'app.js');
    const app = fs.readFileSync(appPath, 'utf8');
    assert.match(app, /coverContainerEl\.addEventListener\('click'[\s\S]*?openTvKaraoke\(true\)/);
    assert.match(app, /if \(forceShowLyrics === true \|\| forceShowLyrics === undefined\)/);
  });
});
