// folia-tv-native/scripts/verify-native-project.mjs
// Evidence-driven static audit for Folia TV Native Android 6.0+ (API 23) APK project.

import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const root = path.resolve(__dirname, '..');
const appMain = path.join(root, 'app', 'src', 'main');
const repoRoot = path.resolve(root, '..');

const checks = [];
const check = (id, ok, evidence) => checks.push({ id, ok, evidence });

const gradle = fs.readFileSync(path.join(root, 'app', 'build.gradle.kts'), 'utf8');
check('gradle.minSdk_23', /minSdk\s*=\s*23/.test(gradle), 'minSdk = 23 (Android 6.0.1 compatible)');
check('gradle.media3', gradle.includes('media3-exoplayer'), 'Media3 ExoPlayer dependency');
check('gradle.zxing', gradle.includes('com.google.zxing:core'), 'ZXing QR generator');

const manifest = fs.readFileSync(path.join(appMain, 'AndroidManifest.xml'), 'utf8');
check('manifest.leanback_launcher', manifest.includes('LEANBACK_LAUNCHER'), 'LEANBACK_LAUNCHER');
check('manifest.leanback_optional', /android\.software\.leanback[\s\S]*?android:required="false"/.test(manifest), 'leanback required=false');
check('manifest.touchscreen_optional', /android\.hardware\.touchscreen[\s\S]*?android:required="false"/.test(manifest), 'touchscreen required=false');
check('manifest.banner', manifest.includes('@drawable/tv_banner'), 'TV banner');
check('manifest.cleartext', manifest.includes('usesCleartextTraffic="true"'), 'LAN HTTP cleartext');

// Android 6.0.1 PNG icons (non-adaptive fallback mandatory for API 23)
for (const rel of [
  'res/mipmap-hdpi/ic_launcher.png',
  'res/mipmap-xhdpi/ic_launcher.png',
  'res/drawable-xhdpi/tv_banner.png',
  'res/drawable/bg_tv_focusable.xml',
  'res/drawable/bg_tv_pill.xml',
  'assets/remote/index.html',
]) {
  check(`res.${rel}`, fs.existsSync(path.join(appMain, rel)), rel);
}

const ktFiles = [
  'FoliaTvApp.kt',
  'domain/TrackModels.kt',
  'domain/LyricModels.kt',
  'data/TvConfigStore.kt',
  'lyrics/LyricParser.kt',
  'lyrics/LyricDemoProvider.kt',
  'theme/ThemeEngine.kt',
  'sources/LocalMusicScanner.kt',
  'sources/NavidromeClient.kt',
  'sources/OnlineMusicClients.kt',
  'player/FoliaPlayerController.kt',
  'visualizer/BackgroundRenderer.kt',
  'visualizer/LyricDrawHelpers.kt',
  'visualizer/FoliaStageView.kt',
  'service/LanRemoteServer.kt',
  'service/FoliaPlaybackService.kt',
  'ui/QrCodeRenderer.kt',
  'ui/MainTvActivity.kt',
];
const ktBase = path.join(appMain, 'java', 'top', 'izuna', 'foliatv', 'nativeapp');
for (const rel of ktFiles) {
  const full = path.join(ktBase, rel);
  check(`kt.${rel}`, fs.existsSync(full), rel);
}

check('test.LyricParserTest', fs.existsSync(path.join(root, 'app', 'src', 'test', 'java', 'top', 'izuna', 'foliatv', 'nativeapp', 'LyricParserTest.kt')), 'JUnit tests');
check('ci.native_workflow', fs.existsSync(path.join(repoRoot, '.github', 'workflows', 'build-native-tv-apk.yml')), 'GitHub Actions native APK workflow');

const failed = checks.filter((c) => !c.ok);
console.log(`Folia TV Native Static Verification: ${checks.length - failed.length}/${checks.length} passed`);
for (const f of failed) {
  console.error(`  [FAIL] ${f.id}: ${f.evidence}`);
}
if (failed.length > 0) process.exit(1);
