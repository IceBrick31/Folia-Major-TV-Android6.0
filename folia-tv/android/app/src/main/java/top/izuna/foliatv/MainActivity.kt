package top.izuna.foliatv

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.webkit.WebSettings
import com.getcapacitor.BridgeActivity

/**
 * Android TV MainActivity hosting Capacitor's WebView with:
 *  - Fullscreen immersive Leanback TV mode + Keep-Screen-On
 *  - Autoplay without user gesture + hardware acceleration + mixed LAN HTTP content
 *  - Custom BridgeWebViewClient intercepting /api/lyric-proxy, /api/tv-proxy, /api/tv-local, /runtime-config.js
 *  - TV remote hardware KeyEvent forwarding (MENU, BACK, MEDIA_PLAY_PAUSE, MEDIA_NEXT, MEDIA_PREVIOUS)
 */
class MainActivity : BridgeActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        registerPlugin(FoliaTvPlugin::class.java)
        super.onCreate(savedInstanceState)

        // Start foreground LAN remote + native proxy service
        TvServerService.ensureRuntimeStarted(this)
        val serviceIntent = Intent(this, TvServerService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(serviceIntent)
        } else {
            startService(serviceIntent)
        }

        // Keep TV screen awake during lyric display by default
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        applyImmersiveFullscreen()

        // Configure WebView for smooth TV playback & visualizers
        bridge?.let { capBridge ->
            capBridge.webView?.let { webView ->
                webView.settings.apply {
                    mediaPlaybackRequiresUserGesture = false
                    domStorageEnabled = true
                    databaseEnabled = true
                    mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                    useWideViewPort = true
                    loadWithOverviewMode = true
                }
                webView.setLayerType(View.LAYER_TYPE_HARDWARE, null)
                webView.webViewClient = FoliaTvBridgeWebViewClient(capBridge)
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            applyImmersiveFullscreen()
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            val mappedKey = when (event.keyCode) {
                KeyEvent.KEYCODE_MENU -> "menu"
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> "play-pause"
                KeyEvent.KEYCODE_MEDIA_PLAY -> "play-pause"
                KeyEvent.KEYCODE_MEDIA_PAUSE -> "play-pause"
                KeyEvent.KEYCODE_MEDIA_NEXT -> "next"
                KeyEvent.KEYCODE_MEDIA_PREVIOUS -> "previous"
                else -> null
            }
            if (mappedKey != null) {
                emitTvNativeKey(mappedKey)
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun emitTvNativeKey(key: String) {
        bridge?.webView?.post {
            bridge?.webView?.evaluateJavascript(
                "window.dispatchEvent(new CustomEvent('folia-tv-native-key', { detail: { key: '$key' } }));",
                null,
            )
        }
    }

    @Suppress("DEPRECATION")
    private fun applyImmersiveFullscreen() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.insetsController?.let { controller ->
                controller.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                controller.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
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
}
