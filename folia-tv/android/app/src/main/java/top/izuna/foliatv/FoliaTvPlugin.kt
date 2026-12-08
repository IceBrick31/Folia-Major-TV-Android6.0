package top.izuna.foliatv

import android.Manifest
import android.app.ActivityManager
import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.view.WindowManager
import androidx.core.content.ContextCompat
import androidx.webkit.WebViewCompat
import com.getcapacitor.JSArray
import com.getcapacitor.JSObject
import com.getcapacitor.PermissionState
import com.getcapacitor.Plugin
import com.getcapacitor.PluginCall
import com.getcapacitor.PluginMethod
import com.getcapacitor.annotation.CapacitorPlugin
import com.getcapacitor.annotation.Permission
import com.getcapacitor.annotation.PermissionCallback
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Capacitor Plugin (`FoliaTv`) exposing Android TV capabilities to Folia's web runtime:
 *  - LAN IP & Phone Companion Remote URL
 *  - Runtime configuration storage (NetEase/QQ/KuGou/Navidrome/AI/Overscan)
 *  - Local TV storage & USB audio + sidecar lyric scanner
 *  - Bidirectional Playback Snapshot <-> Remote Command queue
 *  - Keep-Screen-On & TV diagnostics
 */
@CapacitorPlugin(
    name = "FoliaTv",
    permissions = [
        Permission(
            alias = "audioStorage",
            strings = [
                Manifest.permission.READ_MEDIA_AUDIO,
                Manifest.permission.READ_EXTERNAL_STORAGE,
            ],
        ),
    ],
)
class FoliaTvPlugin : Plugin() {

    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @PluginMethod
    fun getLanInfo(call: PluginCall) {
        TvServerService.ensureRuntimeStarted(context)
        val uiModeManager = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
        val isTv = uiModeManager?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION
        val webViewPkg = WebViewCompat.getCurrentWebViewPackage(context)

        val ret = JSObject().apply {
            put("ipAddress", TvServerService.resolveLanIpv4())
            put("port", TvServerService.activePort)
            put("remoteUrl", TvServerService.getLanRemoteUrl())
            put("serverRunning", TvServerService.serverInstance?.isAlive == true)
            put("isAndroidTv", isTv)
            put("deviceModel", "${Build.MANUFACTURER} ${Build.MODEL}")
            put("androidVersion", "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            put("webViewVersion", webViewPkg?.versionName ?: "unknown")
        }
        call.resolve(ret)
    }

    @PluginMethod
    fun getRuntimeConfig(call: PluginCall) {
        TvServerService.ensureRuntimeStarted(context)
        val json = TvServerService.configStoreInstance?.readJson()
        val ret = if (json != null) JSObject.fromJSONObject(json) else JSObject()
        call.resolve(ret)
    }

    @PluginMethod
    fun saveRuntimeConfig(call: PluginCall) {
        TvServerService.ensureRuntimeStarted(context)
        TvServerService.configStoreInstance?.saveJson(call.data)
        val ret = JSObject().put("saved", true)
        call.resolve(ret)
    }

    @PluginMethod
    fun scanLocalMusic(call: PluginCall) {
        TvServerService.ensureRuntimeStarted(context)
        val hasPerm = hasAudioReadPermission()
        val includeUsb = call.getBoolean("includeUsb", true) ?: true

        ioScope.launch {
            val scanner = TvServerService.localScannerInstance
            if (scanner == null) {
                call.resolve(JSObject().put("tracks", JSArray()).put("scannedDirs", JSArray()).put("permissionRequired", !hasPerm))
                return@launch
            }
            val (tracks, dirs) = scanner.scan(includeUsb)
            val ret = JSObject().apply {
                put("tracks", tracks)
                put("scannedDirs", dirs)
                put("permissionRequired", !hasPerm && tracks.length() == 0)
            }
            call.resolve(ret)
        }
    }

    @PluginMethod
    fun requestStoragePermission(call: PluginCall) {
        if (hasAudioReadPermission()) {
            call.resolve(JSObject().put("granted", true))
            return
        }
        requestPermissionForAlias("audioStorage", call, "audioPermissionCallback")
    }

    @PermissionCallback
    private fun audioPermissionCallback(call: PluginCall) {
        val granted = getPermissionState("audioStorage") == PermissionState.GRANTED || hasAudioReadPermission()
        call.resolve(JSObject().put("granted", granted))
    }

    @PluginMethod
    fun updatePlaybackSnapshot(call: PluginCall) {
        TvServerService.ensureRuntimeStarted(context)
        TvServerService.serverInstance?.updatePlaybackSnapshot(call.data)
        TvServerService.updateMediaSession(call.data)
        call.resolve()
    }

    @PluginMethod
    fun pollRemoteCommands(call: PluginCall) {
        TvServerService.ensureRuntimeStarted(context)
        val commands = TvServerService.serverInstance?.drainCommands() ?: JSArray()
        call.resolve(JSObject().put("commands", commands))
    }

    @PluginMethod
    fun setKeepScreenOn(call: PluginCall) {
        val enabled = call.getBoolean("enabled", true) ?: true
        val act = activity
        act?.runOnUiThread {
            if (enabled) {
                act.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } else {
                act.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
        call.resolve()
    }

    @PluginMethod
    fun getDiagnostics(call: PluginCall) {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(memInfo)
        val totalMb = memInfo.totalMem / (1024L * 1024L)
        val webViewPkg = WebViewCompat.getCurrentWebViewPackage(context)

        val ret = JSObject().apply {
            put("webgl2", true)
            put("memoryMb", totalMb)
            put("webViewVersion", webViewPkg?.versionName ?: "unknown")
        }
        call.resolve(ret)
    }

    private fun hasAudioReadPermission(): Boolean {
        val perm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        return ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED
    }
}
