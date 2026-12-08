// folia-tv/tv-addon/remoteBridge.ts
// Bridges LAN phone remote commands and Android TV hardware/media keys into Folia's stores and audio engine.

import {
  applyAndPersistTvRuntimeConfig,
  loadTvRuntimeConfig,
} from './runtimeConfig';
import {
  pollNativeRemoteCommands,
  pushPlaybackSnapshotToNative,
  saveNativeRuntimeConfig,
  setNativeKeepScreenOn,
} from './nativeBridge';
import type { TvSpatialNavigator } from './spatialNav';
import type {
  FoliaBackgroundModeId,
  FoliaTvRuntimeConfig,
  FoliaVisualizerModeId,
  TvLocalTrack,
  TvPlaybackSnapshot,
  TvRemoteCommand,
} from './types';

export interface FoliaHostAdapter {
  getSnapshot(): TvPlaybackSnapshot;
  playPause(): void;
  play(): void;
  pause(): void;
  nextTrack(): void;
  previousTrack(): void;
  seekTo(timeSec: number): void;
  seekDelta(deltaSec: number): void;
  setVolume(volume: number): void;
  setVisualizerMode(mode: FoliaVisualizerModeId): void;
  setBackgroundMode(mode: FoliaBackgroundModeId): void;
  setLyricOffsetMs(offsetMs: number): void;
  navigateView(view: 'home' | 'player' | 'lattice'): void;
  triggerSearch(query: string, source?: string): void;
  playLocalTrack(track: TvLocalTrack): Promise<void>;
}

export interface RemoteBridgeCallbacks {
  onToggleHud(open?: boolean): void;
  onConfigUpdated(config: FoliaTvRuntimeConfig): void;
  onRequestLocalScan(): Promise<TvLocalTrack[]>;
  getLocalTracks(): readonly TvLocalTrack[];
}

function findPrimaryAudioElement(): HTMLAudioElement | null {
  if (typeof document === 'undefined') return null;
  const audios = Array.from(document.querySelectorAll<HTMLAudioElement>('audio'));
  return audios.find((a) => !a.paused && Boolean(a.currentSrc)) ?? audios.find((a) => Boolean(a.currentSrc)) ?? audios[0] ?? null;
}

/**
 * Default DOM + Keyboard + Folia-store host adapter.
 * When bundled inside folia-major, optional store bindings can be passed in;
 * otherwise it safely drives the live DOM audio elements and Folia keyboard shortcuts.
 */
export function createDefaultFoliaHostAdapter(overrides: Partial<FoliaHostAdapter> = {}): FoliaHostAdapter {
  const defaultAdapter: FoliaHostAdapter = {
    getSnapshot() {
      const audio = findPrimaryAudioElement();
      const meta = typeof navigator !== 'undefined' ? navigator.mediaSession?.metadata : null;
      const artwork = meta?.artwork?.[0]?.src ?? null;
      const savedMode = typeof window !== 'undefined' ? window.localStorage.getItem('visualizer_mode') || 'classic' : 'classic';
      const savedBg = typeof window !== 'undefined' ? window.localStorage.getItem('visualizer_background_mode') || 'latent' : 'latent';

      return {
        title: meta?.title || document.title || 'Folia TV',
        artist: meta?.artist || '',
        album: meta?.album || '',
        coverUrl: artwork,
        isPlaying: Boolean(audio && !audio.paused && !audio.ended),
        currentTimeSec: audio && Number.isFinite(audio.currentTime) ? audio.currentTime : 0,
        durationSec: audio && Number.isFinite(audio.duration) ? audio.duration : 0,
        visualizerMode: savedMode,
        backgroundMode: savedBg,
        view: 'player',
        lyricOffsetMs: 0,
        volume: audio ? audio.volume : 1,
        updatedAt: Date.now(),
      };
    },

    playPause() {
      const audio = findPrimaryAudioElement();
      if (audio && audio.currentSrc) {
        if (audio.paused) {
          void audio.play().catch(() => {});
        } else {
          audio.pause();
        }
        return;
      }
      window.dispatchEvent(new KeyboardEvent('keydown', { key: ' ', code: 'Space', bubbles: true }));
    },

    play() {
      const audio = findPrimaryAudioElement();
      if (audio && audio.currentSrc && audio.paused) {
        void audio.play().catch(() => {});
      }
    },

    pause() {
      const audio = findPrimaryAudioElement();
      if (audio && !audio.paused) {
        audio.pause();
      }
    },

    nextTrack() {
      const btn = document.querySelector<HTMLElement>('[data-testid="next-track-button"], button[aria-label*="Next"], button[aria-label*="下一"]');
      if (btn) {
        btn.click();
        return;
      }
      window.dispatchEvent(new KeyboardEvent('keydown', { key: 'MediaTrackNext', bubbles: true }));
    },

    previousTrack() {
      const btn = document.querySelector<HTMLElement>('[data-testid="prev-track-button"], button[aria-label*="Prev"], button[aria-label*="上一"]');
      if (btn) {
        btn.click();
        return;
      }
      window.dispatchEvent(new KeyboardEvent('keydown', { key: 'MediaTrackPrevious', bubbles: true }));
    },

    seekTo(timeSec: number) {
      const audio = findPrimaryAudioElement();
      if (!audio || !Number.isFinite(timeSec)) return;
      const duration = Number.isFinite(audio.duration) ? audio.duration : timeSec;
      audio.currentTime = Math.max(0, Math.min(duration, timeSec));
    },

    seekDelta(deltaSec: number) {
      const audio = findPrimaryAudioElement();
      if (!audio || !Number.isFinite(deltaSec)) return;
      this.seekTo((audio.currentTime || 0) + deltaSec);
    },

    setVolume(volume: number) {
      const clamped = Math.max(0, Math.min(1, volume));
      const audios = Array.from(document.querySelectorAll<HTMLAudioElement>('audio'));
      for (const audio of audios) {
        audio.volume = clamped;
      }
    },

    setVisualizerMode(mode: FoliaVisualizerModeId) {
      try {
        window.localStorage.setItem('visualizer_mode', mode);
      } catch {
        // Ignore storage errors
      }
      window.dispatchEvent(new CustomEvent('folia-tv:set-visualizer', { detail: { mode } }));
    },

    setBackgroundMode(mode: FoliaBackgroundModeId) {
      try {
        window.localStorage.setItem('visualizer_background_mode', mode);
      } catch {
        // Ignore storage errors
      }
      window.dispatchEvent(new CustomEvent('folia-tv:set-background', { detail: { mode } }));
    },

    setLyricOffsetMs(offsetMs: number) {
      window.dispatchEvent(new CustomEvent('folia-tv:set-lyric-offset', { detail: { offsetMs } }));
    },

    navigateView(view: 'home' | 'player' | 'lattice') {
      window.dispatchEvent(new CustomEvent('folia-tv:navigate-view', { detail: { view } }));
    },

    triggerSearch(query: string, source?: string) {
      window.dispatchEvent(new CustomEvent('folia-tv:search', { detail: { query, source } }));
    },

    async playLocalTrack(track: TvLocalTrack) {
      window.dispatchEvent(new CustomEvent('folia-tv:play-local-track', { detail: { track } }));
    },
  };

  return { ...defaultAdapter, ...overrides };
}

export class FoliaTvRemoteBridge {
  private readonly host: FoliaHostAdapter;
  private readonly navigator: TvSpatialNavigator;
  private readonly callbacks: RemoteBridgeCallbacks;
  private readonly processedIds = new Set<string>();
  private pollTimer: ReturnType<typeof setInterval> | null = null;
  private snapshotTimer: ReturnType<typeof setInterval> | null = null;
  private nativeKeyListener: ((event: Event) => void) | null = null;

  constructor(
    host: FoliaHostAdapter,
    navigator: TvSpatialNavigator,
    callbacks: RemoteBridgeCallbacks,
  ) {
    this.host = host;
    this.navigator = navigator;
    this.callbacks = callbacks;
  }

  start(): void {
    if (this.pollTimer) return;

    this.pollTimer = setInterval(() => {
      void this.pollOnce();
    }, 450);

    this.snapshotTimer = setInterval(() => {
      void pushPlaybackSnapshotToNative(this.host.getSnapshot());
    }, 1000);

    // Android MainActivity dispatches CustomEvent('folia-tv-native-key', { detail: { key } })
    this.nativeKeyListener = (event: Event) => {
      const detail = (event as CustomEvent<{ key?: string }>).detail;
      if (!detail?.key) return;
      void this.handleCommand({
        id: `native-${Date.now()}-${Math.random().toString(36).slice(2, 7)}`,
        type: 'dpad',
        key: detail.key as TvRemoteCommand extends { type: 'dpad'; key: infer K } ? K : never,
      });
    };
    window.addEventListener('folia-tv-native-key', this.nativeKeyListener);
  }

  stop(): void {
    if (this.pollTimer) {
      clearInterval(this.pollTimer);
      this.pollTimer = null;
    }
    if (this.snapshotTimer) {
      clearInterval(this.snapshotTimer);
      this.snapshotTimer = null;
    }
    if (this.nativeKeyListener) {
      window.removeEventListener('folia-tv-native-key', this.nativeKeyListener);
      this.nativeKeyListener = null;
    }
  }

  async pollOnce(): Promise<void> {
    const commands = await pollNativeRemoteCommands();
    for (const command of commands) {
      await this.handleCommand(command);
    }
  }

  async handleCommand(command: TvRemoteCommand): Promise<void> {
    if (command.id) {
      if (this.processedIds.has(command.id)) return;
      this.processedIds.add(command.id);
      if (this.processedIds.size > 300) {
        const oldest = this.processedIds.values().next().value;
        if (oldest) this.processedIds.delete(oldest);
      }
    }

    switch (command.type) {
      case 'play-pause':
        this.host.playPause();
        break;
      case 'play':
        this.host.play();
        break;
      case 'pause':
        this.host.pause();
        break;
      case 'next':
        this.host.nextTrack();
        break;
      case 'previous':
        this.host.previousTrack();
        break;
      case 'seek':
        this.host.seekTo(command.timeSec);
        break;
      case 'seek-delta':
        this.host.seekDelta(command.deltaSec);
        break;
      case 'set-volume':
        this.host.setVolume(command.volume);
        break;
      case 'set-visualizer':
        this.host.setVisualizerMode(command.mode);
        break;
      case 'set-background':
        this.host.setBackgroundMode(command.mode);
        break;
      case 'set-lyric-offset':
        this.host.setLyricOffsetMs(command.offsetMs);
        break;
      case 'toggle-hud':
        this.callbacks.onToggleHud(command.open);
        break;
      case 'navigate-view':
        this.host.navigateView(command.view);
        break;
      case 'search-query':
        this.host.triggerSearch(command.query, command.source);
        break;
      case 'scan-local-music':
        await this.callbacks.onRequestLocalScan();
        break;
      case 'play-local-track': {
        const track = this.callbacks.getLocalTracks().find((t) => t.id === command.trackId);
        if (track) {
          await this.host.playLocalTrack(track);
        }
        break;
      }
      case 'update-config': {
        const merged = applyAndPersistTvRuntimeConfig({
          ...loadTvRuntimeConfig(),
          ...command.patch,
        });
        await saveNativeRuntimeConfig(merged);
        await setNativeKeepScreenOn(merged.keepScreenOn);
        this.callbacks.onConfigUpdated(merged);
        break;
      }
      case 'dpad': {
        switch (command.key) {
          case 'up':
          case 'down':
          case 'left':
          case 'right':
            this.navigator.move(command.key);
            break;
          case 'center':
            this.navigator.activateCurrent();
            break;
          case 'menu':
            this.callbacks.onToggleHud();
            break;
          case 'back':
            window.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
            break;
          case 'play-pause':
            this.host.playPause();
            break;
          case 'next':
            this.host.nextTrack();
            break;
          case 'previous':
            this.host.previousTrack();
            break;
        }
        break;
      }
    }

    await pushPlaybackSnapshotToNative(this.host.getSnapshot());
  }
}
