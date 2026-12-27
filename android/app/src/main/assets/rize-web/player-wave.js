// Same renderer for the Pixel player and its progress control in other layouts.
window.createPixelWave = function (waveCanvas) {
  const ctx = waveCanvas.getContext('2d');
  const waveContainer = waveCanvas.parentElement;
  let wavePhase = 0;
  let currentAmplitude = 0;

  function resizeCanvas() {
    const rect = waveContainer.getBoundingClientRect();
    if (!rect.width || !rect.height) return;
    const dpr = window.devicePixelRatio || 1;
    waveCanvas.width = Math.round(rect.width * dpr);
    waveCanvas.height = Math.round(rect.height * dpr);
    ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
  }

  function drawWaveBar(ratio, isPlaying, isScrubbing) {
    const rect = waveContainer.getBoundingClientRect();
    const w = rect.width;
    const h = rect.height;

    if (w > 0 && h > 0) {
      const dpr = window.devicePixelRatio || 1;
      if (waveCanvas.width !== Math.round(w * dpr) || waveCanvas.height !== Math.round(h * dpr)) {
        resizeCanvas();
      }

      const cy = h / 2;
      const pad = 10;
      const usableW = Math.max(1, w - pad * 2);
      const thumbX = pad + ratio * usableW;

      const targetAmp = isPlaying ? 4.6 : 0;
      currentAmplitude += (targetAmp - currentAmplitude) * 0.14;
      if (isPlaying) wavePhase += 0.085;

      const styles = getComputedStyle(waveContainer);
      const accentColor = styles.getPropertyValue('--accent').trim() || '#eddab5';
      const unplayedColor = styles.getPropertyValue('--track-unplayed').trim() || 'rgba(237, 218, 181, 0.26)';

      ctx.clearRect(0, 0, w, h);

      ctx.beginPath();
      ctx.moveTo(thumbX, cy);
      ctx.lineTo(w - pad, cy);
      ctx.strokeStyle = unplayedColor;
      ctx.lineWidth = 4.6;
      ctx.lineCap = 'round';
      ctx.stroke();

      const playedLen = Math.max(0, thumbX - pad);
      if (playedLen > 1) {
        ctx.beginPath();
        const wavelength = 26;
        const freq = (Math.PI * 2) / wavelength;
        const steps = Math.ceil(playedLen);

        for (let i = 0; i <= steps; i++) {
          const x = pad + Math.min(i, playedLen);
          const distToThumb = Math.max(0, thumbX - x);
          const taper = Math.min(1, distToThumb / 8);
          const y = cy + Math.sin(x * freq - wavePhase) * currentAmplitude * taper;
          if (i === 0) ctx.moveTo(x, y);
          else ctx.lineTo(x, y);
        }

        ctx.strokeStyle = accentColor;
        ctx.lineWidth = 5.2;
        ctx.lineCap = 'round';
        ctx.lineJoin = 'round';
        ctx.stroke();
      }

      ctx.beginPath();
      ctx.arc(thumbX, cy, isScrubbing ? 9.5 : 8.2, 0, Math.PI * 2);
      ctx.fillStyle = accentColor;
      ctx.fill();
    }
  }
  return drawWaveBar;
};
