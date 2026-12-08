# Folia TV — Android TV 沉浸式动态歌词音乐播放器

基于 [`chthollyphile/folia-major`](https://github.com/chthollyphile/folia-major)（AGPL-3.0）构建的 **Android TV 混合壳 APK 工程**，完整保留 Folia Web 端全部 **18 种全屏歌词动效** 与 **6 种背景氛围**，并针对 10 英尺大屏遥控器场景补齐原生电视能力。

---

## 核心特性

1. **完整保留 Folia 18 种歌词动画与 6 种背景**
   - 经典、浮名、绘光、云阶、心象、时计、莫奈、镜台、雾笺、商籁、凝彩、花火、町景、隐喻、群唱、环诗、倾诉、静。
2. **10 英尺遥控器 D-Pad 空间导航与电视舞台控制台**
   - 2D 几何空间焦点引擎（`tv-addon/spatialNav.ts`）+ 高对比电视焦点环 + 边缘 Overscan 安全距。
   - 遥控器按 **菜单键 (`MENU`)** 呼出 **Folia TV 控制台 HUD**：一键切动效/背景、控播、调歌词偏移、扫描 U 盘音乐、查看手机扫码二维码。
   - 支持 HDMI-CEC / 遥控器媒体播放暂停、上一曲、下一曲硬件按键（`MediaSessionCompat`）。
3. **局域网手机扫码遥控与免打字配置 (`http://<电视IP>:28970/remote`)**
   - Android 原生内置 `EmbeddedTvServer`（前台服务 `TvServerService`），在电视端展示二维码。
   - 手机扫码即可：搜歌点歌、虚拟遥控器方向键、一键切 18 种动效、直接用手机键盘填写网易云/QQ/酷狗 API 与 Navidrome 服务器地址！
4. **多音源全覆盖**
   - **本地存储 & U 盘**：`LocalMusicScanner.kt` 原生扫描电视存储与 `/storage/` 外接 U 盘音频（FLAC/MP3/M4A/WAV/OGG/OPUS），自动配对同目录 `.ttml/.yrc/.qrc/.krc/.vtt/.lrc` 歌词与专辑封面，通过 HTTP `206 Partial Content` 流式播放。
   - **Navidrome / OpenSubsonic**：允许局域网明文 HTTP（`network_security_config.xml`），手机遥控端填写后自动同步至 Folia 内置 Navidrome 配置。
   - **网易云 / QQ 音乐 / 酷狗音乐**：支持运行时动态配置 API 地址 + Android 原生 OkHttp CORS 代理（`/api/tv-proxy/` 与 `/api/lyric-proxy`，完整保留 POST 请求体与 Cookie）。

---

## 如何打包出可安装的 `.apk`（零本机配置，推荐 GitHub Actions）

本仓库根目录已内置 [`.github/workflows/build-tv-apk.yml`](../.github/workflows/build-tv-apk.yml)：

1. 将当前仓库推送到你的 GitHub 仓库。
2. 打开 GitHub 仓库 → **Actions** → 选择 **Build Folia TV APK** → 点击 **Run workflow**。
3. 等待构建完成后，在页面底部 **Artifacts** 下载 **`folia-tv-apk`**，解压即可获得可安装的 `.apk`。
4. 如需自动产出正式签名 Release APK，可在仓库 Settings → Secrets 中配置：
   - `FOLIA_TV_KEYSTORE_BASE64`
   - `FOLIA_TV_KEYSTORE_PASSWORD`
   - `FOLIA_TV_KEY_ALIAS`
   - `FOLIA_TV_KEY_PASSWORD`

### 电视安装方式
- **U 盘安装**：将 `.apk` 拷贝到 U 盘，插上电视用文件管理器安装。
- **ADB 局域网安装**：
  ```bash
  adb connect <电视IP>:5555
  adb install -r folia-tv-debug.apk
  ```

---

## 本机校验命令（仅需 Node >= 24）

```bash
cd folia-tv
npm install
npm run check:all
```

将依次执行：
1. `tsc --noEmit`（TypeScript 严格类型检查）
2. `vitest run`（D-Pad 空间导航、运行时配置、遥控指令桥接单元测试）
3. `build-phone-remote.mjs`（同步手机遥控器资源进 Android APK assets）
4. `verify-android-project.mjs`（静态审计 AndroidManifest Leanback 声明、TV Banner、Kotlin 插件与 CI 配置）

---

## 开源协议

本项目遵循上游 `chthollyphile/folia-major` 的 **AGPL-3.0** 协议。
