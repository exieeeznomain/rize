// All four players keep their native buttons, scrubbers and accessibility labels.
// Save centres relative to the viewport so a layout survives font and size changes.
(() => {
  'use strict';
  const bridge = window.RizePlayerBridge;
  const shell = document.querySelector('#fullPlayer, #playerShell');
  const pieces = new Map();
  function register(key, label, selectors, kind = 'action') {
    const el = shell.querySelector(selectors);
    if (!el) return;
    el.dataset.piece = key;
    el.dataset.kind = kind;
    pieces.set(key, { el, label, kind });
  }
  register('cover', 'Обложка', '#artworkFrame,#fpArtworkWrap,#artWrapper', 'cover');
  register('back', 'Свернуть', '#btnCollapse,.drag-handle,.fp-drag-handle');
  register('heading', 'Заголовок', '#topTitle,#contextSub', 'label');
  register('note', 'Значок ноты', '.note-badge-row svg', 'label');
  register('album', 'Альбом', '#albumName', 'label');
  register('title', 'Трек', '#mainTitle,#fpTitle,#trackTitle', 'label');
  register('artist', 'Исполнитель', '#mainArtist,#fpArtist,#trackArtist', 'label');
  register('like', 'Избранное', '#mainFavBtn,#fpLikeBtn,#btnLike');
  register('menu', 'Меню', '#mainMoreBtn,#fpMenuBtn,#btnMore');
  register('progress', 'Прогресс', '#scrubberWrap,#fpProgressBar,#progressHitarea,#waveContainer', 'bar');
  register('elapsed', 'Прошло', '#elapsedTime,#fpCurrentTime,#timeElapsed', 'label');
  register('remaining', 'Длительность', '#remainingTime,#fpTotalTime,#timeDuration', 'label');
  register('format', 'Формат', '#codecBadge,#fpFormatBadge', 'label');
  register('prev', 'Назад', '#prevBtn,#fpPrevBtn,#btnPrev');
  register('play', 'Пауза / пуск', '#playPauseBtn,#fpMainPlayBtn,#btnPlayPause');
  register('next', 'Вперёд', '#nextBtn,#fpNextBtn,#btnNext');
  register('shuffle', 'Перемешать', '#btnShuffle');
  register('repeat', 'Повтор', '#btnRepeat');
  register('lyrics', 'Текст песни', '#dockLyricsBtn,#btnLyrics,#fpBottomPill');
  register('eq', 'Эквалайзер', '#dockEqBtn,#btnEqTop,#btnEqualizerQuick');
  register('queue', 'Очередь', '#dockQueueBtn,#btnQueue');
  const styles = {
    default: 'Исходный',
    apple: 'Apple Music',
    pixel: 'Pixel',
    spotisy: 'Spotisy',
    rize: 'RIZE',
  };
  const shapes = {
    default: 'По умолчанию',
    square: 'Квадрат',
    round: 'Скругление',
    disc: 'Круг',
    diamond: 'Ромб',
    octagon: 'Восемь граней',
  };
  const backgrounds = {
    default: 'Фон дизайна',
    blur: 'Размытие обложки',
    black: 'Чёрный',
    dusk: 'Закат',
    ocean: 'Океан',
    mint: 'Мята',
  };
  const gradients = {
    black: '#000',
    dusk: 'radial-gradient(at 25% 20%,#97475e,#381e47 50%,#100d17)',
    ocean: 'radial-gradient(at 72% 15%,#315e93,#1a264e 50%,#070b1b)',
    mint: 'radial-gradient(at 35% 30%,#266b62,#0e3036 55%,#071214)',
  };
  const cuts = {
    disc: 'circle(closest-side)',
    square: 'inset(var(--crop-y) var(--crop-x))',
    round: 'inset(var(--crop-y) var(--crop-x) round 12%)',
    diamond: 'polygon(50% 0,100% 50%,50% 100%,0 50%)',
    octagon: 'polygon(27% 0,73% 0,100% 27%,100% 73%,73% 100%,27% 100%,0 73%,0 27%)',
  };
  const clamp = (n, lo, hi) => Math.max(lo, Math.min(hi, n));
  const centre = r => ({ x: r.left + r.width / 2, y: r.top + r.height / 2 });
  let layout = {};
  try {
    layout = JSON.parse(bridge?.loadLayout?.(location.href) || '{}') || {};
  } catch {}
  // Older versions labelled RIZE's lyrics shortcut as the queue.
  if (shell.id === 'fullPlayer' && layout.queue && !layout.lyrics) {
    layout.lyrics = layout.queue;
    delete layout.queue;
  }
  const initial = JSON.stringify(layout);
  let editor,
    selected = 'cover',
    drag;
  const history = [];
  const rect = key => (pieces.get(key)?.el || shell).getBoundingClientRect();
  const mainView = () =>
    !shell.classList.contains('lyrics-open') &&
    (!shell.dataset.mode || shell.dataset.mode === 'artwork') &&
    (!shell.dataset.view || shell.dataset.view === 'player');

  const design =
    shell.id === 'fullPlayer'
      ? 'rize'
      : shell.hasAttribute('data-view')
        ? 'apple'
        : shell.querySelector('#waveCanvas')
          ? 'pixel'
          : 'spotisy';
  const skins = window.playerSkins;
  const available = key =>
    Object.fromEntries(
      Object.entries(styles).filter(
        ([id]) => id === 'default' || Object.prototype.hasOwnProperty.call(skins[id], key)
      )
    );
  const progress = pieces.get('progress').el;
  const playback = { playing: false, position: 0, duration: 0, drag: null };
  let lyricLines = [],
    trackTitle = '';
  function syncLine() {
    const button = pieces.get('lyrics')?.el;
    if (button?.dataset.skin !== 'rize') return;
    const line = button.querySelector('.skin-line');
    if (!line) return;
    let value = trackTitle;
    for (const lyric of lyricLines) {
      if (lyric.time > playback.position) break;
      value = lyric.text;
    }
    if (value !== line.textContent) line.textContent = value;
  }
  const afterNative = (name, update) => {
    const original = window[name];
    window[name] = (...args) => {
      original?.(...args);
      update(...args);
    };
  };
  const pixelTokens = {
    pxSurfaceDark: 'surface-dark',
    pxSurfaceDarkHover: 'surface-dark-hover',
    pxBtnSecondary: 'btn-secondary',
    pxBtnSecondaryHover: 'btn-secondary-hover',
    pxAccent: 'accent',
    pxOnAccent: 'on-accent',
    pxTextPrimary: 'text-primary',
    pxTextSecondary: 'text-secondary',
    pxPillBtn: 'pill-btn',
    pxTrackUnplayed: 'track-unplayed',
  };
  afterNative('onNativePaletteUpdate', palette => {
    if (typeof palette === 'string') palette = JSON.parse(palette);
    if (!palette) return;
    for (const [from, to] of Object.entries(pixelTokens)) {
      if (palette[from]) shell.style.setProperty('--skin-pixel--' + to, palette[from]);
    }
    if (palette.spAccent) shell.style.setProperty('--skin-spotisy--spotify-green', palette.spAccent);
  });
  afterNative('onNativePlayStateChange', playing => {
    playback.playing = playing;
    refreshFace('play');
    refreshFace('cover');
    drawProgress();
  });
  afterNative('onNativeMetadataUpdate', payload => {
    if (typeof payload === 'string') payload = JSON.parse(payload);
    if (!payload) return;
    trackTitle = payload.track?.title || '';
    lyricLines = payload.lyrics || [];
    playback.duration = payload.track?.duration || 0;
    playback.position = payload.position || 0;
    syncLine();
    drawProgress();
  });
  afterNative('onNativeProgressUpdate', (position, duration) => {
    playback.position = position;
    syncLine();
    if (duration > 0) playback.duration = duration;
    drawProgress();
  });

  // Hosts update their own SVGs on playback/like changes. Keep those nodes alive
  // for their event handlers, and restore the imported face after an innerHTML update.
  function refreshFace(key) {
    const { el } = pieces.get(key);
    const skin = el.dataset.skin;
    if (!skin) return;
    const active =
      key === 'play' || key === 'cover'
        ? playback.playing
        : el.matches('.is-active,.is-fav,.is-liked,.liked,.active-mode');
    el.toggleAttribute('data-on', active);
    el.toggleAttribute('data-one', el.classList.contains('is-repeat-one'));
    const icons = skins[skin][key];
    const markup = icons?.[active ? 1 : 0] || icons?.[0];
    if (!markup) return;
    let face = el.querySelector(':scope > .skin-face');
    const variant = skin + (active && icons.length > 1 ? '-active' : '');
    if (face?.dataset.variant === variant) return;
    if (!face) {
      face = document.createElement('span');
      face.className = 'skin-face';
      face.setAttribute('aria-hidden', 'true');
      el.append(face);
    }
    face.dataset.variant = variant;
    face.innerHTML = markup;
    if (key === 'lyrics') syncLine();
  }
  pieces.forEach(({ el, kind }, key) => {
    if (kind === 'action' || key === 'format')
      new MutationObserver(() => refreshFace(key)).observe(el, {
        childList: true,
        attributes: true,
        attributeFilter: ['class'],
      });
  });

  let animation = 0,
    wave,
    rail;
  function drawProgress() {
    if (!rail || !shell.classList.contains('layout-main')) return;
    const ratio = playback.drag ?? clamp(playback.position / (playback.duration || 1), 0, 1);
    if (wave) {
      wave(ratio, playback.playing, playback.drag != null);
      if (playback.playing && !animation)
        animation = requestAnimationFrame(() => {
          animation = 0;
          drawProgress();
        });
    } else rail.firstElementChild.style.width = ratio * 100 + '%';
  }
  function switchProgress(skin) {
    rail?.remove();
    rail = wave = null;
    if (!skin) return;
    rail = document.createElement('div');
    rail.className = 'skin-rail';
    if (skin === 'pixel') {
      const canvas = document.createElement('canvas');
      rail.append(canvas);
      wave = window.createPixelWave(canvas);
    } else rail.innerHTML = '<div></div>';
    progress.append(rail);
    drawProgress();
  }
  window.playerSeekRatio = (x, r) => {
    const pad = progress.dataset.skin === 'pixel' && mainView() ? 10 : 0;
    return (x - r.left - pad) / Math.max(1, r.width - 2 * pad);
  };
  function scrub(event) {
    if (!rail || !mainView()) return;
    playback.drag = clamp(window.playerSeekRatio(event.clientX, progress.getBoundingClientRect()), 0, 1);
    progress.classList.add('skin-scrubbing');
    drawProgress();
  }
  progress.addEventListener('pointerdown', scrub);
  progress.addEventListener('pointermove', e => {
    if (playback.drag != null) scrub(e);
  });
  for (const type of ['pointerup', 'pointercancel', 'lostpointercapture']) {
    document.addEventListener(
      type,
      () => {
        if (playback.drag == null) return;
        if (type !== 'pointercancel') playback.position = playback.drag * playback.duration;
        playback.drag = null;
        progress.classList.remove('skin-scrubbing');
        drawProgress();
      },
      true
    );
  }

  function setSkin(key, style) {
    const { el } = pieces.get(key);
    const skin =
      style !== design && skins[style] && Object.prototype.hasOwnProperty.call(skins[style], key)
        ? style
        : undefined;
    if (el.dataset.skin === skin) return;
    if (skin) el.dataset.skin = skin;
    else delete el.dataset.skin;
    el.querySelector(':scope > .skin-face')?.remove();
    if (key === 'progress') switchProgress(skin);
    else refreshFace(key);
  }

  function backdrop() {
    const bg = layout.background || {};
    const style = bg.style;
    if (!style || style === 'default' || !Object.prototype.hasOwnProperty.call(backgrounds, style)) {
      delete shell.dataset.bg;
      return;
    }
    shell.dataset.bg = style;
    const src = pieces.get('cover').el.querySelector('img')?.src || 'player-cover-placeholder.svg';
    shell.style.setProperty(
      '--backdrop',
      style === 'blur' ? 'url(' + JSON.stringify(src) + ')' : gradients[style]
    );
    shell.style.setProperty('--bg-size', clamp(bg.size || 1, 1, 2));
    for (const axis of ['x', 'y']) {
      shell.style.setProperty('--bg-' + axis, clamp((bg[axis] ?? 0.5) - 0.5, -0.09, 0.09) * 100 + '%');
    }
  }

  function decorate(key) {
    const { el } = pieces.get(key);
    const config = layout[key] || {};
    const shape = config.shape;
    el.toggleAttribute('data-moved', config.x != null);
    setSkin(key, config.style);
    el.style.setProperty('--piece-size', clamp(config.size || 1, 0.35, 1.65));
    if (key === 'cover') {
      if (shape && shape !== 'default') {
        el.dataset.shape = shape;
        el.style.setProperty('--cut', cuts[shape] || 'none');
      } else delete el.dataset.shape;
    }
  }

  // Measure the unshifted centres in a single pass. A track title can change width
  // during playback and a paused cover may have its own animated transform.
  function place(keys) {
    const bounds = shell.getBoundingClientRect();
    const cover = pieces.get('cover').el;
    if (cover.dataset.shape) {
      const d = (cover.offsetWidth - cover.offsetHeight) / 2;
      cover.style.setProperty('--crop-x', Math.max(0, d) + 'px');
      cover.style.setProperty('--crop-y', Math.max(0, -d) + 'px');
    }
    const moves = [];
    for (const key of keys) {
      const { el } = pieces.get(key);
      el.style.removeProperty('--move-x');
      el.style.removeProperty('--move-y');
      if (layout[key]?.x != null) moves.push({ el, key });
    }
    for (const move of moves) move.r = rect(move.key);
    for (const { el, key, r } of moves) {
      const c = centre(r);
      const x = clamp(layout[key].x * bounds.width, r.width / 2, bounds.width - r.width / 2);
      const y = clamp(layout[key].y * bounds.height, r.height / 2, bounds.height - r.height / 2);
      el.style.setProperty('--move-x', bounds.left + x - c.x + 'px');
      el.style.setProperty('--move-y', bounds.top + y - c.y + 'px');
    }
    highlight();
  }
  function apply() {
    shell.classList.toggle('layout-main', mainView() && (!!editor || Object.keys(layout).length > 0));
    shell.toggleAttribute(
      'data-detached',
      [...pieces.keys()].some(k => layout[k]?.x != null)
    );
    if (!shell.classList.contains('layout-main')) {
      if (!Object.keys(layout).length) pieces.forEach((_, key) => setSkin(key));
      return;
    }
    backdrop();
    pieces.forEach((_, key) => decorate(key));
    place(pieces.keys());
    drawProgress();
  }
  function highlight() {
    if (!editor) return;
    const r = rect(selected);
    const box = editor.querySelector('.selection');
    box.hidden = selected === 'background';
    Object.assign(box.style, {
      top: r.top + 'px',
      left: r.left + 'px',
      width: r.width + 'px',
      height: r.height + 'px',
    });
  }
  function snapshot() {
    history.push(JSON.stringify(layout));
    if (history.length > 50) history.shift();
  }

  function publish() {
    if (!editor) return;
    const config = layout[selected] || {};
    const bg = selected === 'background';
    const choices = bg ? backgrounds : available(selected);
    const style = Object.prototype.hasOwnProperty.call(choices, config.style) ? config.style : 'default';
    bridge?.layoutPanel?.(
      JSON.stringify({
        piece: selected,
        pieces: { ...Object.fromEntries([...pieces].map(([k, p]) => [k, p.label])), background: 'Фон' },
        style,
        styles: choices,
        shape: config.shape || 'default',
        shapes: selected === 'cover' ? shapes : {},
        canUndo: history.length > 0,
        size: Math.round((config.size || 1) * 100),
        fixed: bg && ['default', 'black'].includes(style),
        dragging: !!drag?.moved,
      })
    );
  }

  let sizing = false;
  function select(key) {
    selected = key;
    sizing = false;
    highlight();
    publish();
  }
  window.layoutCommand = (command, value) => {
    if (!editor) return;
    if (command === 'cancel' || command === 'save') return close(command === 'save');
    if (command === 'piece' && (value === 'background' || pieces.has(value))) return select(value);
    if (command === 'size') {
      if (!sizing) snapshot();
      sizing = true;
      layout[selected] = { ...layout[selected], size: Number(value) / 100 };
      apply();
      return;
    }
    if (command === 'undo' && history.length) layout = JSON.parse(history.pop());
    else if (command === 'reset') {
      snapshot();
      delete layout[selected];
    } else if (command === 'all') {
      snapshot();
      layout = {};
    } else if (command === 'style' || command === 'shape') {
      snapshot();
      layout[selected] = { ...layout[selected], [command]: value };
    }
    apply();
    select(selected);
  };
  // Independent X/Y guides. Use the unsnapped pointer delta so a small move
  // away from a guide always releases it, even after a long slow drag.
  function snap(value, targets, line, prop) {
    const nearest = targets.reduce((best, n) => (Math.abs(n - value) < Math.abs(best - value) ? n : best));
    line.hidden = Math.abs(nearest - value) > 7;
    if (line.hidden) return value;
    line.style[prop] = nearest + 'px';
    return nearest;
  }
  function start(e) {
    if (!e.isPrimary) return;
    const x = e.clientX,
      y = e.clientY;
    const hits = [...pieces.keys()].filter(key => {
      const r = rect(key);
      return r.width && r.height && x >= r.left - 4 && x <= r.right + 4 && y >= r.top - 7 && y <= r.bottom + 7;
    });
    const key =
      selected === 'background' && !hits.some(k => k !== 'cover')
        ? selected
        : hits.includes(selected) && selected !== 'cover'
          ? selected
          : hits.pop();
    if (!key || (key === 'background' && [undefined, 'default', 'black'].includes(layout.background?.style)))
      return;
    select(key);
    const bounds = rect('background'),
      r = rect(key);
    const points = [
      centre(bounds),
      ...[...pieces.keys()]
        .filter(k => k !== key)
        .map(rect)
        .filter(r => r.width && r.height)
        .map(centre),
    ];
    const origin =
      key === 'background'
        ? {
            x: bounds.left + (layout.background?.x ?? 0.5) * bounds.width,
            y: bounds.top + (layout.background?.y ?? 0.5) * bounds.height,
          }
        : centre(r);
    drag = { id: e.pointerId, x, y, bounds, r, origin, points };
    editor.setPointerCapture(e.pointerId);
    e.preventDefault();
  }
  function move(e) {
    if (drag?.id !== e.pointerId) return;
    const { bounds: b, r, points, origin } = drag;
    const dx = e.clientX - drag.x,
      dy = e.clientY - drag.y;
    if (!drag.moved) {
      if (Math.hypot(dx, dy) < 3) return;
      snapshot();
      drag.moved = true;
      publish();
    }
    const bg = selected === 'background';
    const w = bg ? b.width * 0.41 : r.width / 2,
      h = bg ? b.height * 0.41 : r.height / 2;
    function align(value, axis, min, max, line, prop) {
      const targets = points.map(p => p[axis]).filter(n => n >= min && n <= max);
      return snap(
        clamp(value, min, max),
        targets.length ? targets : [centre(b)[axis]],
        editor.querySelector(line),
        prop
      );
    }
    const x = align(origin.x + dx, 'x', b.left + w, b.right - w, '.vertical', 'left');
    const y = align(origin.y + dy, 'y', b.top + h, b.bottom - h, '.horizontal', 'top');
    layout[selected] = { ...layout[selected], x: (x - b.left) / b.width, y: (y - b.top) / b.height };
    if (bg) backdrop();
    else {
      shell.setAttribute('data-detached', '');
      decorate(selected);
      place([selected]);
    }
  }
  function end(e) {
    if (drag?.id !== e.pointerId) return;
    drag = null;
    publish();
    editor.querySelectorAll('.guide').forEach(line => (line.hidden = true));
  }
  function close(save) {
    if (save) bridge?.saveLayout?.(location.href, JSON.stringify(layout));
    else layout = JSON.parse(initial);
    editor.remove();
    editor = null;
    apply();
    bridge?.collapse?.();
  }
  window.openLayoutEditor = () => {
    if (editor) return;
    history.length = 0;
    editor = document.createElement('div');
    editor.id = 'layout-editor';
    editor.innerHTML = `
      <div class="selection"></div><div class="vertical guide" hidden></div><div class="horizontal guide" hidden></div>
    `;
    document.body.append(editor);
    editor.onpointerdown = start;
    editor.onpointermove = move;
    editor.onpointerup = editor.onpointercancel = end;
    apply();
    select('cover');
  };
  const back = window.handleAndroidBack;
  window.handleAndroidBack = () => {
    if (!editor) return back?.() || 'unhandled';
    close(false);
    return 'handled';
  };
  apply();
  const resize = new ResizeObserver(() => {
    if (!drag && shell.classList.contains('layout-main')) {
      place(pieces.keys());
      drawProgress();
    }
  });
  resize.observe(shell);
  pieces.forEach(({ el }) => resize.observe(el));
  new MutationObserver(apply).observe(shell, {
    attributes: true,
    attributeFilter: ['class', 'data-view', 'data-mode'],
  });
  new MutationObserver(() => {
    if (layout.background?.style === 'blur') backdrop();
  }).observe(pieces.get('cover').el, {
    subtree: true,
    childList: true,
    attributes: true,
    attributeFilter: ['src'],
  });
})();
