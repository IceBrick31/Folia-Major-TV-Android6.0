// folia-tv/scripts/build-phone-remote.mjs
// Syncs the standalone phone-remote web UI into Android APK assets (assets/remote/).

import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const rootDir = path.resolve(__dirname, '..');
const srcDir = path.join(rootDir, 'phone-remote');
const destDir = path.join(rootDir, 'android', 'app', 'src', 'main', 'assets', 'remote');

fs.mkdirSync(destDir, { recursive: true });

const files = ['index.html', 'remote.css', 'remote.js'];
for (const file of files) {
  const from = path.join(srcDir, file);
  const to = path.join(destDir, file);
  if (!fs.existsSync(from)) {
    throw new Error(`[build-phone-remote] Missing source file: ${from}`);
  }
  fs.copyFileSync(from, to);
}

console.log(`[build-phone-remote] Synced ${files.length} files to ${destDir}`);
