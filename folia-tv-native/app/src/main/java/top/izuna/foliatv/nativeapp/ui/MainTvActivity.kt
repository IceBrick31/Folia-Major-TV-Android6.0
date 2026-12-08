package top.izuna.foliatv.nativeapp.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import top.izuna.foliatv.nativeapp.FoliaTvApp
import top.izuna.foliatv.nativeapp.R
import top.izuna.foliatv.nativeapp.domain.BackgroundMode
import top.izuna.foliatv.nativeapp.domain.FoliaTrack
import top.izuna.foliatv.nativeapp.domain.SubtitleMode
import top.izuna.foliatv.nativeapp.domain.VisualizerMode
import top.izuna.foliatv.nativeapp.player.FoliaPlayerController
import top.izuna.foliatv.nativeapp.service.FoliaPlaybackService
import top.izuna.foliatv.nativeapp.service.LanRemoteServer
import top.izuna.foliatv.nativeapp.visualizer.FoliaStageView

/**
 * Pure native 10-foot Android TV Activity (minSdk 23 / Android 6.0.1 compatible).
 * Hosts the 60fps full-screen FoliaStageView behind a D-Pad-native translucent TV Hub overlay.
 */
class MainTvActivity : AppCompatActivity(), FoliaPlayerController.Listener {

    private val uiScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var controller: FoliaPlayerController
    private lateinit var stageView: FoliaStageView
    private lateinit var hubOverlay: LinearLayout
    private lateinit var contentContainer: LinearLayout
    private lateinit var transportLabel: TextView
    private lateinit var playPauseBtn: Button

    private var activeTab = "visualizers"
    private var lastBackPressMs = 0L
    private var qrPollJob: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = FoliaTvApp.instance
        controller = app.playerController
        controller.addListener(this)

        startPlaybackService()
        applyKeepScreenOn(controller.config.keepScreenOn)
        applyFullscreen()

        setContentView(buildRootView())
        showTab("visualizers")
        hubOverlay.visibility = View.VISIBLE
        updateTransportHeader()
    }

    override fun onDestroy() {
        qrPollJob?.cancel()
        controller.removeListener(this)
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applyFullscreen()
    }

    override fun onPlaybackChanged() {
        applyKeepScreenOn(controller.config.keepScreenOn)
        updateTransportHeader()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_SPACE -> {
                controller.togglePlayPause()
                return true
            }
            KeyEvent.KEYCODE_MEDIA_NEXT -> {
                controller.playNext()
                return true
            }
            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                controller.playPrevious()
                return true
            }
            KeyEvent.KEYCODE_MENU -> {
                toggleHub()
                return true
            }
        }

        // Full-screen stage shortcuts when hub overlay is hidden
        if (hubOverlay.visibility != View.VISIBLE) {
            when (keyCode) {
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                    openHub()
                    return true
                }
                KeyEvent.KEYCODE_DPAD_DOWN -> {
                    val next = controller.nextVisualizerMode()
                    Toast.makeText(this, "歌词动效：${next.label} (${next.desc})", Toast.LENGTH_SHORT).show()
                    return true
                }
                KeyEvent.KEYCODE_DPAD_UP -> {
                    val all = VisualizerMode.entries
                    val prev = all[(all.indexOf(controller.config.visualizerMode) - 1 + all.size) % all.size]
                    controller.setVisualizerMode(prev)
                    Toast.makeText(this, "歌词动效：${prev.label} (${prev.desc})", Toast.LENGTH_SHORT).show()
                    return true
                }
                KeyEvent.KEYCODE_DPAD_LEFT -> {
                    controller.playPrevious()
                    return true
                }
                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    controller.playNext()
                    return true
                }
                KeyEvent.KEYCODE_BACK -> {
                    openHub()
                    return true
                }
            }
        } else if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (controller.currentTrack != null) {
                closeHub()
                return true
            }
            val now = System.currentTimeMillis()
            if (now - lastBackPressMs < 2000L) {
                finish()
            } else {
                lastBackPressMs = now
                Toast.makeText(this, "再按一次返回键退出 Folia TV", Toast.LENGTH_SHORT).show()
            }
            return true
        }

        return super.onKeyDown(keyCode, event)
    }

    private fun buildRootView(): View {
        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#09090B"))
        }

        // Layer 1: Full-screen 60fps native Folia lyric stage
        stageView = FoliaStageView(this).apply {
            controller = this@MainTvActivity.controller
        }
        root.addView(stageView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        // Layer 2: Translucent 10-foot TV Hub overlay
        val pad = dp(controller.config.overscanPx.coerceAtLeast(18))
        hubOverlay = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Color.parseColor("#E00A0C12"))
            setPadding(pad, pad, pad, pad)
        }

        // Left navigation rail
        val railScroll = ScrollView(this)
        val rail = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(dp(230), ViewGroup.LayoutParams.WRAP_CONTENT)
        }

        val brand = TextView(this).apply {
            text = "FOLIA TV"
            textSize = 24f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#F7C918"))
            setPadding(dp(12), dp(6), dp(12), dp(2))
        }
        val brandSub = TextView(this).apply {
            text = "Android ${Build.VERSION.RELEASE} 原生版"
            textSize = 12f
            setTextColor(Color.parseColor("#9CA3AF"))
            setPadding(dp(12), 0, dp(12), dp(14))
        }
        rail.addView(brand)
        rail.addView(brandSub)

        val navItems = listOf(
            "stage" to "✨ 全屏歌词舞台",
            "demo" to "🎬 一键动效演示",
            "visualizers" to "🎨 12种动效与背景",
            "local" to "💾 本地 / U盘音乐",
            "navidrome" to "🗄 Navidrome 曲库",
            "netease" to "☁ 网易云音乐",
            "search" to "🔍 全源聚合搜索",
            "remote" to "📱 手机扫码遥控",
            "settings" to "⚙ 电视设置",
        )

        navItems.forEachIndexed { idx, (id, label) ->
            val btn = makeTvButton(label).apply {
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                setPadding(dp(16), dp(12), dp(16), dp(12))
                setOnClickListener {
                    when (id) {
                        "stage" -> closeHub()
                        "demo" -> {
                            controller.playDemoTrack()
                            closeHub()
                        }
                        else -> showTab(id)
                    }
                }
            }
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            lp.bottomMargin = dp(8)
            rail.addView(btn, lp)
            if (idx == 1) btn.requestFocus()
        }

        railScroll.addView(rail)
        hubOverlay.addView(railScroll, LinearLayout.LayoutParams(dp(236), ViewGroup.LayoutParams.MATCH_PARENT))

        // Right pane: Top transport bar + scrollable content
        val rightCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), 0, 0, 0)
        }

        val transportBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            setBackgroundResource(R.drawable.bg_tv_focusable)
            isFocusable = false
        }
        transportLabel = TextView(this).apply {
            text = "未在播放 · 点击「一键动效演示」立即体验"
            textSize = 16f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            maxLines = 1
        }
        transportBar.addView(transportLabel, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val prevBtn = makeCompactBtn("⏮") { controller.playPrevious() }
        playPauseBtn = makeCompactBtn("▶") { controller.togglePlayPause() }
        val nextBtn = makeCompactBtn("⏭") { controller.playNext() }
        val aiBtn = makeCompactBtn("🎨AI配色") { controller.generateAiThemeForCurrent() }
        transportBar.addView(prevBtn)
        transportBar.addView(playPauseBtn)
        transportBar.addView(nextBtn)
        transportBar.addView(aiBtn)

        val barLp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        barLp.bottomMargin = dp(16)
        rightCol.addView(transportBar, barLp)

        val contentScroll = ScrollView(this)
        contentContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        contentScroll.addView(contentContainer, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        rightCol.addView(contentScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        hubOverlay.addView(rightCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        root.addView(hubOverlay, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        return root
    }

    private fun showTab(tab: String) {
        qrPollJob?.cancel()
        activeTab = tab
        contentContainer.removeAllViews()
        when (tab) {
            "visualizers" -> renderVisualizersTab()
            "local" -> renderLocalTab()
            "navidrome" -> renderNavidromeTab()
            "netease" -> renderNeteaseTab()
            "search" -> renderSearchTab()
            "remote" -> renderPhoneRemoteTab()
            "settings" -> renderSettingsTab()
        }
    }

    private fun renderVisualizersTab() {
        contentContainer.addView(makeSectionTitle("12 种 Folia 全屏歌词动效（在全屏舞台按遥控器 上/下键 也能随时切）"))
        val grid = GridLayout(this).apply {
            columnCount = 4
            useDefaultMargins = true
        }
        for (mode in VisualizerMode.entries) {
            val selected = controller.config.visualizerMode == mode
            val btn = makeTvButton("${mode.label}\n${mode.desc}").apply {
                textSize = 14f
                isSelected = selected
                setOnClickListener {
                    controller.setVisualizerMode(mode)
                    renderVisualizersTab()
                    Toast.makeText(this@MainTvActivity, "已切换：${mode.label}", Toast.LENGTH_SHORT).show()
                }
            }
            val glp = GridLayout.LayoutParams().apply {
                width = 0
                height = ViewGroup.LayoutParams.WRAP_CONTENT
                columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
            }
            grid.addView(btn, glp)
        }
        contentContainer.addView(grid, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        contentContainer.addView(makeSectionTitle("动态背景氛围"))
        val bgRow = makeHorizontalRow()
        for (bg in BackgroundMode.entries) {
            val b = makeTvButton(bg.label).apply {
                isSelected = controller.config.backgroundMode == bg
                setOnClickListener {
                    controller.setBackgroundMode(bg)
                    renderVisualizersTab()
                }
            }
            bgRow.addView(b, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(8) })
        }
        contentContainer.addView(bgRow)

        contentContainer.addView(makeSectionTitle("双语字幕与歌词时间偏移"))
        val subRow = makeHorizontalRow()
        for (sm in SubtitleMode.entries) {
            val b = makeTvButton(sm.label).apply {
                isSelected = controller.config.subtitleMode == sm
                setOnClickListener {
                    controller.setSubtitleMode(sm)
                    renderVisualizersTab()
                }
            }
            subRow.addView(b, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(8) })
        }
        contentContainer.addView(subRow)
    }

    private fun renderLocalTab() {
        contentContainer.addView(makeSectionTitle("本机存储与外接 U 盘音乐（支持 FLAC/MP3/WAV + 同目录 LRC/YRC/QRC/TTML）"))
        val actionRow = makeHorizontalRow()
        val scanBtn = makeTvButton("🔄 扫描本机与 U 盘音乐") {
            if (!hasStoragePermission()) {
                requestStoragePermission()
            } else {
                loadLocalMusicList()
            }
        }
        actionRow.addView(scanBtn)
        contentContainer.addView(actionRow)

        val cached = controller.localScanner.cachedTracks
        if (cached.isEmpty()) {
            contentContainer.addView(makeHintText("点击上方按钮扫描本机 Music/Download 目录及外接 U 盘音频。"))
        } else {
            renderTrackRows(cached)
        }
    }

    private fun loadLocalMusicList() {
        contentContainer.addView(makeHintText("正在扫描存储与 U 盘，请稍候..."))
        uiScope.launch {
            val tracks = controller.localScanner.scanAll()
            if (activeTab == "local") {
                contentContainer.removeAllViews()
                contentContainer.addView(makeSectionTitle("已扫描到 ${tracks.size} 首本地/U盘歌曲"))
                val rescan = makeTvButton("🔄 重新扫描") { loadLocalMusicList() }
                contentContainer.addView(rescan)
                if (tracks.isEmpty()) {
                    contentContainer.addView(makeHintText("未发现音频文件，请确认 U 盘已插好且已授予存储权限。"))
                } else {
                    renderTrackRows(tracks)
                }
            }
        }
    }

    private fun renderNavidromeTab() {
        val cfg = controller.config
        contentContainer.addView(makeSectionTitle("Navidrome / OpenSubsonic 音乐库"))
        if (cfg.navidromeUrl.isBlank()) {
            contentContainer.addView(makeHintText("尚未配置 Navidrome 服务器。请点击左侧「📱 手机扫码遥控」，用手机键盘快速填写地址与账号密码！"))
            return
        }
        val row = makeHorizontalRow()
        row.addView(makeTvButton("🎲 随机歌曲") { fetchNavidrome(starred = false) })
        row.addView(makeTvButton("⭐ 我喜欢的") { fetchNavidrome(starred = true) })
        contentContainer.addView(row)
        fetchNavidrome(starred = false)
    }

    private fun fetchNavidrome(starred: Boolean) {
        val cfg = controller.config
        val loading = makeHintText("正在连接 ${cfg.navidromeUrl} ...")
        contentContainer.addView(loading)
        uiScope.launch {
            val songs = if (starred) {
                controller.navidromeClient.getStarredSongs(cfg.navidromeUrl, cfg.navidromeUsername, cfg.navidromePassword)
            } else {
                controller.navidromeClient.getRandomSongs(cfg.navidromeUrl, cfg.navidromeUsername, cfg.navidromePassword, 50)
            }
            contentContainer.removeView(loading)
            if (songs.isEmpty()) {
                contentContainer.addView(makeHintText("未获取到歌曲，请检查 Navidrome 地址与账号密码。"))
            } else {
                renderTrackRows(songs)
            }
        }
    }

    private fun renderNeteaseTab() {
        val cfg = controller.config
        contentContainer.addView(makeSectionTitle("网易云音乐（支持电视扫码登录与 YRC 逐字歌词）"))
        if (cfg.neteaseApiBase.isBlank()) {
            contentContainer.addView(makeHintText("尚未配置网易云 API 地址。请点击左侧「📱 手机扫码遥控」，在手机上填写 NeteaseCloudMusicApiEnhanced 地址！"))
            return
        }

        val row = makeHorizontalRow()
        row.addView(makeTvButton("🔥 加载热歌榜") { loadNeteaseHot() })
        row.addView(makeTvButton(if (cfg.neteaseCookie.isNotBlank()) "✅ 已登录（重新扫码）" else "📷 电视扫码登录网易云") { startNeteaseQrLogin() })
        contentContainer.addView(row)
        loadNeteaseHot()
    }

    private fun loadNeteaseHot() {
        val cfg = controller.config
        val hint = makeHintText("正在加载网易云热歌榜...")
        contentContainer.addView(hint)
        uiScope.launch {
            val songs = controller.onlineClients.getNeteaseHotSongs(cfg.neteaseApiBase, cfg.neteaseCookie)
            contentContainer.removeView(hint)
            if (songs.isEmpty()) {
                contentContainer.addView(makeHintText("加载失败，请检查网易云 API 地址是否可访问。"))
            } else {
                renderTrackRows(songs)
            }
        }
    }

    private fun startNeteaseQrLogin() {
        qrPollJob?.cancel()
        val cfg = controller.config
        contentContainer.removeAllViews()
        contentContainer.addView(makeSectionTitle("使用手机网易云音乐 App 扫描二维码登录"))
        val statusView = makeHintText("正在获取登录二维码...")
        contentContainer.addView(statusView)

        qrPollJob = uiScope.launch {
            val session = controller.onlineClients.neteaseCreateQr(cfg.neteaseApiBase)
            if (session == null) {
                statusView.text = "获取二维码失败，请检查网易云 API 服务。"
                return@launch
            }
            val qrBmp = QrCodeRenderer.render(session.qrUrl, 340)
            if (qrBmp != null) {
                val img = ImageView(this@MainTvActivity).apply { setImageBitmap(qrBmp) }
                contentContainer.addView(img, LinearLayout.LayoutParams(dp(240), dp(240)).apply { topMargin = dp(12) })
            }
            statusView.text = "请打开手机网易云音乐扫一扫..."

            while (isActive) {
                delay(2200)
                val res = controller.onlineClients.neteaseCheckQr(cfg.neteaseApiBase, session.unikey)
                when (res.code) {
                    800 -> {
                        statusView.text = "二维码已过期，请重新点击扫码登录。"
                        break
                    }
                    802 -> statusView.text = "已扫码，请在手机上点击确认登录..."
                    803 -> {
                        controller.updateConfigFromJson(org.json.JSONObject().put("neteaseCookie", res.cookie))
                        statusView.text = "✅ 网易云登录成功！已持久化保存登录态。"
                        break
                    }
                }
            }
        }
    }

    private fun renderSearchTab() {
        contentContainer.addView(makeSectionTitle("全源聚合搜索（本地 / Navidrome / 网易云 / QQ / 酷狗）"))
        val searchRow = makeHorizontalRow()
        val input = EditText(this).apply {
            hint = "输入歌名或歌手（也可用手机扫码搜歌更快）"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#88FFFFFF"))
            setBackgroundResource(R.drawable.bg_tv_focusable)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            isSingleLine = true
        }
        val goBtn = makeTvButton("🔍 搜索") {
            val q = input.text.toString().trim()
            if (q.isNotBlank()) runOmniSearch(q)
        }
        searchRow.addView(input, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(10) })
        searchRow.addView(goBtn)
        contentContainer.addView(searchRow)
    }

    private fun runOmniSearch(query: String) {
        val hint = makeHintText("正在跨源搜索「$query」...")
        contentContainer.addView(hint)
        uiScope.launch {
            val tracks = controller.onlineClients.omniSearch(query, controller.config, controller.localScanner.cachedTracks)
            contentContainer.removeView(hint)
            if (tracks.isEmpty()) {
                contentContainer.addView(makeHintText("未找到相关歌曲。可先在手机遥控端配置 Navidrome / 网易云 / QQ / 酷狗 API。"))
            } else {
                renderTrackRows(tracks)
            }
        }
    }

    private fun renderPhoneRemoteTab() {
        val url = LanRemoteServer.buildRemoteUrl(controller.config.lanPort)
        contentContainer.addView(makeSectionTitle("手机扫码，秒变无线点歌台与配置键盘"))
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(12), 0, dp(12))
        }
        val qrBmp = QrCodeRenderer.render(url, 360)
        val qrImg = ImageView(this).apply {
            if (qrBmp != null) setImageBitmap(qrBmp)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            setBackgroundColor(Color.WHITE)
        }
        row.addView(qrImg, LinearLayout.LayoutParams(dp(230), dp(230)).apply { rightMargin = dp(24) })

        val info = TextView(this).apply {
            text = "局域网遥控地址：\n$url\n\n" +
                "1. 确保手机与电视连在同一个 Wi-Fi\n" +
                "2. 用手机浏览器 / 微信扫码打开\n" +
                "3. 手机端可直接：\n" +
                "   · 搜歌点歌并立刻在电视大屏播放\n" +
                "   · 用手机键盘配置 Navidrome / 网易云 / QQ / 酷狗与 AI Key\n" +
                "   · 一键切换全部 12 种 Folia 歌词动效与 4 种背景"
            textSize = 16f
            setLineSpacing(6f, 1.15f)
            setTextColor(Color.parseColor("#E4E4E7"))
        }
        row.addView(info, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        contentContainer.addView(row)
    }

    private fun renderSettingsTab() {
        val cfg = controller.config
        contentContainer.addView(makeSectionTitle("电视显示与歌词微调"))

        val row1 = makeHorizontalRow()
        row1.addView(makeTvButton("字号 ${String.format("%.2f", cfg.lyricFontScale)}x (+)") {
            val next = if (cfg.lyricFontScale >= 1.35f) 0.85f else cfg.lyricFontScale + 0.1f
            controller.updateConfigFromJson(org.json.JSONObject().put("lyricFontScale", next.toDouble()))
            renderSettingsTab()
        })
        row1.addView(makeTvButton("偏移 ${cfg.lyricOffsetMs}ms (-200)") {
            controller.adjustLyricOffsetMs(-200)
            renderSettingsTab()
        })
        row1.addView(makeTvButton("偏移 +200ms") {
            controller.adjustLyricOffsetMs(200)
            renderSettingsTab()
        })
        row1.addView(makeTvButton("安全距 ${cfg.overscanPx}px") {
            val next = if (cfg.overscanPx >= 48) 0 else cfg.overscanPx + 12
            controller.updateConfigFromJson(org.json.JSONObject().put("overscanPx", next))
            renderSettingsTab()
        })
        contentContainer.addView(row1)

        val row2 = makeHorizontalRow()
        row2.addView(makeTvButton("屏幕常亮：${if (cfg.keepScreenOn) "开启" else "关闭"}") {
            controller.updateConfigFromJson(org.json.JSONObject().put("keepScreenOn", !cfg.keepScreenOn))
            renderSettingsTab()
        })
        row2.addView(makeTvButton("循环模式：${controller.loopMode.label}") {
            controller.cycleLoopMode()
            renderSettingsTab()
        })
        contentContainer.addView(row2)

        contentContainer.addView(makeSectionTitle("当前音源与本机硬件状态"))
        val summary = """
            · 设备：${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE} / API ${Build.VERSION.SDK_INT})
            · 手机遥控服务：${LanRemoteServer.buildRemoteUrl(cfg.lanPort)}
            · Navidrome：${cfg.navidromeUrl.ifBlank { "未配置（手机扫码填写）" }}
            · 网易云 API：${cfg.neteaseApiBase.ifBlank { "未配置" }} ${if (cfg.neteaseCookie.isNotBlank()) "[已登录]" else ""}
            · QQ 音乐 API：${cfg.qqApiBase.ifBlank { "未配置" }}
            · 酷狗 API：${cfg.kugouApiBase.ifBlank { "未配置" }}
            · AI 主题：${cfg.aiProvider} ${if (cfg.aiApiKey.isNotBlank()) "[已配置 Key]" else "[未配置]"}
        """.trimIndent()
        contentContainer.addView(makeHintText(summary))
    }

    private fun renderTrackRows(tracks: List<FoliaTrack>) {
        tracks.forEachIndexed { idx, t ->
            val tag = if (!t.localLyricPath.isNullOrBlank()) " [本地词]" else ""
            val label = "${t.title}  —  ${t.artist}   (${t.source.label}$tag)"
            val row = makeTvButton(label).apply {
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                textSize = 15f
                setOnClickListener {
                    controller.playTrackList(tracks, idx)
                    closeHub()
                }
            }
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            lp.topMargin = dp(6)
            contentContainer.addView(row, lp)
        }
    }

    private fun updateTransportHeader() {
        val t = controller.currentTrack
        transportLabel.text = if (t != null) {
            "${t.title} · ${t.artist}  [${controller.config.visualizerMode.label}] ${controller.statusMessage}"
        } else {
            "Folia TV · 点击左侧「一键动效演示」或用手机扫码点歌"
        }
        playPauseBtn.text = if (controller.isPlaying()) "⏸" else "▶"
    }

    private fun toggleHub() {
        if (hubOverlay.visibility == View.VISIBLE) closeHub() else openHub()
    }

    private fun openHub() {
        hubOverlay.visibility = View.VISIBLE
        hubOverlay.requestFocus()
    }

    private fun closeHub() {
        hubOverlay.visibility = View.GONE
    }

    private fun makeTvButton(label: String, onClick: (() -> Unit)? = null): Button = Button(this).apply {
        text = label
        isAllCaps = false
        textSize = 15f
        setTextColor(Color.WHITE)
        setBackgroundResource(R.drawable.bg_tv_focusable)
        isFocusable = true
        isFocusableInTouchMode = true
        setPadding(dp(14), dp(11), dp(14), dp(11))
        if (onClick != null) setOnClickListener { onClick() }
    }

    private fun makeCompactBtn(label: String, onClick: () -> Unit): Button = Button(this).apply {
        text = label
        isAllCaps = false
        textSize = 14f
        setTextColor(Color.WHITE)
        setBackgroundResource(R.drawable.bg_tv_pill)
        isFocusable = true
        setPadding(dp(12), dp(8), dp(12), dp(8))
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.leftMargin = dp(8)
        layoutParams = lp
        setOnClickListener { onClick() }
    }

    private fun makeHorizontalRow(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.bottomMargin = dp(12)
        layoutParams = lp
    }

    private fun makeSectionTitle(title: String): TextView = TextView(this).apply {
        text = title
        textSize = 15f
        setTypeface(null, Typeface.BOLD)
        setTextColor(Color.parseColor("#F7C918"))
        setPadding(0, dp(10), 0, dp(10))
    }

    private fun makeHintText(msg: String): TextView = TextView(this).apply {
        text = msg
        textSize = 15f
        setLineSpacing(4f, 1.2f)
        setTextColor(Color.parseColor("#D4D4D8"))
        setPadding(0, dp(10), 0, dp(10))
    }

    private fun startPlaybackService() {
        val intent = Intent(this, FoliaPlaybackService::class.java)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(intent)
            } else {
                startService(intent)
            }
        } catch (_: Exception) {
        }
    }

    private fun hasStoragePermission(): Boolean {
        val perm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        return ContextCompat.checkSelfPermission(this, perm) == PackageManager.PERMISSION_GRANTED
    }

    private fun requestStoragePermission() {
        val perm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        ActivityCompat.requestPermissions(this, arrayOf(perm), 1001)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 1001 && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            loadLocalMusicList()
        }
    }

    private fun applyKeepScreenOn(enabled: Boolean) {
        if (enabled) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    @Suppress("DEPRECATION")
    private fun applyFullscreen() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.insetsController?.let {
                it.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            window.decorView.systemUiVisibility = (
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    or View.SYSTEM_UI_FLAG_FULLSCREEN
                    or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                )
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}
