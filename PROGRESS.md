# Folia TV APK — 开发进度与恢复账本 (Progress & Resume Ledger)

> 本文件用于记录基于 [`chthollyphile/folia-major`](https://github.com/chthollyphile/folia-major) 与 [`morluto/rea`](https://github.com/morluto/rea) 打造的 **Android TV 端 APK** 完整进度、真机反馈与后续待办。
>
> **中断恢复说明**：如果会话因额度或其他原因中断，下次直接说「按 `PROGRESS.md` 继续」即可无缝接续。

---

## 0. 当前状态总览 (Current Snapshot)

- **最后更新**：2026-12-08
- **目标真机硬件（用户实测反馈）**：
  - **设备**：小米电视 MIUI TV 1.3.85（稳定版）
  - **系统**：**Android 6.0.1（API 23）**
  - **硬件**：Cortex-A53 四核 1.5GHz · 2GB DDR4 · 8GB eMMC 5.1 · 双频 Wi-Fi · 蓝牙 4.2
- **双版本工程架构**：
  1. **`folia-tv-native/`（主力推荐 · v0.2 纯原生 Kotlin Android TV 版，`minSdk 23`）**：专为 Android 6.0.1+ 老电视与主流电视盒打造，**零 WebView 依赖**，硬件加速 60 帧原生 Canvas 复刻 12 种 Folia 全屏歌词动效 + Media3 ExoPlayer + 全音源 + 手机扫码点歌遥控！
  2. **`folia-tv/`（保留备用 · v0.1 Capacitor WebView 混合壳，`minSdk 26`）**：已通过 GitHub Actions 跑通出包，适合 Android 8.0+ / 新版 WebView 的现代电视。

---

## 1. v0.2 纯原生 Android 6.0+ 电视版 (`folia-tv-native/`) 已完成清单

### 核心引擎与歌词管线
- [x] **Android 6.0.1 (API 23) 兼容工程骨架**：`build.gradle.kts`, `settings.gradle.kts`, `app/build.gradle.kts` (`minSdk = 23`, `targetSdk = 35`), `AndroidManifest.xml` (`LEANBACK_LAUNCHER`, `touchscreen=false`), 纯 PNG 图标与 TV Banner（杜绝 API 26 Adaptive Icon 在 Android 6 上的兼容坑）
- [x] **Folia 全格式逐字歌词解析器** (`lyrics/LyricParser.kt`)：完整移植 `.lrc`、增强逐字 LRC、网易云 `.yrc`、QQ `.qrc`、酷狗 `.krc`、Apple `.ttml`、`.vtt`、自动间奏 `......`（>3 秒）、副歌启发标记、双语译文/音译合并
- [x] **内置离线动效演示曲目** (`lyrics/LyricDemoProvider.kt`)：纯代码合成 36 秒温暖氛围电钢 WAV + 双语 YRC 逐字演示歌词，首次打开电视不配任何服务器即可一键体验全部 12 种动效
- [x] **封面提色与 AI 主题配色引擎** (`theme/ThemeEngine.kt`)：支持 AndroidX Palette 离线封面提色 + Gemini / OpenAI 兼容接口（DeepSeek / Qwen / Kimi / GLM / ChatGPT）按歌词生成情绪配色

### 音频引擎与多音源
- [x] **Media3 ExoPlayer 音频播放中枢** (`player/FoliaPlayerController.kt`)：硬件解码 FLAC/MP3/AAC/M4A/OGG/OPUS/WAV、队列与循环/随机模式、高刷新率单调插值歌词时钟、线程安全快照缓存（规避 ExoPlayer 跨线程访问异常）
- [x] **本地存储 & 外接 U 盘扫描器** (`sources/LocalMusicScanner.kt`)：MediaStore + `/storage/*` + `/mnt/usb` + `/mnt/media_rw`（专为小米 MIUI TV 优化），自动配对同目录 `.ttml/.yrc/.qrc/.krc/.vtt/.lrc` 与专辑封面
- [x] **Navidrome / OpenSubsonic 原生客户端** (`sources/NavidromeClient.kt`)：标准 MD5(password+salt) 认证、随机/收藏/搜索、串流与结构化歌词
- [x] **网易云 / QQ / 酷狗原生客户端与跨源智能歌词匹配** (`sources/OnlineMusicClients.kt`)：含**电视大屏网易云扫码登录**、热歌榜、跨源聚合搜索 (`omniSearch`)、网易云→QQ 智能逐字歌词自动回退匹配

### 12 种原生 60fps Folia 全屏歌词动效 & 4 种背景
- [x] **4 种流光背景** (`visualizer/BackgroundRenderer.kt`)：`流光 Fluid`、`隐现 Latent`、`封面柔焦 Cover Blur`（复刻 Folia 20→96 低分辨率柔焦方案，零 RenderScript 兼容 Android 6）、`暗夜纯黑 Obsidian`
- [x] **12 种 Folia 全屏动效** (`visualizer/FoliaStageView.kt` + `LyricDrawHelpers.kt`)：
  1. `Classic`（经典逐字发光）  2. `Lumiere`（绘光舞台光束与浮尘）  3. `Fume`（浮名大字动感文字 PV）  4. `Partita`（云阶左右分栏杂志排版）
  5. `Cadenza`（心象空间散点律动）  6. `Pendolo`（时计机械齿轮与放射歌词）  7. `Monet`（莫奈左侧画框与右侧歌词轨）  8. `Tilt`（倾诉 3D 倾斜透视）
  9. `Diorama`（镜台水面倒影与涟漪）  10. `Nebbia`（雾笺雨夜光斑与滑落雨滴）  11. `Hanabi`（花火夜空烟花绽放）  12. `Still`（静 OLED 护屏）

### 电视遥控交互、手机扫码遥控与 CI 自动打包
- [x] **10 英尺原生电视界面** (`ui/MainTvActivity.kt` + `QrCodeRenderer.kt`)：全屏歌词舞台（上下键切 12 种动效、左右键切歌、确认/菜单键呼出控制台）、左侧焦点导航栏、电视端扫码登录与扫码遥控二维码
- [x] **升级版局域网手机点歌遥控台** (`service/LanRemoteServer.kt` + `assets/remote/index.html`)：手机扫码 `http://<电视IP>:28970/remote` 直接**全源聚合搜歌点击即播**、切 12 种动效/背景/字幕、触发 AI 配色、免打字填写 Navidrome/网易云/QQ/酷狗/AI 配置
- [x] **前台播放服务与媒体键支持** (`service/FoliaPlaybackService.kt`)：Android 6.0 兼容 `startService` + `MediaSessionCompat`（HDMI-CEC 与遥控器硬件媒体键）
- [x] **JUnit 单元测试** (`app/src/test/.../LyricParserTest.kt`) + **静态审计脚本** (`scripts/verify-native-project.mjs`) + **云端极速打包流** (`.github/workflows/build-native-tv-apk.yml`)

---

## 2. 待完成与后续迭代清单 (Remaining / Next Steps)

### 高优先级（立即执行）
- [ ] 将 `folia-tv-native/` 与 `.github/workflows/build-native-tv-apk.yml` 上传至 GitHub 触发 **Build Folia TV Native APK (Android 6.0+)**，下载 `folia-tv-native-apk`
- [ ] 在小米电视（MIUI TV 1.3.85 / Android 6.0.1）真机安装并验证：
  - [ ] 能否顺利解析并安装 APK（`minSdk 23`）
  - [ ] 一键体验「🎬 一键动效演示」并测试 12 种动效在 A53 1.5GHz 上的帧率与流畅度
  - [ ] 测试手机扫码打开 `http://<电视IP>:28970/remote` 搜歌点歌与配置音源
  - [ ] 测试 U 盘本地音频 + 同目录歌词扫描播放

### 中优先级（下一阶段打磨）
- [ ] **更多 Folia 桌面版特色动效原生化**：补齐 `Sonnet`（商籁分镜）、`Tempera`（凝彩反色拼贴）、`Machi`（町景霓虹）、`Cappella`（群唱气泡）、`Claddagh`（环诗）
- [ ] **完整歌单与专辑浏览页**：在 Navidrome 与网易云标签页增加「我的歌单 / 每日推荐 / 专辑封面网格」
- [ ] **真实音频频谱律动 (Audio FFT)**：接入 ExoPlayer `AudioProcessor` 实时计算低/中/高频能量，让绘光、花火、镜台涟漪随真实鼓点精准跳动
- [ ] **手动歌词搜索与候选切换**：在电视与手机端允许对匹配不准的歌曲手动选择在线歌词候选并持久化记忆
- [ ] **电视端首次启动自动聚焦与屏保防烧屏微偏移**

---

## 3. 变更日志 (Session Log)

- **2026-12-07 (Session 1)**: 完成 `folia-major` 与 `rea` 学习，构建 `folia-tv/`（Capacitor 混合壳）并通过 GitHub Actions 产出首个 APK。
- **2026-12-08 (Session 2)**: 收到用户真机反馈（小米电视 MIUI 1.3.85 / Android 6.0.1 / Cortex-A53 / 2GB 内存，无法安装 `minSdk 26` 且旧 WebView 不适配现代前端）；按用户决定构建全新 **纯原生 Kotlin Android TV 版 (`folia-tv-native/`, `minSdk 23`)**，零 WebView 依赖，完整移植逐字歌词引擎、12 种原生 60fps 动效、4 种背景、全音源、AI 配色与升级版手机扫码点歌台，并新增独立极速 CI 流水线。
