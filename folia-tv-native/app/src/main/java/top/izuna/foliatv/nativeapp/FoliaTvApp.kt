package top.izuna.foliatv.nativeapp

import android.app.Application
import top.izuna.foliatv.nativeapp.data.TvConfigStore
import top.izuna.foliatv.nativeapp.player.FoliaPlayerController
import top.izuna.foliatv.nativeapp.service.LanRemoteServer
import top.izuna.foliatv.nativeapp.sources.LocalMusicScanner
import top.izuna.foliatv.nativeapp.sources.NavidromeClient
import top.izuna.foliatv.nativeapp.sources.OnlineMusicClients

class FoliaTvApp : Application() {

    lateinit var configStore: TvConfigStore
        private set
    lateinit var localScanner: LocalMusicScanner
        private set
    lateinit var navidromeClient: NavidromeClient
        private set
    lateinit var onlineClients: OnlineMusicClients
        private set
    lateinit var playerController: FoliaPlayerController
        private set
    var lanServer: LanRemoteServer? = null
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this
        configStore = TvConfigStore(this)
        localScanner = LocalMusicScanner(this)
        navidromeClient = NavidromeClient()
        onlineClients = OnlineMusicClients(navidromeClient)
        playerController = FoliaPlayerController(
            context = this,
            configStore = configStore,
            localScanner = localScanner,
            navidromeClient = navidromeClient,
            onlineClients = onlineClients,
        )
        ensureLanServerStarted()
    }

    @Synchronized
    fun ensureLanServerStarted() {
        if (lanServer?.isAlive == true) return
        val port = configStore.load().lanPort
        val srv = LanRemoteServer(this, playerController, port)
        try {
            srv.start(5000, false)
            lanServer = srv
        } catch (_: Exception) {
            lanServer = srv
        }
    }

    companion object {
        @Volatile
        lateinit var instance: FoliaTvApp
            private set
    }
}
