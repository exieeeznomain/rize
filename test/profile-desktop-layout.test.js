const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const test = require('node:test');

test('Profile desktop and responsive layout sizing and constraints', () => {
  const root = path.join(__dirname, '..');
  const stylesCss = fs.readFileSync(path.join(root, 'src/styles.css'), 'utf8');
  const indexHtml = fs.readFileSync(path.join(root, 'src/index.html'), 'utf8');

  // 1. Profile avatar circle & wrapper strictly constrained (never unconstrained / huge)
  assert.match(
    stylesCss,
    /#profile-overlay\s+\.m3p-avatar-circle[\s\S]*?width:\s*112px\s*!important/
  );
  assert.match(
    stylesCss,
    /#profile-overlay\s+\.m3p-avatar-circle[\s\S]*?height:\s*112px\s*!important/
  );
  assert.match(
    stylesCss,
    /#profile-overlay\s+\.m3p-avatar-circle[\s\S]*?max-width:\s*112px\s*!important/
  );
  assert.match(
    stylesCss,
    /#profile-overlay\s+\.m3p-avatar-circle[\s\S]*?max-height:\s*112px\s*!important/
  );

  // 2. Profile avatar image constrained to 100% of circle with border-radius: 50%
  assert.match(
    stylesCss,
    /#profile-overlay\s+\.m3p-avatar-img[\s\S]*?border-radius:\s*50%\s*!important/
  );

  // 3. Responsive 760px window constrains avatar to 96px
  assert.match(
    stylesCss,
    /@media\s*\(max-width:\s*760px\)[\s\S]*?\.m3p-avatar-circle[\s\S]*?width:\s*96px\s*!important/
  );

  // 4. Hero card is centered and styled cleanly
  assert.match(
    stylesCss,
    /#profile-overlay\s+\.m3p-hero-card\s*\{[\s\S]*?display:\s*flex\s*!important;[\s\S]*?align-items:\s*center\s*!important/
  );

  // 5. Favorite track card has clean layout with right-aligned play button
  assert.match(
    stylesCss,
    /#profile-overlay\s+\.m3p-fav-card\s*\{[\s\S]*?display:\s*flex\s*!important;[\s\S]*?align-items:\s*center\s*!important/
  );
  assert.match(
    stylesCss,
    /#profile-overlay\s+\.m3p-fav-play-btn\s*\{[\s\S]*?width:\s*40px\s*!important/
  );

  // 6. Profile container has max-width
  assert.match(
    stylesCss,
    /#profile-overlay\s+\.pv-container\s*\{[\s\S]*?max-width:\s*760px\s*!important/
  );

  // 7. HTML elements exist
  assert.ok(indexHtml.includes('id="profile-avatar-wrapper"'));
  assert.ok(indexHtml.includes('id="profile-avatar-image"'));
  assert.ok(indexHtml.includes('class="m3p-hero-card"'));
  assert.ok(indexHtml.includes('class="m3p-fav-card"'));

  // 8. Top bar is aligned inside container, avoiding edge stretching
  assert.match(
    indexHtml,
    /<div id="profile-v1" class="pv1 m3p">[\s\S]*?<div class="pv-container">[\s\S]*?<div class="pv-topbar">/
  );
  assert.match(
    stylesCss,
    /#profile-overlay\s+\.pv-topbar\s*\{[\s\S]*?max-width:\s*100%\s*!important;/
  );

  // 9. Display none overrides prevent overlapping elements in pinned track & playlist empty states
  assert.match(
    stylesCss,
    /#profile-overlay #profile-fav-track-content\[style\*="display: none"\][\s\S]*?display:\s*none\s*!important;/
  );
  assert.match(
    stylesCss,
    /#profile-overlay \.m3p-pl-empty\s*\{[\s\S]*?display:\s*grid\s*!important;/
  );
});
