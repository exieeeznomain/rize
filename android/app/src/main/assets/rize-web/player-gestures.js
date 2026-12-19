// Let the native player track swipes while controls and overflowing panels keep their own gestures.
document.addEventListener('pointerdown', event => {
  if (!event.isPrimary || !(event.target instanceof Element)) return;

  const control = event.target.closest(
    'button, a, input, select, textarea, [contenteditable="true"], [role="slider"], ' +
    '.fp-progress-wrap, #progressHitarea, #waveContainer, #scrubberWrap, .eq-band, .eq-slot'
  );
  let scrollable = false;
  for (let node = event.target; node && node !== document.body; node = node.parentElement) {
    const overflow = getComputedStyle(node).overflowY;
    if ((overflow === 'auto' || overflow === 'scroll') && node.scrollHeight > node.clientHeight + 1) {
      scrollable = true;
      break;
    }
  }
  window.RizePlayerBridge?.setGestureBlocked(Boolean(control) || scrollable);
}, {capture: true, passive: true});
