import type { CapacitorConfig } from '@capacitor/cli';

const config: CapacitorConfig = {
  appId: 'top.izuna.foliatv',
  appName: 'Folia TV',
  webDir: 'dist',
  server: {
    // Use http://localhost so LAN Navidrome / NAS / self-hosted NetEase/QQ/KuGou APIs work
    // cleanly without mixed-content blocks, while remaining a secure context on localhost.
    androidScheme: 'http',
    hostname: 'localhost',
    cleartext: true,
  },
  android: {
    allowMixedContent: true,
    captureInput: false,
    webContentsDebuggingEnabled: true,
    backgroundColor: '#09090b',
  },
};

export default config;
