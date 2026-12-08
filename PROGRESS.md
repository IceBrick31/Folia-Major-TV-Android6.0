# Folia TV APK — 开发进度与恢复账本 (Progress & Resume Ledger)

> 本文件用于记录基于 [`chthollyphile/folia-major`](https://github.com/chthollyphile/folia-major) 并吸收 [`morluto/rea`](https://github.com/morluto/rea) 工程与证据驱动分析方法论打造的 **Android TV 端 APK（Folia TV）** 的完整进度、已验证项与待办事项。
>
> **中断恢复说明**：如果会话因额度或其他原因中断，下次直接说「按 `PROGRESS.md` 继续」即可从下方 **未完成 / 下一阶段待办** 无缝接续。

---

## 0. 当前状态总览 (Current Snapshot)

- **最后更新**：2026-12-07
- **当前里程碑**：**v0.1 电视端完整工程源码 + Android TV 原生插件 + 手机扫码遥控 + GitHub Actions 自动打包 APK 流水线已完成并完成本地校验**
- **已确认技术路线（用户选择）**：
  1. **架构**：WebView / Capacitor 7 混合壳（`folia-tv/`），直接打包 `folia-major` Web 端以保留全部 **18 种歌词动画** 与 **6 种背景**。
  2. **功能范围**：全量覆盖（局域网手机扫码遥控/免打字配置 + 本地/U盘音乐 + Navidrome + 网易云 + QQ 音乐 + 酷狗音乐）。
  3. **编译策略**：本机不安装 JDK / Android SDK，通过 GitHub Actions（`.github/workflows/build-tv-apk.yml`）云端自动构建并产出可安装 `.apk`。

---

## 1. 学习笔记与证据账本 (Study Ledger)

### 1.1 从 `chthollyphile/folia-major` 提取的关键代码事实 (Observed)
- **内置 18 种全屏歌词动效** (`references/folia-major/src/types/visualizerModes.ts`)：`classic`, `cadenza`, `fume`, `partita`, `cappella`, `claddagh`, `monet`, `diorama`, `nebbia`, `sonnet`, `tempera`, `lumiere`, `hanabi`, `machi`, `metaphor`, `pendolo`, `tilt`, `still`。
- **内置 6 种背景模式**：`latent`, `common`, `monet`, `nomand`, `sora`, `url`。
- **Web 端音源注入点** (`src/services/onlineMusic/web/{netease,qq,kugou}.ts`)：原生仅读取构建期 `VITE_*_API_BASE`；已通过 `prepare-folia-web.mjs` 补丁改为优先读取运行时配置 + Android 原生 CORS 代理。
- **歌词跨域中继** (`src/services/lyricProxy.ts`)：Web 端请求 `/api/lyric-proxy?url=...`；已补丁在 Android Capacitor 环境下直连本机 `http://127.0.0.1:28970/api/lyric-proxy`（支持 GET/POST）。
- **歌词解析真源** (`src/utils/lyrics/parserCore.ts`)：导出 `parseLyricsByFormat(format, content)`，支持 `lrc`, `enhanced-lrc`, `yrc`, `qrc`, `krc`, `awlrc`, `vtt`, `ttml`。
- **Navidrome 凭据存储键** (`src/services/navidromeService.ts`)：`navidrome_config` 与 `navidrome_enabled`，已与 TV 运行时配置自动双向同步。
- **本地音乐库限制** (`src/services/localLibraryAvailability.ts`)：浏览器端依赖 `window.showDirectoryPicker`（Android WebView 不支持），因此电视端独立实现了原生 `LocalMusicScanner.kt` + HTTP Range 流式播放接入 Folia 舞台。

### 1.2 从 `morluto/rea` 吸收的工程实践
- **先查证再编码（Inspect → Trace → Reconstruct）**：通过源码实查修正了 `parseLyrics` → `parseLyricsByFormat` 的真实导出名，并提前规避了 Android WebView `shouldInterceptRequest` 丢失 HTTP POST 请求体的隐患（将原生 CORS 代理与歌词代理直接路由至 `EmbeddedTvServer` 的 `127.0.0.1:28970`）。
- **依赖向内收敛与清晰所有权**：`tv-addon/types.ts`（契约）→ `runtimeConfig.ts` / `nativeBridge.ts`（配置与桥接）→ `spatialNav.ts` / `remoteBridge.ts`（交互与指令引擎）→ `TvOverlayApp.tsx`（10ft 电视 UI）。
- **静态审计与诚实覆盖率报告**：编写 `scripts/verify-android-project.mjs` 校验 Manifest Leanback 声明、资源、Kotlin 插件与 CI，并明确区分「本机已实测通过」与「待 GitHub Actions / 真机实测」。

---

## 2. 已完成项清单 (Completed)

### Phase 1: 调研与规划
- [x] 克隆并研读 `references/folia-major` 与 `references/rea`
- [x] 本机环境检测（Git、Node v24.18.0 可用；按用户要求不安装本机 JDK/Android SDK）
- [x] 建立并持续更新 `PROGRESS.md` 与根目录 `.gitignore`

### Phase 2: Folia TV 混合壳前端与遥控器层 (`folia-tv/tv-addon/` & `folia-tv/phone-remote/`)
- [x] `folia-tv/package.json`、`tsconfig.json`、`vitest.config.ts`、`capacitor.config.ts`
- [x] `tv-addon/types.ts` — 18 种歌词动效/6 种背景清单、运行时配置、本地曲目、遥控指令与原生插件类型契约
- [x] `tv-addon/runtimeConfig.ts` — 动态 NetEase/QQ/KuGou/Navidrome/AI 地址解析、URL 校验、Overscan 边界保护、原生 CORS 代理路由（`http://127.0.0.1:28970/api/tv-proxy/...`）及 Navidrome localStorage 同步
- [x] `tv-addon/spatialNav.ts` — 2D 几何 TV D-Pad 空间焦点导航引擎（弹窗焦点锁定、滑杆步进、焦点平滑滚动、媒体键/菜单键/返回键拦截）
- [x] `tv-addon/nativeBridge.ts` — Capacitor `FoliaTv` 插件安全封装与浏览器预览降级
- [x] `tv-addon/remoteBridge.ts` — 局域网手机遥控指令轮询、去重、Android 原生按键事件桥接、播放状态快照上报
- [x] `tv-addon/TvOverlayApp.tsx` & `tvStyles.css` & `index.tsx` — 10 英尺玻璃质感电视控制台 HUD（舞台控制 / 18 种动效与 6 种背景速切 / 本机与 U 盘音乐扫描播放 / 手机扫码二维码 / 多音源设置与 WebGL2 诊断）
- [x] `phone-remote/` (`index.html`, `remote.css`, `remote.js`) — 零外部依赖局域网手机伴侣遥控页（播放进度条、搜歌推送、虚拟方向键、18 种动效切换、本机/U盘点歌、免打字配置网易云/QQ/酷狗/Navidrome）

### Phase 3: Android TV 原生工程与插件 (`folia-tv/android/`)
- [x] 完整 Gradle 8.11 / AGP 8.7 / Kotlin 2.0 / Capacitor 7 Android 工程骨架（`build.gradle`, `settings.gradle`, `variables.gradle`, `gradle.properties`, `app/build.gradle`, `proguard-rules.pro`）
- [x] `AndroidManifest.xml` — `LEANBACK_LAUNCHER` + `LAUNCHER`、`android.software.leanback required="false"`、`touchscreen required="false"`、TV Banner、硬件加速、前台媒体播放服务与音频权限
- [x] Android TV 资源：`res/drawable/tv_banner.xml`（Folia 经典四色 F 矢量 TV Banner）、自适应图标、`network_security_config.xml`（允许局域网 NAS/Navidrome 明文 HTTP）
- [x] `TvConfigStore.kt` — SharedPreferences 持久化 + 动态 `/runtime-config.js` 注入
- [x] `LyricProxyAllowlist.kt` — 与 `folia-major` 对齐的 QQ/酷狗/AMLL 歌词代理域名白名单
- [x] `LocalMusicScanner.kt` — MediaStore + `/storage/*` 外接 U 盘扫描，自动配对同目录 `.ttml/.yrc/.qrc/.krc/.vtt/.lrc` 歌词与封面
- [x] `EmbeddedTvServer.kt` — NanoHTTPD + OkHttp 局域网服务（端口 28970）：手机遥控 Web UI、指令同步、原生 CORS 代理（保留 POST 请求体与 Cookie）、本地/U盘音频 HTTP `206 Partial Content` 断点流式传输
- [x] `TvServerService.kt` — Android 前台媒体服务 + `MediaSessionCompat`（支持 HDMI-CEC 与遥控器硬件媒体键）
- [x] `FoliaTvBridgeWebViewClient.kt` — 拦截 `/runtime-config.js`、`/api/lyric-proxy`、`/api/tv-local/*` 并流式转发
- [x] `FoliaTvPlugin.kt` — Capacitor 原生插件（LAN IP、运行时配置、本地/U盘扫描与权限申请、快照/指令队列、屏幕常亮、设备诊断）
- [x] `MainActivity.kt` — 全屏沉浸式 Leanback `BridgeActivity`、WebView 硬件加速/免手势自动播放/混合内容配置、电视遥控器物理按键转发

### Phase 4: 集成脚本、CI 自动打包与本机验证
- [x] `folia-tv/scripts/prepare-folia-web.mjs` — 可重复执行的无侵入式上游补丁脚本（已对真实 `references/folia-major` v0.8.2 做隔离演练验证）
- [x] `folia-tv/scripts/build-phone-remote.mjs` — 同步手机遥控器资源至 Android `assets/remote/`
- [x] `folia-tv/scripts/verify-android-project.mjs` — 28 项 Android TV 静态审计脚本
- [x] `.github/workflows/build-tv-apk.yml` — 一键云端打包 Debug / Release APK（含 `aapt2 dump badging` 校验与 Artifact 上传）
- [x] `folia-tv/README.md` — 中文构建、安装与使用说明

### 本机实测验证结果 (Verified Locally)
- [x] `tsc --noEmit`（TypeScript 严格模式）：**通过（0 错误）**
- [x] `vitest run`：**3 个测试套件 / 8 项单元测试全部通过**（`spatialNav`, `runtimeConfig`, `remoteBridge`）
- [x] `build-phone-remote.mjs`：**3 个静态资源已同步到 `android/app/src/main/assets/remote/`**
- [x] `verify-android-project.mjs`：**28/28 静态审计全部通过**
- [x] `prepare-folia-web.mjs` 隔离补丁演练（针对 `references/folia-major` v0.8.2）：**5 处补丁全部精准命中**

---

## 3. 尚未完成 / 后续待办清单 (Remaining / Next Steps)

> 以下项目因为本机未安装 JDK/Android SDK 或需要真机电视环境，尚未运行验证；下次继续时可按优先级逐项推进：

### 高优先级（首次打包与真机验证）
- [x] **触发首次 GitHub Actions 构建**（`Build Folia TV APK` 云端全流程跑通：修复 `secrets` 条件写法、改用 runner 内置 `sdkmanager`、升级 JDK 21 对齐 Capacitor 7、修复 `EmbeddedTvServer.kt` 嵌套注释，成功产出 `folia-tv-apk` Artifact）
- [ ] **真机电视 / Android TV 模拟器实测**：
  - [ ] 检验电视桌面 Leanback Banner 图标显示与启动
  - [ ] 检验物理遥控器方向键 / 确认键 / 返回键 / 菜单键在 Folia 首页、曲库、设置弹窗与全屏歌词舞台的焦点流畅度
  - [ ] 检验局域网手机扫码打开 `http://<电视IP>:28970/remote` 进行配置、搜歌与切动效
  - [ ] 检验外接 U 盘与电视存储扫描播放 + 同目录 `.lrc/.yrc/.qrc/.ttml` 歌词渲染
  - [ ] 检验低内存电视盒上 WebGL2 重度特效（`nebbia` / `diorama` / `lumiere`）的帧率与降级策略

### 中优先级（体验打磨与功能增强）
- [ ] **本地曲库完整队列管理**：当前 U 盘/本地单曲点击可直推 Folia 舞台播放；后续可扩展「整张文件夹/专辑加入播放队列」与自动下一首连播
- [ ] **在线搜索结果直返手机端**：目前手机端搜歌会推送到电视端打开搜索面板；后续可在 `mountFoliaTv.ts` 接入 `omni.search()`，让手机遥控页直接展示网易云/QQ/酷狗/Navidrome 搜索结果列表并点击即播
- [ ] **AI 主题接口原生代理**：将 `tv-addon` 中已预留的 `aiProvider` / `aiApiBase` / `aiApiKey` / `aiModel` 接入 `folia-major` 的 AI 主题请求链路，支持电视端直连 Gemini / OpenAI 兼容接口
- [ ] **电视端首次启动引导向导 (TV Onboarding)**：首次打开无音源时自动弹出「手机扫码配置向导」大卡片，降低初次上手门槛
- [ ] **APK 正式签名与自动 Release 发布**：在 GitHub Secrets 配置 Keystore 并添加 tag 触发自动发布 GitHub Release

---

## 4. 变更日志 (Session Log)

- **2026-12-07 (Session 1)**:
  - 完成 `chthollyphile/folia-major` 与 `morluto/rea` 深度研读。
  - 确定 Capacitor 7 Android TV 混合壳路线、全量音源 + 手机扫码遥控能力、以及 GitHub Actions 云端打包方案。
  - 搭建完整 `folia-tv/` 工程（TypeScript TV 插件 + 手机遥控前端 + 8 个 Kotlin 原生核心类 + Gradle/Manifest/TV Banner 资源 + CI 工作流 + README）。
  - 完成本机 `tsc`、`vitest` (8/8)、`verify-android-project` (28/28) 与上游补丁演练验证，并更新本账本。
