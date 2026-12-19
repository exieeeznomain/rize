(() => {
  if (location.origin !== 'https://embed.music.apple.com') return null;
  if (window.rizePlaylist) return window.rizePlaylist;
  const match = location.pathname.match(/^\/([a-z]{2})\/playlist\/[^/]+\/(pl\.[\w.-]+)$/);
  if (!match || !window.MusicKit) return null;
  let api;
  try { api = MusicKit.getInstance().api; } catch (_) { return null; }
  if (!api?.music) return null;
  window.rizePlaylist = {loading:true};
  (async () => {
    const tracks = [];
    const path = '/v1/catalog/' + match[1] + '/playlists/' + match[2] + '/tracks';
    let offset = 0;
    while (true) {
      const {data: page} = await api.music(path, {offset, limit:100});
      for (const song of page.data) {
        const a = song.attributes;
        if (!a?.name) throw Error('Missing title');
        tracks.push([a.name, a.artistName || '', a.durationInMillis || 0, a.artwork?.url || '', song.id]);
      }
      if (!page.next) break;
      const next = Number(new URL(page.next, location.origin).searchParams.get('offset'));
      if (next !== tracks.length || next <= offset) throw Error('Invalid page');
      offset = next;
    }
    window.rizePlaylist = {tracks};
  })().catch(() => {window.rizePlaylist = {error:true};});
  return null;
})()
