// folia-tv/tv-addon/nativeBridge.ts
// Safe adapter around the Android TV Capacitor FoliaTv plugin with graceful web preview fallback.

import {
  DEFAULT_TV_RUNTIME_CONFIG,
  type FoliaTvNativeBridge,
  type FoliaTvRuntimeConfig,
  type TvLanInfo,
  type TvLocalTrack,
  type TvPlaybackSnapshot,
  type TvRemoteCommand,
} from './types';

function getNativePlugin(): FoliaTvNativeBridge | null {
  if (typeof window === 'undefined') return null;
  return window.Capacitor?.Plugins?.FoliaTv ?? null;
}

export function isAndroidTvNativeRuntime(): boolean {
  if (typeof window === 'undefined') return false;
  return Boolean(window.Capacitor?.isNativePlatform?.() && getNativePlugin());
}

export async function getTvLanInfo(): Promise<TvLanInfo> {
  const plugin = getNativePlugin();
  if (plugin) {
    try {
      return await plugin.getLanInfo();
    } catch (error) {
      console.warn('[FoliaTV] getLanInfo failed:', error);
    }
  }

  const host = typeof window !== 'undefined' ? window.location.hostname || '127.0.0.1' : '127.0.0.1';
  const port = DEFAULT_TV_RUNTIME_CONFIG.lanPort;
  return {
    ipAddress: host,
    port,
    remoteUrl: `http://${host}:${port}/remote`,
    serverRunning: false,
    isAndroidTv: false,
    deviceModel: 'Browser Preview',
    androidVersion: 'N/A',
    webViewVersion: typeof navigator !== 'undefined' ? navigator.userAgent : 'unknown',
  };
}

export async function loadNativeRuntimeConfig(): Promise<Partial<FoliaTvRuntimeConfig>> {
  const plugin = getNativePlugin();
  if (!plugin) return {};
  try {
    return await plugin.getRuntimeConfig();
  } catch (error) {
    console.warn('[FoliaTV] getRuntimeConfig failed:', error);
    return {};
  }
}

export async function saveNativeRuntimeConfig(config: FoliaTvRuntimeConfig): Promise<boolean> {
  const plugin = getNativePlugin();
  if (!plugin) return false;
  try {
    const res = await plugin.saveRuntimeConfig(config);
    return res.saved;
  } catch (error) {
    console.warn('[FoliaTV] saveRuntimeConfig failed:', error);
    return false;
  }
}

export async function scanNativeLocalMusic(includeUsb = true): Promise<{
  tracks: TvLocalTrack[];
  scannedDirs: string[];
  permissionRequired?: boolean;
}> {
  const plugin = getNativePlugin();
  if (!plugin) {
    return { tracks: [], scannedDirs: [] };
  }
  try {
    return await plugin.scanLocalMusic({ includeUsb });
  } catch (error) {
    console.warn('[FoliaTV] scanLocalMusic failed:', error);
    return { tracks: [], scannedDirs: [] };
  }
}

export async function requestNativeStoragePermission(): Promise<boolean> {
  const plugin = getNativePlugin();
  if (!plugin) return false;
  try {
    const res = await plugin.requestStoragePermission();
    return res.granted;
  } catch (error) {
    console.warn('[FoliaTV] requestStoragePermission failed:', error);
    return false;
  }
}

export async function pushPlaybackSnapshotToNative(snapshot: TvPlaybackSnapshot): Promise<void> {
  const plugin = getNativePlugin();
  if (!plugin) return;
  try {
    await plugin.updatePlaybackSnapshot(snapshot);
  } catch {
    // Non-fatal: background sync retries on next tick.
  }
}

export async function pollNativeRemoteCommands(): Promise<TvRemoteCommand[]> {
  const plugin = getNativePlugin();
  if (!plugin) return [];
  try {
    const res = await plugin.pollRemoteCommands();
    return Array.isArray(res?.commands) ? res.commands : [];
  } catch {
    return [];
  }
}

export async function setNativeKeepScreenOn(enabled: boolean): Promise<void> {
  const plugin = getNativePlugin();
  if (!plugin) return;
  try {
    await plugin.setKeepScreenOn({ enabled });
  } catch (error) {
    console.warn('[FoliaTV] setKeepScreenOn failed:', error);
  }
}

export function detectWebGl2Support(): boolean {
  if (typeof document === 'undefined') return false;
  try {
    const canvas = document.createElement('canvas');
    return Boolean(canvas.getContext('webgl2'));
  } catch {
    return false;
  }
}
