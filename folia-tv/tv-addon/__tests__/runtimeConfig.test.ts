// folia-tv/tv-addon/__tests__/runtimeConfig.test.ts
import { beforeEach, describe, expect, it } from 'vitest';
import {
  applyAndPersistTvRuntimeConfig,
  loadTvRuntimeConfig,
  normalizeHttpBaseUrl,
  resolveOnlineSourceApiBase,
  sanitizeTvRuntimeConfig,
} from '../runtimeConfig';

describe('runtimeConfig', () => {
  beforeEach(() => {
    window.localStorage.clear();
    delete window.__FOLIA_RUNTIME_CONFIG__;
    delete window.Capacitor;
  });

  it('normalizes valid HTTP/HTTPS URLs and rejects unsafe schemes', () => {
    expect(normalizeHttpBaseUrl('http://192.168.1.10:3300///')).toBe('http://192.168.1.10:3300');
    expect(normalizeHttpBaseUrl('https://music.example.com/api/')).toBe('https://music.example.com/api');
    expect(normalizeHttpBaseUrl('/api/qq/')).toBe('/api/qq');
    expect(normalizeHttpBaseUrl('javascript:alert(1)')).toBe('');
    expect(normalizeHttpBaseUrl('file:///etc/passwd')).toBe('');
  });

  it('clamps overscan and syncs Navidrome credentials into Folia localStorage keys', () => {
    const saved = applyAndPersistTvRuntimeConfig(
      sanitizeTvRuntimeConfig({
        neteaseApiBase: 'http://192.168.1.5:3300/',
        navidromeUrl: 'http://192.168.1.5:4533/',
        navidromeUsername: 'hayley',
        navidromePassword: 'secret',
        overscanPx: 140,
      }),
    );

    expect(saved.overscanPx).toBe(80);
    expect(saved.neteaseApiBase).toBe('http://192.168.1.5:3300');
    expect(loadTvRuntimeConfig().neteaseApiBase).toBe('http://192.168.1.5:3300');
    expect(window.localStorage.getItem('navidrome_enabled')).toBe('true');
    expect(JSON.parse(window.localStorage.getItem('navidrome_config')!)).toEqual({
      url: 'http://192.168.1.5:4533',
      username: 'hayley',
      password: 'secret',
    });
  });

  it('wraps external API URLs with native CORS proxy path when running in Capacitor Android', () => {
    applyAndPersistTvRuntimeConfig(
      sanitizeTvRuntimeConfig({
        neteaseApiBase: 'http://192.168.1.5:3300',
        useNativeCorsProxy: true,
      }),
    );

    // Browser mode returns direct URL
    expect(resolveOnlineSourceApiBase('netease')).toBe('http://192.168.1.5:3300');

    // Capacitor native mode routes through local EmbeddedTvServer OkHttp proxy (preserves POST bodies)
    window.Capacitor = { isNativePlatform: () => true };
    expect(resolveOnlineSourceApiBase('netease')).toBe(
      `http://127.0.0.1:28970/api/tv-proxy/netease/${encodeURIComponent('http://192.168.1.5:3300')}`,
    );
  });
});
