// folia-tv/scripts/verify-android-project.mjs
// Evidence-driven static audit of the Folia TV Android project (inspired by morluto/rea).
// Verifies Leanback declarations, permissions, XML resources, Kotlin plugin contracts,
// bundled phone-remote assets, and GitHub Actions APK workflow.

import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const tvRoot = path.resolve(__dirname, '..');
const repoRoot = path.resolve(tvRoot, '..');
const androidMain = path.join(tvRoot, 'android', 'app', 'src', 'main');

const checks = [];
function check(id, passed, evidence) {
  checks.push({ id, status: passed ? 'PASS' : 'FAIL', evidence });
}

// 1. AndroidManifest.xml TV & Leanback audit
const manifestPath = path.join(androidMain, 'AndroidManifest.xml');
const manifest = fs.existsSync(manifestPath) ? fs.readFileSync(manifestPath, 'utf8') : '';
check('manifest.exists', manifest.length > 0, manifestPath);
check('manifest.leanback_launcher', manifest.includes('android.intent.category.LEANBACK_LAUNCHER'), 'LEANBACK_LAUNCHER category');
check('manifest.leanback_feature_optional', /android\.software\.leanback[\s\S]*?android:required="false"/.test(manifest), 'android.software.leanback required=false');
check('manifest.touchscreen_optional', /android\.hardware\.touchscreen[\s\S]*?android:required="false"/.test(manifest), 'android.hardware.touchscreen required=false');
check('manifest.tv_banner', manifest.includes('android:banner="@drawable/tv_banner"'), '@drawable/tv_banner');
check('manifest.hardware_accel', manifest.includes('android:hardwareAccelerated="true"'), 'hardwareAccelerated=true');
check('manifest.foreground_service', manifest.includes('android:foregroundServiceType="mediaPlayback"'), 'TvServerService mediaPlayback');

// 2. Required Android resources
const requiredResources = [
  'res/drawable/tv_banner.xml',
  'res/drawable/ic_launcher_foreground.xml',
  'res/mipmap-anydpi-v26/ic_launcher.xml',
  'res/mipmap-anydpi-v26/ic_launcher_round.xml',
  'res/values/strings.xml',
  'res/values/styles.xml',
  'res/values/colors.xml',
  'res/xml/network_security_config.xml',
];
for (const rel of requiredResources) {
  const full = path.join(androidMain, rel);
  check(`resource.${rel}`, fs.existsSync(full), full);
}

// 3. Required Kotlin classes & package consistency
const ktRoot = path.join(androidMain, 'java', 'top', 'izuna', 'foliatv');
const requiredKt = [
  'MainActivity.kt',
  'FoliaTvPlugin.kt',
  'FoliaTvBridgeWebViewClient.kt',
  'EmbeddedTvServer.kt',
  'TvServerService.kt',
  'LocalMusicScanner.kt',
  'LyricProxyAllowlist.kt',
  'TvConfigStore.kt',
];
for (const file of requiredKt) {
  const full = path.join(ktRoot, file);
  const exists = fs.existsSync(full);
  const content = exists ? fs.readFileSync(full, 'utf8') : '';
  check(`kotlin.${file}`, exists && content.startsWith('package top.izuna.foliatv'), full);
}

const pluginKt = fs.readFileSync(path.join(ktRoot, 'FoliaTvPlugin.kt'), 'utf8');
check('kotlin.plugin_annotation', pluginKt.includes('@CapacitorPlugin(') && pluginKt.includes('name = "FoliaTv"'), 'FoliaTv CapacitorPlugin');

// 4. Phone remote assets synced into Android APK assets
for (const asset of ['index.html', 'remote.css', 'remote.js']) {
  const full = path.join(androidMain, 'assets', 'remote', asset);
  check(`asset.remote.${asset}`, fs.existsSync(full), full);
}

// 5. GitHub Actions workflow presence
const workflowPath = path.join(repoRoot, '.github', 'workflows', 'build-tv-apk.yml');
const workflow = fs.existsSync(workflowPath) ? fs.readFileSync(workflowPath, 'utf8') : '';
check('ci.workflow_exists', workflow.includes('assembleDebug') && workflow.includes('setup-java'), workflowPath);

const failed = checks.filter((c) => c.status === 'FAIL');
console.log(`Folia TV Android Static Verification: ${checks.length - failed.length}/${checks.length} passed`);
for (const item of checks) {
  if (item.status === 'FAIL') {
    console.error(`  [FAIL] ${item.id}: ${item.evidence}`);
  }
}

if (failed.length > 0) {
  process.exit(1);
}
