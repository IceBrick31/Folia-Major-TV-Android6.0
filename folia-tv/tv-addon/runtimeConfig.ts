// folia-tv/tv-addon/runtimeConfig.ts
// Single owner for resolving, validating, persisting, and applying Folia TV runtime configuration
// (NetEase/QQ/KuGou API bases, Navidrome credentials, AI provider, overscan, render quality).

import { DEFAULT_TV_RUNTIME_CONFIG, type FoliaTvRuntimeConfig, type TvRenderQuality } from './types';

export const TV_CONFIG_STORAGE_KEY = 'folia_tv_runtime_config_v1';

// Mirrors references/folia-major/src/services/navidromeService.ts lines 35-36
const FOLIA_NAVIDROME_CONFIG_KEY = 'navidrome_config';
const FOLIA_NAVIDROME_ENABLED_KEY = 'navidrome_enabled';

export type OnlineSourceKey = 'netease' | 'qq' | 'kugou';

/**
 * Normalizes a user-supplied HTTP/HTTPS base URL.
 * Returns empty string for blank or unsupported protocols (never passes javascript:/file:).
 */
export function normalizeHttpBaseUrl(raw: unknown): string {
  if (typeof raw !== 'string') return '';
  const trimmed = raw.trim();
  if (!trimmed) return '';

  // Allow relative API paths such as /api/qq
  if (trimmed.startsWith('/')) {
    return trimmed.replace(/\/+$/, '');
  }

  try {
    const parsed = new URL(trimmed);
    if (parsed.protocol !== 'http:' && parsed.protocol !== 'https:') {
      return '';
    }
    return parsed.toString().replace(/\/+$/, '');
  } catch {
    return '';
  }
}

export function clampOverscanPx(value: unknown): number {
  const num = Number(value);
  if (!Number.isFinite(num)) return DEFAULT_TV_RUNTIME_CONFIG.overscanPx;
  return Math.max(0, Math.min(80, Math.round(num)));
}

export function normalizeRenderQuality(value: unknown): TvRenderQuality {
  if (value === 'auto' || value === 'high' || value === 'balanced' || value === 'low') {
    return value;
  }
  return DEFAULT_TV_RUNTIME_CONFIG.tvRenderQuality;
}

export function sanitizeTvRuntimeConfig(
  input: Partial<FoliaTvRuntimeConfig> | null | undefined,
  base: FoliaTvRuntimeConfig = DEFAULT_TV_RUNTIME_CONFIG,
): FoliaTvRuntimeConfig {
  const raw = input ?? {};
  const lanPort = Number(raw.lanPort);
  return {
    neteaseApiBase: raw.neteaseApiBase !== undefined ? normalizeHttpBaseUrl(raw.neteaseApiBase) : base.neteaseApiBase,
    qqApiBase: raw.qqApiBase !== undefined ? normalizeHttpBaseUrl(raw.qqApiBase) : base.qqApiBase,
    kugouApiBase: raw.kugouApiBase !== undefined ? normalizeHttpBaseUrl(raw.kugouApiBase) : base.kugouApiBase,
    useNativeCorsProxy: typeof raw.useNativeCorsProxy === 'boolean' ? raw.useNativeCorsProxy : base.useNativeCorsProxy,
    navidromeUrl: raw.navidromeUrl !== undefined ? normalizeHttpBaseUrl(raw.navidromeUrl) : base.navidromeUrl,
    navidromeUsername: typeof raw.navidromeUsername === 'string' ? raw.navidromeUsername.trim() : base.navidromeUsername,
    navidromePassword: typeof raw.navidromePassword === 'string' ? raw.navidromePassword : base.navidromePassword,
    aiProvider: raw.aiProvider === 'openai' ? 'openai' : raw.aiProvider === 'gemini' ? 'gemini' : base.aiProvider,
    aiApiBase: raw.aiApiBase !== undefined ? normalizeHttpBaseUrl(raw.aiApiBase) : base.aiApiBase,
    aiApiKey: typeof raw.aiApiKey === 'string' ? raw.aiApiKey.trim() : base.aiApiKey,
    aiModel: typeof raw.aiModel === 'string' ? raw.aiModel.trim() : base.aiModel,
    overscanPx: raw.overscanPx !== undefined ? clampOverscanPx(raw.overscanPx) : base.overscanPx,
    keepScreenOn: typeof raw.keepScreenOn === 'boolean' ? raw.keepScreenOn : base.keepScreenOn,
    tvRenderQuality: raw.tvRenderQuality !== undefined ? normalizeRenderQuality(raw.tvRenderQuality) : base.tvRenderQuality,
    lanPort: Number.isInteger(lanPort) && lanPort >= 1024 && lanPort <= 65535 ? lanPort : base.lanPort,
  };
}

/**
 * Reads runtime config with clear precedence:
 * 1. Persisted localStorage (edited via TV Settings or Phone Companion Remote)
 * 2. Native-injected window.__FOLIA_RUNTIME_CONFIG__
 * 3. Defaults
 */
export function loadTvRuntimeConfig(): FoliaTvRuntimeConfig {
  const injected = typeof window !== 'undefined' ? window.__FOLIA_RUNTIME_CONFIG__ : undefined;
  let merged = sanitizeTvRuntimeConfig({
    neteaseApiBase: injected?.neteaseApiBase,
    qqApiBase: injected?.qqApiBase,
    kugouApiBase: injected?.kugouApiBase,
    useNativeCorsProxy: injected?.useNativeCorsProxy,
    navidromeUrl: injected?.navidromeUrl,
    navidromeUsername: injected?.navidromeUsername,
    navidromePassword: injected?.navidromePassword,
    aiProvider: injected?.aiProvider,
  });

  if (typeof window !== 'undefined' && window.localStorage) {
    try {
      const raw = window.localStorage.getItem(TV_CONFIG_STORAGE_KEY);
      if (raw) {
        const parsed = JSON.parse(raw) as Partial<FoliaTvRuntimeConfig>;
        merged = sanitizeTvRuntimeConfig(parsed, merged);
      }
    } catch (error) {
      console.warn('[FoliaTV] Failed to parse stored runtime config:', error);
    }
  }

  return merged;
}

/**
 * Persists TV config into localStorage, mirrors into window.__FOLIA_RUNTIME_CONFIG__,
 * and optionally synchronizes Navidrome credentials into Folia's own localStorage keys.
 */
export function applyAndPersistTvRuntimeConfig(
  config: FoliaTvRuntimeConfig,
  options: { syncNavidrome?: boolean } = {},
): FoliaTvRuntimeConfig {
  const clean = sanitizeTvRuntimeConfig(config);

  if (typeof window !== 'undefined') {
    window.__FOLIA_RUNTIME_CONFIG__ = {
      ...(window.__FOLIA_RUNTIME_CONFIG__ ?? {}),
      aiProvider: clean.aiProvider,
      neteaseApiBase: clean.neteaseApiBase,
      qqApiBase: clean.qqApiBase,
      kugouApiBase: clean.kugouApiBase,
      useNativeCorsProxy: clean.useNativeCorsProxy,
      navidromeUrl: clean.navidromeUrl,
      navidromeUsername: clean.navidromeUsername,
      navidromePassword: clean.navidromePassword,
    };

    try {
      window.localStorage.setItem(TV_CONFIG_STORAGE_KEY, JSON.stringify(clean));
    } catch (error) {
      console.warn('[FoliaTV] Failed to write runtime config to localStorage:', error);
    }

    if (options.syncNavidrome !== false && clean.navidromeUrl && clean.navidromeUsername) {
      try {
        window.localStorage.setItem(
          FOLIA_NAVIDROME_CONFIG_KEY,
          JSON.stringify({
            url: clean.navidromeUrl,
            username: clean.navidromeUsername,
            password: clean.navidromePassword,
          }),
        );
        window.localStorage.setItem(FOLIA_NAVIDROME_ENABLED_KEY, 'true');
      } catch (error) {
        console.warn('[FoliaTV] Failed to sync Navidrome credentials:', error);
      }
    }

    document.documentElement.style.setProperty('--folia-tv-overscan', `${clean.overscanPx}px`);
  }

  return clean;
}

/**
 * Resolves the effective API base URL for Folia's web online music sources (netease/qq/kugou).
 * Used by the minimal TV patch in sources/web/*.ts.
 */
export function resolveOnlineSourceApiBase(source: OnlineSourceKey, buildFallback = ''): string {
  const config = loadTvRuntimeConfig();
  const configured =
    source === 'netease'
      ? config.neteaseApiBase
      : source === 'qq'
        ? config.qqApiBase
        : config.kugouApiBase;

  const target = configured || normalizeHttpBaseUrl(buildFallback);
  if (!target) return '';

  // When running inside Android TV Capacitor shell and native CORS proxy is enabled,
  // route external http/https API servers through the local EmbeddedTvServer (127.0.0.1:<lanPort>)
  // so GET/POST/PUT request bodies and Set-Cookie headers pass through natively without CORS blocks
  // and without Android WebView's shouldInterceptRequest POST-body limitation.
  const isCapacitorNative =
    typeof window !== 'undefined' && Boolean(window.Capacitor?.isNativePlatform?.());
  if (isCapacitorNative && config.useNativeCorsProxy && /^https?:\/\//i.test(target)) {
    return `http://127.0.0.1:${config.lanPort}/api/tv-proxy/${source}/${encodeURIComponent(target)}`;
  }

  return target;
}
