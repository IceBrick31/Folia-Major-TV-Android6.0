// folia-tv/tv-addon/index.ts
// Entry point mounted alongside Folia's web bootstrap. Initializes TV spatial navigation,
// runtime API config hydration, native local/USB music bridge, LAN remote bridge, and TV HUD.

import React, { useCallback, useEffect, useState } from 'react';
import ReactDOM from 'react-dom/client';
import './tvStyles.css';
import { TvOverlayApp, type TvHudTab } from './TvOverlayApp';
import {
  applyAndPersistTvRuntimeConfig,
  loadTvRuntimeConfig,
} from './runtimeConfig';
import {
  loadNativeRuntimeConfig,
  saveNativeRuntimeConfig,
  scanNativeLocalMusic,
  setNativeKeepScreenOn,
} from './nativeBridge';
import { TvSpatialNavigator } from './spatialNav';
import {
  createDefaultFoliaHostAdapter,
  FoliaTvRemoteBridge,
  type FoliaHostAdapter,
} from './remoteBridge';
import type { FoliaTvRuntimeConfig, TvLocalTrack, TvPlaybackSnapshot, TvRemoteCommand } from './types';

export interface MountFoliaTvOptions {
  hostOverrides?: Partial<FoliaHostAdapter>;
}

const FoliaTvRoot: React.FC<{
  navigator: TvSpatialNavigator;
  host: FoliaHostAdapter;
}> = ({ navigator, host }) => {
  const [isOpen, setIsOpen] = useState(false);
  const [activeTab, setActiveTab] = useState<TvHudTab>('stage');
  const [config, setConfig] = useState<FoliaTvRuntimeConfig>(() => applyAndPersistTvRuntimeConfig(loadTvRuntimeConfig()));
  const [snapshot, setSnapshot] = useState<TvPlaybackSnapshot>(() => host.getSnapshot());
  const [localTracks, setLocalTracks] = useState<TvLocalTrack[]>([]);
  const [scannedDirs, setScannedDirs] = useState<string[]>([]);
  const [isScanningLocal, setIsScanningLocal] = useState(false);
  const [storagePermissionRequired, setStoragePermissionRequired] = useState(false);

  const handleScanLocal = useCallback(async (): Promise<TvLocalTrack[]> => {
    setIsScanningLocal(true);
    try {
      const result = await scanNativeLocalMusic(true);
      setLocalTracks(result.tracks);
      setScannedDirs(result.scannedDirs);
      setStoragePermissionRequired(Boolean(result.permissionRequired));
      return result.tracks;
    } finally {
      setIsScanningLocal(false);
    }
  }, []);

  const handleSaveConfig = useCallback(async (patch: Partial<FoliaTvRuntimeConfig>) => {
    const merged = applyAndPersistTvRuntimeConfig({ ...loadTvRuntimeConfig(), ...patch });
    setConfig(merged);
    await saveNativeRuntimeConfig(merged);
    await setNativeKeepScreenOn(merged.keepScreenOn);
  }, []);

  const [bridge] = useState(
    () =>
      new FoliaTvRemoteBridge(host, navigator, {
        onToggleHud: (open) => setIsOpen((prev) => (typeof open === 'boolean' ? open : !prev)),
        onConfigUpdated: (next) => setConfig(next),
        onRequestLocalScan: handleScanLocal,
        getLocalTracks: () => localTracks,
      }),
  );

  useEffect(() => {
    // Hydrate persisted Android SharedPreferences config on startup
    void loadNativeRuntimeConfig().then((nativeCfg) => {
      if (Object.keys(nativeCfg).length > 0) {
        const merged = applyAndPersistTvRuntimeConfig({ ...loadTvRuntimeConfig(), ...nativeCfg });
        setConfig(merged);
        void setNativeKeepScreenOn(merged.keepScreenOn);
      }
    });

    bridge.start();
    const timer = setInterval(() => setSnapshot(host.getSnapshot()), 1000);

    window.__FOLIA_TV_API__ = {
      openHud: (tab) => {
        if (tab) setActiveTab(tab);
        setIsOpen(true);
      },
      closeHud: () => setIsOpen(false),
      toggleHud: () => setIsOpen((prev) => !prev),
      dispatchRemoteCommand: (cmd: TvRemoteCommand) => bridge.handleCommand(cmd),
      getConfig: () => loadTvRuntimeConfig(),
      updateConfig: async (patch) => {
        await handleSaveConfig(patch);
        return loadTvRuntimeConfig();
      },
    };

    return () => {
      clearInterval(timer);
      bridge.stop();
    };
  }, [bridge, handleSaveConfig, host]);

  const handleDispatch = useCallback(
    async (command: TvRemoteCommand) => {
      await bridge.handleCommand(command);
      setSnapshot(host.getSnapshot());
    },
    [bridge, host],
  );

  const focusFirstInHud = useCallback(() => {
    navigator.focusFirstInActiveScope();
  }, [navigator]);

  return (
    <TvOverlayApp
      isOpen={isOpen}
      activeTab={activeTab}
      config={config}
      snapshot={snapshot}
      localTracks={localTracks}
      scannedDirs={scannedDirs}
      isScanningLocal={isScanningLocal}
      storagePermissionRequired={storagePermissionRequired}
      onSelectTab={setActiveTab}
      onToggleOpen={(open) => setIsOpen((prev) => (typeof open === 'boolean' ? open : !prev))}
      onDispatchCommand={handleDispatch}
      onSaveConfig={handleSaveConfig}
      onScanLocal={handleScanLocal}
      onFocusFirstInHud={focusFirstInHud}
    />
  );
};

let mounted = false;

export function mountFoliaTv(options: MountFoliaTvOptions = {}): void {
  if (mounted || typeof document === 'undefined') return;
  mounted = true;

  const host = createDefaultFoliaHostAdapter(options.hostOverrides);
  const navigator = new TvSpatialNavigator({
    onMenu: () => {
      window.__FOLIA_TV_API__?.toggleHud();
      return true;
    },
    onBack: () => {
      const hudBackdrop = document.querySelector('.folia-tv-hud-backdrop');
      if (hudBackdrop) {
        window.__FOLIA_TV_API__?.closeHud();
        return true;
      }
      return false;
    },
    onMediaKey: (action) => {
      if (action === 'play-pause') host.playPause();
      else if (action === 'next') host.nextTrack();
      else if (action === 'previous') host.previousTrack();
    },
  });

  navigator.start();

  const container = document.createElement('div');
  container.id = 'folia-tv-overlay-root';
  document.body.appendChild(container);

  const root = ReactDOM.createRoot(container);
  root.render(
    <React.StrictMode>
      <FoliaTvRoot navigator={navigator} host={host} />
    </React.StrictMode>,
  );
}

export * from './types';
export * from './runtimeConfig';
export * from './spatialNav';
export * from './remoteBridge';
export * from './nativeBridge';
