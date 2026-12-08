// folia-tv/tv-addon/TvOverlayApp.tsx
// 10-foot Android TV Quick Stage HUD overlay mounted alongside Folia's main React tree.

import React, { useEffect, useState } from 'react';
import QRCode from 'qrcode';
import {
  FOLIA_BACKGROUND_MODES,
  FOLIA_VISUALIZER_MODES,
  type FoliaBackgroundModeId,
  type FoliaTvRuntimeConfig,
  type FoliaVisualizerModeId,
  type TvLanInfo,
  type TvLocalTrack,
  type TvPlaybackSnapshot,
  type TvRemoteCommand,
} from './types';
import { detectWebGl2Support, getTvLanInfo, requestNativeStoragePermission } from './nativeBridge';

export type TvHudTab = 'stage' | 'visualizers' | 'local' | 'remote' | 'settings';

type TvRemoteCommandInput = TvRemoteCommand extends infer U ? (U extends TvRemoteCommand ? Omit<U, 'id'> : never) : never;

export interface TvOverlayAppProps {
  isOpen: boolean;
  activeTab: TvHudTab;
  config: FoliaTvRuntimeConfig;
  snapshot: TvPlaybackSnapshot;
  localTracks: readonly TvLocalTrack[];
  scannedDirs: readonly string[];
  isScanningLocal: boolean;
  storagePermissionRequired: boolean;
  onSelectTab: (tab: TvHudTab) => void;
  onToggleOpen: (open?: boolean) => void;
  onDispatchCommand: (command: TvRemoteCommand) => Promise<void>;
  onSaveConfig: (patch: Partial<FoliaTvRuntimeConfig>) => Promise<void>;
  onScanLocal: () => Promise<unknown>;
  onFocusFirstInHud: () => void;
}

function formatDuration(sec: number): string {
  if (!Number.isFinite(sec) || sec <= 0) return '0:00';
  const m = Math.floor(sec / 60);
  const s = Math.floor(sec % 60);
  return `${m}:${String(s).padStart(2, '0')}`;
}

export const TvOverlayApp: React.FC<TvOverlayAppProps> = ({
  isOpen,
  activeTab,
  config,
  snapshot,
  localTracks,
  scannedDirs,
  isScanningLocal,
  storagePermissionRequired,
  onSelectTab,
  onToggleOpen,
  onDispatchCommand,
  onSaveConfig,
  onScanLocal,
  onFocusFirstInHud,
}) => {
  const [lanInfo, setLanInfo] = useState<TvLanInfo | null>(null);
  const [qrSvg, setQrSvg] = useState<string>('');
  const [draftConfig, setDraftConfig] = useState<FoliaTvRuntimeConfig>(config);
  const [saveNotice, setSaveNotice] = useState<string>('');
  const [webgl2Supported] = useState<boolean>(() => detectWebGl2Support());

  useEffect(() => {
    setDraftConfig(config);
  }, [config]);

  useEffect(() => {
    if (!isOpen) return;
    void getTvLanInfo().then(async (info) => {
      setLanInfo(info);
      try {
        const svg = await QRCode.toString(info.remoteUrl, {
          type: 'svg',
          margin: 1,
          color: { dark: '#09090b', light: '#ffffff' },
        });
        setQrSvg(svg);
      } catch (error) {
        console.warn('[FoliaTV] Failed to render QR SVG:', error);
      }
    });
    const timer = setTimeout(() => onFocusFirstInHud(), 60);
    return () => clearTimeout(timer);
  }, [isOpen, onFocusFirstInHud]);

  const send = (payload: TvRemoteCommandInput) => {
    void onDispatchCommand({
      ...payload,
      id: `hud-${Date.now()}-${Math.random().toString(36).slice(2, 6)}`,
    } as TvRemoteCommand);
  };

  const handleSaveSettings = async () => {
    await onSaveConfig(draftConfig);
    setSaveNotice('已保存配置，音源地址与电视设置已生效（部分音源需刷新生效）');
    setTimeout(() => setSaveNotice(''), 3500);
  };

  if (!isOpen) {
    return (
      <button
        type="button"
        className="folia-tv-fab-hint"
        data-tv-focusable="true"
        onClick={() => onToggleOpen(true)}
      >
        <span>📺</span>
        <span>菜单键 / Folia TV 控制台</span>
      </button>
    );
  }

  return (
    <div
      className="folia-tv-hud-backdrop"
      data-tv-focus-scope="modal"
      role="dialog"
      aria-modal="true"
      aria-label="Folia TV 控制台"
    >
      <div className="folia-tv-hud-shell">
        <div className="folia-tv-hud-header">
          <div className="folia-tv-brand">
            <div className="folia-tv-brand-mark" aria-hidden="true">
              <span style={{ background: '#e3342a' }} />
              <span style={{ background: '#f7c918' }} />
              <span style={{ background: '#1f5bc6' }} />
              <span style={{ background: '#ffffff' }} />
            </div>
            <div>
              <div className="folia-tv-brand-title">Folia TV</div>
              <div className="folia-tv-brand-sub">
                {lanInfo ? `手机遥控: ${lanInfo.remoteUrl}` : 'Lyrics Reimagined · Android TV'}
              </div>
            </div>
          </div>

          <div className="folia-tv-tabs" role="tablist">
            {(
              [
                ['stage', '舞台控制'],
                ['visualizers', '歌词动效 (18)'],
                ['local', `本地 / U盘 (${localTracks.length})`],
                ['remote', '手机扫码遥控'],
                ['settings', '音源与设置'],
              ] as const
            ).map(([tabId, label], idx) => (
              <button
                key={tabId}
                type="button"
                role="tab"
                aria-selected={activeTab === tabId}
                data-tv-autofocus={idx === 0 ? 'true' : undefined}
                className={`folia-tv-tab ${activeTab === tabId ? 'is-active' : ''}`}
                onClick={() => onSelectTab(tabId)}
              >
                {label}
              </button>
            ))}

            <button
              type="button"
              className="folia-tv-btn"
              onClick={() => onToggleOpen(false)}
            >
              关闭 (返回键)
            </button>
          </div>
        </div>

        <div className="folia-tv-hud-body">
          {activeTab === 'stage' && (
            <div>
              <div className="folia-tv-now-playing">
                {snapshot.coverUrl ? (
                  <img className="folia-tv-cover" src={snapshot.coverUrl} alt={snapshot.title} />
                ) : (
                  <div className="folia-tv-cover" />
                )}
                <div style={{ flex: 1 }}>
                  <div style={{ fontSize: 22, fontWeight: 800 }}>{snapshot.title || '未在播放'}</div>
                  <div style={{ fontSize: 15, color: 'rgba(255,255,255,0.72)', marginTop: 4 }}>
                    {snapshot.artist || '可使用下方遥控按钮或手机扫码点歌'}
                  </div>
                  <div style={{ fontSize: 13, color: 'rgba(255,255,255,0.56)', marginTop: 8 }}>
                    {formatDuration(snapshot.currentTimeSec)} / {formatDuration(snapshot.durationSec)} ·
                    动效: {snapshot.visualizerMode} · 背景: {snapshot.backgroundMode}
                  </div>
                </div>
              </div>

              <h3 className="folia-tv-section-title">播放控制</h3>
              <div className="folia-tv-stage-row">
                <button type="button" className="folia-tv-btn" onClick={() => send({ type: 'previous' })}>
                  ⏮ 上一首
                </button>
                <button type="button" className="folia-tv-btn is-primary" onClick={() => send({ type: 'play-pause' })}>
                  {snapshot.isPlaying ? '⏸ 暂停' : '▶ 播放'}
                </button>
                <button type="button" className="folia-tv-btn" onClick={() => send({ type: 'next' })}>
                  ⏭ 下一首
                </button>
                <button type="button" className="folia-tv-btn" onClick={() => send({ type: 'seek-delta', deltaSec: -15 })}>
                  ⏪ 快退 15s
                </button>
                <button type="button" className="folia-tv-btn" onClick={() => send({ type: 'seek-delta', deltaSec: 15 })}>
                  ⏩ 快进 15s
                </button>
              </div>

              <h3 className="folia-tv-section-title">页面与歌词微调</h3>
              <div className="folia-tv-stage-row">
                <button type="button" className="folia-tv-btn" onClick={() => send({ type: 'navigate-view', view: 'home' })}>
                  🏠 曲库首页
                </button>
                <button type="button" className="folia-tv-btn" onClick={() => send({ type: 'navigate-view', view: 'player' })}>
                  ✨ 全屏歌词舞台
                </button>
                <button type="button" className="folia-tv-btn" onClick={() => send({ type: 'navigate-view', view: 'lattice' })}>
                  🎞 曲墙队列
                </button>
                <button
                  type="button"
                  className="folia-tv-btn"
                  onClick={() => send({ type: 'set-lyric-offset', offsetMs: snapshot.lyricOffsetMs - 200 })}
                >
                  歌词提前 200ms
                </button>
                <button
                  type="button"
                  className="folia-tv-btn"
                  onClick={() => send({ type: 'set-lyric-offset', offsetMs: snapshot.lyricOffsetMs + 200 })}
                >
                  歌词延后 200ms
                </button>
              </div>
            </div>
          )}

          {activeTab === 'visualizers' && (
            <div>
              <h3 className="folia-tv-section-title">Folia 全部 18 种全屏歌词动效</h3>
              <div className="folia-tv-grid" style={{ marginBottom: 24 }}>
                {FOLIA_VISUALIZER_MODES.map((mode) => (
                  <button
                    key={mode.id}
                    type="button"
                    className={`folia-tv-card ${snapshot.visualizerMode === mode.id ? 'is-selected' : ''}`}
                    onClick={() => send({ type: 'set-visualizer', mode: mode.id as FoliaVisualizerModeId })}
                  >
                    <span className="folia-tv-card-title">{mode.label}</span>
                    <span className="folia-tv-card-desc">{mode.desc}</span>
                  </button>
                ))}
              </div>

              <h3 className="folia-tv-section-title">背景氛围模式</h3>
              <div className="folia-tv-stage-row">
                {FOLIA_BACKGROUND_MODES.map((bg) => (
                  <button
                    key={bg.id}
                    type="button"
                    className={`folia-tv-btn ${snapshot.backgroundMode === bg.id ? 'is-primary' : ''}`}
                    onClick={() => send({ type: 'set-background', mode: bg.id as FoliaBackgroundModeId })}
                  >
                    {bg.label}
                  </button>
                ))}
              </div>
            </div>
          )}

          {activeTab === 'local' && (
            <div>
              <div className="folia-tv-stage-row">
                <button type="button" className="folia-tv-btn is-primary" onClick={() => void onScanLocal()}>
                  {isScanningLocal ? '正在扫描电视存储与 U 盘...' : '🔄 重新扫描本机与 U 盘音乐'}
                </button>
                {storagePermissionRequired && (
                  <button
                    type="button"
                    className="folia-tv-btn"
                    onClick={() => {
                      void requestNativeStoragePermission().then((ok) => {
                        if (ok) void onScanLocal();
                      });
                    }}
                  >
                    🔐 授予存储读取权限
                  </button>
                )}
                <span style={{ fontSize: 13, color: 'rgba(255,255,255,0.62)' }}>
                  支持 FLAC / MP3 / M4A / WAV / OGG + 同目录 .lrc / .yrc / .qrc / .krc / .ttml / .vtt 歌词
                </span>
              </div>

              {scannedDirs.length > 0 && (
                <div style={{ fontSize: 12, color: 'rgba(255,255,255,0.52)', marginBottom: 12 }}>
                  已扫描目录：{scannedDirs.join(' · ')}
                </div>
              )}

              {localTracks.length === 0 ? (
                <div style={{ padding: 28, textAlign: 'center', color: 'rgba(255,255,255,0.6)' }}>
                  暂未扫描到本地或 U 盘音频文件。插入 U 盘或将音乐放入电视 Music 目录后点击上方扫描。
                </div>
              ) : (
                <div className="folia-tv-track-list">
                  {localTracks.map((track) => (
                    <button
                      key={track.id}
                      type="button"
                      className="folia-tv-track-row"
                      onClick={() => send({ type: 'play-local-track', trackId: track.id })}
                    >
                      <div>
                        <div style={{ fontSize: 15, fontWeight: 700 }}>{track.title}</div>
                        <div style={{ fontSize: 12, color: 'rgba(255,255,255,0.62)' }}>
                          {track.artist} · {track.album} · {track.storageLabel}/{track.folderName}
                        </div>
                      </div>
                      <div style={{ display: 'flex', alignItems: 'center', gap: 10 }}>
                        {track.lyricFormat && <span className="folia-tv-badge">{track.lyricFormat.toUpperCase()}</span>}
                        <span style={{ fontSize: 13, color: 'rgba(255,255,255,0.68)' }}>
                          {formatDuration(track.durationSec)}
                        </span>
                      </div>
                    </button>
                  ))}
                </div>
              )}
            </div>
          )}

          {activeTab === 'remote' && (
            <div className="folia-tv-qr-panel">
              <div
                className="folia-tv-qr-box"
                dangerouslySetInnerHTML={{ __html: qrSvg || '<div style="color:#111">生成二维码中...</div>' }}
              />
              <div>
                <h3 style={{ fontSize: 22, fontWeight: 800, margin: '0 0 10px' }}>手机扫码，秒变电视点歌遥控器</h3>
                <p style={{ fontSize: 15, lineHeight: 1.7, color: 'rgba(255,255,255,0.78)', margin: '0 0 14px' }}>
                  保持手机与电视连接在同一局域网（Wi-Fi），用手机浏览器或微信扫左侧二维码，或在手机浏览器打开：
                </p>
                <div
                  style={{
                    padding: '12px 16px',
                    borderRadius: 12,
                    background: 'rgba(247, 201, 24, 0.14)',
                    border: '1px solid rgba(247, 201, 24, 0.45)',
                    fontSize: 18,
                    fontWeight: 700,
                    color: '#f7c918',
                    marginBottom: 16,
                  }}
                >
                  {lanInfo?.remoteUrl ?? 'http://<电视IP>:28970/remote'}
                </div>
                <ul style={{ margin: 0, paddingLeft: 20, lineHeight: 1.8, color: 'rgba(255,255,255,0.76)', fontSize: 14 }}>
                  <li>用手机键盘直接输入网易云 / QQ / 酷狗 API 与 Navidrome 地址（免遥控器打字）</li>
                  <li>手机端一键切换全部 18 种 Folia 歌词动画与 6 种背景</li>
                  <li>手机搜歌点歌、播放/暂停/切歌、滑动拖拽进度与歌词偏移微调</li>
                  <li>服务状态：{lanInfo?.serverRunning ? '运行中 (LAN 28970)' : '浏览器预览模式'}</li>
                </ul>
              </div>
            </div>
          )}

          {activeTab === 'settings' && (
            <div>
              <h3 className="folia-tv-section-title">多音源与自托管接口配置（推荐用手机扫码填写）</h3>
              <div className="folia-tv-form-grid" style={{ marginBottom: 18 }}>
                <div className="folia-tv-field">
                  <label htmlFor="tv-netease-api">网易云 API 地址 (NeteaseCloudMusicApiEnhanced)</label>
                  <input
                    id="tv-netease-api"
                    type="url"
                    placeholder="例如 http://192.168.1.10:3300"
                    value={draftConfig.neteaseApiBase}
                    onChange={(e) => setDraftConfig({ ...draftConfig, neteaseApiBase: e.target.value })}
                  />
                </div>
                <div className="folia-tv-field">
                  <label htmlFor="tv-qq-api">QQ 音乐 API 地址 (qq-music-api)</label>
                  <input
                    id="tv-qq-api"
                    type="url"
                    placeholder="例如 http://192.168.1.10:3200"
                    value={draftConfig.qqApiBase}
                    onChange={(e) => setDraftConfig({ ...draftConfig, qqApiBase: e.target.value })}
                  />
                </div>
                <div className="folia-tv-field">
                  <label htmlFor="tv-kugou-api">酷狗音乐 API 地址 (KuGouMusicApi)</label>
                  <input
                    id="tv-kugou-api"
                    type="url"
                    placeholder="例如 http://192.168.1.10:3000"
                    value={draftConfig.kugouApiBase}
                    onChange={(e) => setDraftConfig({ ...draftConfig, kugouApiBase: e.target.value })}
                  />
                </div>
                <div className="folia-tv-field">
                  <label htmlFor="tv-navidrome-url">Navidrome / OpenSubsonic 地址</label>
                  <input
                    id="tv-navidrome-url"
                    type="url"
                    placeholder="例如 http://192.168.1.10:4533"
                    value={draftConfig.navidromeUrl}
                    onChange={(e) => setDraftConfig({ ...draftConfig, navidromeUrl: e.target.value })}
                  />
                </div>
                <div className="folia-tv-field">
                  <label htmlFor="tv-navidrome-user">Navidrome 用户名</label>
                  <input
                    id="tv-navidrome-user"
                    type="text"
                    value={draftConfig.navidromeUsername}
                    onChange={(e) => setDraftConfig({ ...draftConfig, navidromeUsername: e.target.value })}
                  />
                </div>
                <div className="folia-tv-field">
                  <label htmlFor="tv-navidrome-pass">Navidrome 密码</label>
                  <input
                    id="tv-navidrome-pass"
                    type="password"
                    value={draftConfig.navidromePassword}
                    onChange={(e) => setDraftConfig({ ...draftConfig, navidromePassword: e.target.value })}
                  />
                </div>
              </div>

              <div className="folia-tv-stage-row">
                <button
                  type="button"
                  className={`folia-tv-btn ${draftConfig.useNativeCorsProxy ? 'is-primary' : ''}`}
                  onClick={() => setDraftConfig({ ...draftConfig, useNativeCorsProxy: !draftConfig.useNativeCorsProxy })}
                >
                  原生 CORS 代理：{draftConfig.useNativeCorsProxy ? '开启' : '关闭'}
                </button>
                <button
                  type="button"
                  className={`folia-tv-btn ${draftConfig.keepScreenOn ? 'is-primary' : ''}`}
                  onClick={() => setDraftConfig({ ...draftConfig, keepScreenOn: !draftConfig.keepScreenOn })}
                >
                  播放时屏幕常亮：{draftConfig.keepScreenOn ? '开启' : '关闭'}
                </button>
                <button
                  type="button"
                  className="folia-tv-btn"
                  onClick={() =>
                    setDraftConfig({
                      ...draftConfig,
                      overscanPx: draftConfig.overscanPx >= 48 ? 0 : draftConfig.overscanPx + 12,
                    })
                  }
                >
                  电视边缘安全距：{draftConfig.overscanPx}px
                </button>
                <button type="button" className="folia-tv-btn is-primary" onClick={() => void handleSaveSettings()}>
                  💾 保存配置
                </button>
                <button type="button" className="folia-tv-btn" onClick={() => window.location.reload()}>
                  🔄 重载应用生效
                </button>
              </div>

              {saveNotice && (
                <div style={{ color: '#f7c918', fontSize: 14, marginBottom: 12 }}>{saveNotice}</div>
              )}

              <div style={{ fontSize: 12, color: 'rgba(255,255,255,0.55)', lineHeight: 1.7 }}>
                设备诊断：WebGL2 {webgl2Supported ? '✅ 支持（全部 18 种特效可用）' : '⚠️ 未启用（建议使用 经典/浮名/莫奈/静 模式）'} ·
                设备：{lanInfo?.deviceModel ?? '未知'} · Android：{lanInfo?.androidVersion ?? '未知'}
              </div>
            </div>
          )}
        </div>

        <div className="folia-tv-footer-tips">
          <span>方向键移动焦点 · 确认键选择 · 菜单键开关控制台 · 返回键关闭</span>
          <span>基于 chthollyphile/folia-major (AGPL-3.0) 适配 Android TV</span>
        </div>
      </div>
    </div>
  );
};
