// folia-tv/tv-addon/__tests__/remoteBridge.test.ts
import { describe, expect, it, vi } from 'vitest';
import { createDefaultFoliaHostAdapter, FoliaTvRemoteBridge } from '../remoteBridge';
import { TvSpatialNavigator } from '../spatialNav';
import type { TvLocalTrack } from '../types';

describe('FoliaTvRemoteBridge', () => {
  it('routes playback, visualizer, local track, and config commands and deduplicates ids', async () => {
    const playPause = vi.fn();
    const setVisualizerMode = vi.fn();
    const setBackgroundMode = vi.fn();
    const playLocalTrack = vi.fn(async () => {});
    const onToggleHud = vi.fn();
    const onConfigUpdated = vi.fn();

    const sampleTrack: TvLocalTrack = {
      id: 'usb-1',
      title: ' Scarborough Fair',
      artist: 'Folia Demo',
      album: 'USB Album',
      durationSec: 210,
      streamUrl: '/api/tv-local/file?id=usb-1',
      lyricUrl: '/api/tv-local/lyric?id=usb-1',
      lyricFormat: 'lrc',
      coverUrl: null,
      folderName: 'Music',
      storageLabel: 'USB',
      fileSizeBytes: 8_000_000,
    };

    const host = createDefaultFoliaHostAdapter({
      playPause,
      setVisualizerMode,
      setBackgroundMode,
      playLocalTrack,
    });
    const nav = new TvSpatialNavigator();
    const bridge = new FoliaTvRemoteBridge(host, nav, {
      onToggleHud,
      onConfigUpdated,
      onRequestLocalScan: async () => [sampleTrack],
      getLocalTracks: () => [sampleTrack],
    });

    await bridge.handleCommand({ id: 'cmd-1', type: 'play-pause' });
    // Duplicate ID must be ignored
    await bridge.handleCommand({ id: 'cmd-1', type: 'play-pause' });
    expect(playPause).toHaveBeenCalledTimes(1);

    await bridge.handleCommand({ id: 'cmd-2', type: 'set-visualizer', mode: 'pendolo' });
    expect(setVisualizerMode).toHaveBeenCalledWith('pendolo');

    await bridge.handleCommand({ id: 'cmd-3', type: 'set-background', mode: 'monet' });
    expect(setBackgroundMode).toHaveBeenCalledWith('monet');

    await bridge.handleCommand({ id: 'cmd-4', type: 'play-local-track', trackId: 'usb-1' });
    expect(playLocalTrack).toHaveBeenCalledWith(sampleTrack);

    await bridge.handleCommand({ id: 'cmd-5', type: 'toggle-hud', open: true });
    expect(onToggleHud).toHaveBeenCalledWith(true);

    await bridge.handleCommand({
      id: 'cmd-6',
      type: 'update-config',
      patch: { qqApiBase: 'http://192.168.1.9:3200/' },
    });
    expect(onConfigUpdated).toHaveBeenCalledWith(
      expect.objectContaining({ qqApiBase: 'http://192.168.1.9:3200' }),
    );
  });
});
