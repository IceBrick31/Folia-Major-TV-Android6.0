// folia-tv/tv-addon/types.ts
// Shared domain contracts for Folia TV runtime config, D-Pad spatial navigation,
// native Android TV bridge, local/USB tracks, and LAN phone remote commands.

export const FOLIA_VISUALIZER_MODES = [
  { id: 'classic', label: '经典', desc: '逐字发光滚动' },
  { id: 'fume', label: '浮名', desc: '动态排版文字 PV' },
  { id: 'lumiere', label: '绘光', desc: '舞台光束照亮歌词' },
  { id: 'partita', label: '云阶', desc: '错落分栏杂志排版' },
  { id: 'cadenza', label: '心象', desc: '空间律动文字布局' },
  { id: 'pendolo', label: '时计', desc: '机械齿轮旋转歌词' },
  { id: 'monet', label: '莫奈', desc: '印象派封面画框与歌词轨' },
  { id: 'diorama', label: '镜台', desc: '3D 场景立体歌词' },
  { id: 'nebbia', label: '雾笺', desc: '雨夜起雾车窗手写' },
  { id: 'sonnet', label: '商籁', desc: '分镜电影级文字 PV' },
  { id: 'tempera', label: '凝彩', desc: '拼贴波普反色排版' },
  { id: 'hanabi', label: '花火', desc: '夜空烟花随拍绽放' },
  { id: 'machi', label: '町景', desc: '霓虹街景大屏律动' },
  { id: 'metaphor', label: '隐喻', desc: '流体隐喻视觉动效' },
  { id: 'cappella', label: '群唱', desc: '气泡互动合唱舞台' },
  { id: 'claddagh', label: '环诗', desc: '环形逐字发光轨道' },
  { id: 'tilt', label: '倾诉', desc: '倾斜透视沉浸排版' },
  { id: 'still', label: '静', desc: '极简低占用 OLED 护屏' },
] as const;

export type FoliaVisualizerModeId = (typeof FOLIA_VISUALIZER_MODES)[number]['id'];

export const FOLIA_BACKGROUND_MODES = [
  { id: 'latent', label: '隐现' },
  { id: 'common', label: '流光' },
  { id: 'monet', label: '莫奈' },
  { id: 'nomand', label: '漫游' },
  { id: 'sora', label: '空' },
  { id: 'url', label: '自定义' },
] as const;

export type FoliaBackgroundModeId = (typeof FOLIA_BACKGROUND_MODES)[number]['id'];

export type TvRenderQuality = 'auto' | 'high' | 'balanced' | 'low';

export interface FoliaTvRuntimeConfig {
  neteaseApiBase: string;
  qqApiBase: string;
  kugouApiBase: string;
  useNativeCorsProxy: boolean;
  navidromeUrl: string;
  navidromeUsername: string;
  navidromePassword: string;
  aiProvider: 'gemini' | 'openai';
  aiApiBase: string;
  aiApiKey: string;
  aiModel: string;
  overscanPx: number;
  keepScreenOn: boolean;
  tvRenderQuality: TvRenderQuality;
  lanPort: number;
}

export const DEFAULT_TV_RUNTIME_CONFIG: FoliaTvRuntimeConfig = {
  neteaseApiBase: '',
  qqApiBase: '',
  kugouApiBase: '',
  useNativeCorsProxy: true,
  navidromeUrl: '',
  navidromeUsername: '',
  navidromePassword: '',
  aiProvider: 'gemini',
  aiApiBase: '',
  aiApiKey: '',
  aiModel: '',
  overscanPx: 24,
  keepScreenOn: true,
  tvRenderQuality: 'balanced',
  lanPort: 28970,
};

export interface TvLocalTrack {
  id: string;
  title: string;
  artist: string;
  album: string;
  durationSec: number;
  streamUrl: string;
  lyricUrl: string | null;
  lyricFormat: 'lrc' | 'yrc' | 'qrc' | 'krc' | 'ttml' | 'vtt' | null;
  coverUrl: string | null;
  folderName: string;
  storageLabel: string;
  fileSizeBytes: number;
}

export interface TvLanInfo {
  ipAddress: string;
  port: number;
  remoteUrl: string;
  serverRunning: boolean;
  isAndroidTv: boolean;
  deviceModel: string;
  androidVersion: string;
  webViewVersion: string;
}

export interface TvPlaybackSnapshot {
  title: string;
  artist: string;
  album: string;
  coverUrl: string | null;
  isPlaying: boolean;
  currentTimeSec: number;
  durationSec: number;
  visualizerMode: string;
  backgroundMode: string;
  view: 'home' | 'player' | 'lattice';
  lyricOffsetMs: number;
  volume: number;
  updatedAt: number;
}

export type TvDpadKey =
  | 'up'
  | 'down'
  | 'left'
  | 'right'
  | 'center'
  | 'back'
  | 'menu'
  | 'play-pause'
  | 'next'
  | 'previous';

export type TvRemoteCommand =
  | { id: string; type: 'play-pause' }
  | { id: string; type: 'play' }
  | { id: string; type: 'pause' }
  | { id: string; type: 'next' }
  | { id: string; type: 'previous' }
  | { id: string; type: 'seek'; timeSec: number }
  | { id: string; type: 'seek-delta'; deltaSec: number }
  | { id: string; type: 'set-volume'; volume: number }
  | { id: string; type: 'set-visualizer'; mode: FoliaVisualizerModeId }
  | { id: string; type: 'set-background'; mode: FoliaBackgroundModeId }
  | { id: string; type: 'set-lyric-offset'; offsetMs: number }
  | { id: string; type: 'toggle-hud'; open?: boolean }
  | { id: string; type: 'navigate-view'; view: 'home' | 'player' | 'lattice' }
  | { id: string; type: 'search-query'; query: string; source?: 'netease' | 'qq' | 'kugou' | 'navidrome' | 'local' }
  | { id: string; type: 'play-local-track'; trackId: string }
  | { id: string; type: 'scan-local-music' }
  | { id: string; type: 'dpad'; key: TvDpadKey }
  | { id: string; type: 'update-config'; patch: Partial<FoliaTvRuntimeConfig> };

export interface FoliaTvNativeBridge {
  getLanInfo(): Promise<TvLanInfo>;
  getRuntimeConfig(): Promise<Partial<FoliaTvRuntimeConfig>>;
  saveRuntimeConfig(config: FoliaTvRuntimeConfig): Promise<{ saved: boolean }>;
  scanLocalMusic(options?: { includeUsb?: boolean }): Promise<{ tracks: TvLocalTrack[]; scannedDirs: string[]; permissionRequired?: boolean }>;
  requestStoragePermission(): Promise<{ granted: boolean }>;
  updatePlaybackSnapshot(snapshot: TvPlaybackSnapshot): Promise<void>;
  pollRemoteCommands(): Promise<{ commands: TvRemoteCommand[] }>;
  setKeepScreenOn(options: { enabled: boolean }): Promise<void>;
  getDiagnostics(): Promise<{ webgl2: boolean; memoryMb: number; webViewVersion: string }>;
}

declare global {
  interface Window {
    __FOLIA_RUNTIME_CONFIG__?: {
      aiProvider?: 'gemini' | 'openai';
      deployment?: string;
      neteaseApiBase?: string;
      qqApiBase?: string;
      kugouApiBase?: string;
      useNativeCorsProxy?: boolean;
      tvLanRemoteUrl?: string;
      navidromeUrl?: string;
      navidromeUsername?: string;
      navidromePassword?: string;
    };
    __FOLIA_TV_API__?: {
      openHud: (tab?: 'stage' | 'visualizers' | 'local' | 'remote' | 'settings') => void;
      closeHud: () => void;
      toggleHud: () => void;
      dispatchRemoteCommand: (command: TvRemoteCommand) => Promise<void>;
      getConfig: () => FoliaTvRuntimeConfig;
      updateConfig: (patch: Partial<FoliaTvRuntimeConfig>) => Promise<FoliaTvRuntimeConfig>;
    };
    Capacitor?: {
      isNativePlatform?: () => boolean;
      Plugins?: {
        FoliaTv?: FoliaTvNativeBridge;
      };
    };
  }
}
