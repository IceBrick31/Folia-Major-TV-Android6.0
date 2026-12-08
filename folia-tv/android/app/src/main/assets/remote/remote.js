// folia-tv/phone-remote/remote.js
// Zero-dependency mobile remote client served by the Android TV embedded HTTP server.

(function () {
  const VISUALIZERS = [
    ['classic', '经典'], ['fume', '浮名'], ['lumiere', '绘光'],
    ['partita', '云阶'], ['cadenza', '心象'], ['pendolo', '时计'],
    ['monet', '莫奈'], ['diorama', '镜台'], ['nebbia', '雾笺'],
    ['sonnet', '商籁'], ['tempera', '凝彩'], ['hanabi', '花火'],
    ['machi', '町景'], ['metaphor', '隐喻'], ['cappella', '群唱'],
    ['claddagh', '环诗'], ['tilt', '倾诉'], ['still', '静'],
  ];

  const BACKGROUNDS = [
    ['latent', '隐现'], ['common', '流光'], ['monet', '莫奈'],
    ['nomand', '漫游'], ['sora', '空'], ['url', '自定义'],
  ];

  let latestSnapshot = { lyricOffsetMs: 0, visualizerMode: 'classic', backgroundMode: 'latent', durationSec: 0 };

  function fmt(sec) {
    if (!Number.isFinite(sec) || sec <= 0) return '0:00';
    const m = Math.floor(sec / 60);
    const s = Math.floor(sec % 60);
    return `${m}:${String(s).padStart(2, '0')}`;
  }

  async function sendCommand(payload) {
    const cmd = {
      ...payload,
      id: `phone-${Date.now()}-${Math.random().toString(36).slice(2, 7)}`,
    };
    try {
      await fetch('/api/remote/command', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify(cmd),
      });
    } catch (err) {
      document.getElementById('conn-status').textContent = '发送失败：请检查与电视是否在同一 Wi-Fi';
      console.error(err);
    }
  }

  function renderGrids() {
    const visGrid = document.getElementById('vis-grid');
    visGrid.innerHTML = '';
    VISUALIZERS.forEach(([id, label]) => {
      const btn = document.createElement('button');
      btn.type = 'button';
      btn.className = 'chip-btn' + (latestSnapshot.visualizerMode === id ? ' active' : '');
      btn.textContent = label;
      btn.onclick = () => sendCommand({ type: 'set-visualizer', mode: id });
      visGrid.appendChild(btn);
    });

    const bgGrid = document.getElementById('bg-grid');
    bgGrid.innerHTML = '';
    BACKGROUNDS.forEach(([id, label]) => {
      const btn = document.createElement('button');
      btn.type = 'button';
      btn.className = 'chip-btn' + (latestSnapshot.backgroundMode === id ? ' active' : '');
      btn.textContent = label;
      btn.onclick = () => sendCommand({ type: 'set-background', mode: id });
      bgGrid.appendChild(btn);
    });
  }

  async function refreshState() {
    try {
      const res = await fetch('/api/remote/state');
      if (!res.ok) throw new Error('HTTP ' + res.status);
      const data = await res.json();
      latestSnapshot = data.snapshot || latestSnapshot;

      document.getElementById('conn-status').textContent = '已连接到电视 · 局域网低延迟';
      document.getElementById('now-title').textContent = latestSnapshot.title || '未在播放';
      document.getElementById('now-artist').textContent = latestSnapshot.artist || 'Folia TV';
      document.getElementById('now-extra').textContent =
        `${fmt(latestSnapshot.currentTimeSec)} / ${fmt(latestSnapshot.durationSec)} · 动效 ${latestSnapshot.visualizerMode || 'classic'}`;
      document.getElementById('btn-play-pause').textContent = latestSnapshot.isPlaying ? '⏸' : '▶';

      const cover = document.getElementById('now-cover');
      if (latestSnapshot.coverUrl) {
        cover.src = latestSnapshot.coverUrl;
      }

      const range = document.getElementById('seek-range');
      if (latestSnapshot.durationSec > 0) {
        range.max = String(Math.floor(latestSnapshot.durationSec));
        range.value = String(Math.floor(latestSnapshot.currentTimeSec || 0));
      }

      renderGrids();
    } catch {
      document.getElementById('conn-status').textContent = '正在重连电视...';
    }
  }

  async function loadConfig() {
    try {
      const res = await fetch('/api/remote/config');
      if (!res.ok) return;
      const cfg = await res.json();
      const form = document.getElementById('config-form');
      for (const [k, v] of Object.entries(cfg)) {
        const el = form.elements.namedItem(k);
        if (!el) continue;
        if (el.type === 'checkbox') el.checked = Boolean(v);
        else el.value = v == null ? '' : String(v);
      }
    } catch {
      // ignore
    }
  }

  async function loadLocalTracks() {
    const list = document.getElementById('local-list');
    list.innerHTML = '<p class="muted">正在扫描电视存储与 U 盘...</p>';
    try {
      const res = await fetch('/api/tv-local/tracks');
      const data = await res.json();
      const tracks = data.tracks || [];
      if (!tracks.length) {
        list.innerHTML = '<p class="muted">未找到本地或 U 盘音频文件。</p>';
        return;
      }
      list.innerHTML = '';
      tracks.forEach((t) => {
        const btn = document.createElement('button');
        btn.type = 'button';
        btn.className = 'track-item';
        btn.innerHTML = `<div><strong>${t.title}</strong></div><div class="muted">${t.artist || '未知歌手'} · ${t.storageLabel || '本机'} ${t.lyricFormat ? '· ' + t.lyricFormat.toUpperCase() : ''}</div>`;
        btn.onclick = () => sendCommand({ type: 'play-local-track', trackId: t.id });
        list.appendChild(btn);
      });
    } catch {
      list.innerHTML = '<p class="muted">读取本地曲库失败，请先在电视端授予存储权限。</p>';
    }
  }

  // Bind tab switching
  document.querySelectorAll('.seg-tab').forEach((tab) => {
    tab.addEventListener('click', () => {
      document.querySelectorAll('.seg-tab').forEach((t) => t.classList.remove('active'));
      document.querySelectorAll('.panel').forEach((p) => p.classList.remove('active'));
      tab.classList.add('active');
      document.getElementById(tab.dataset.panel).classList.add('active');
    });
  });

  document.getElementById('btn-toggle-hud').addEventListener('click', () => sendCommand({ type: 'toggle-hud' }));
  document.querySelectorAll('[data-cmd]').forEach((btn) =>
    btn.addEventListener('click', () => sendCommand({ type: btn.dataset.cmd })),
  );
  document.querySelectorAll('[data-seek]').forEach((btn) =>
    btn.addEventListener('click', () => sendCommand({ type: 'seek-delta', deltaSec: Number(btn.dataset.seek) })),
  );
  document.querySelectorAll('[data-offset]').forEach((btn) =>
    btn.addEventListener('click', () =>
      sendCommand({ type: 'set-lyric-offset', offsetMs: (latestSnapshot.lyricOffsetMs || 0) + Number(btn.dataset.offset) }),
    ),
  );
  document.querySelectorAll('[data-view]').forEach((btn) =>
    btn.addEventListener('click', () => sendCommand({ type: 'navigate-view', view: btn.dataset.view })),
  );
  document.querySelectorAll('[data-dpad]').forEach((btn) =>
    btn.addEventListener('click', () => sendCommand({ type: 'dpad', key: btn.dataset.dpad })),
  );

  document.getElementById('seek-range').addEventListener('change', (e) => {
    sendCommand({ type: 'seek', timeSec: Number(e.target.value) });
  });

  document.getElementById('search-form').addEventListener('submit', (e) => {
    e.preventDefault();
    const q = document.getElementById('search-input').value.trim();
    if (!q) return;
    sendCommand({ type: 'search-query', query: q });
  });

  document.getElementById('btn-scan-local').addEventListener('click', async () => {
    await sendCommand({ type: 'scan-local-music' });
    setTimeout(loadLocalTracks, 600);
  });

  document.getElementById('config-form').addEventListener('submit', async (e) => {
    e.preventDefault();
    const form = e.target;
    const patch = {
      neteaseApiBase: form.elements.namedItem('neteaseApiBase').value.trim(),
      qqApiBase: form.elements.namedItem('qqApiBase').value.trim(),
      kugouApiBase: form.elements.namedItem('kugouApiBase').value.trim(),
      navidromeUrl: form.elements.namedItem('navidromeUrl').value.trim(),
      navidromeUsername: form.elements.namedItem('navidromeUsername').value.trim(),
      navidromePassword: form.elements.namedItem('navidromePassword').value,
      useNativeCorsProxy: form.elements.namedItem('useNativeCorsProxy').checked,
      keepScreenOn: form.elements.namedItem('keepScreenOn').checked,
      overscanPx: Number(form.elements.namedItem('overscanPx').value) || 24,
    };
    await sendCommand({ type: 'update-config', patch });
    const toast = document.getElementById('config-toast');
    toast.textContent = '✅ 已同步到电视端！';
    setTimeout(() => (toast.textContent = ''), 3000);
  });

  renderGrids();
  loadConfig();
  refreshState();
  setInterval(refreshState, 1200);
})();
