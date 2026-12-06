package com.ainasa

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.ainasa.data.AinasaDb
import com.ainasa.data.Log
import com.ainasa.data.Settings
import com.ainasa.data.Store
import com.ainasa.domain.Folder
import com.ainasa.domain.GenreMixes
import com.ainasa.playback.PlaybackService
import com.ainasa.playback.PlayerCore
import com.ainasa.ui.UiHost
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import java.io.File

/** the process: owns the [AppGraph]; everything that plays lives in the [PlaybackService] */
class AinasaApp : Application() {
    lateinit var graph: AppGraph
        private set

    override fun onCreate() {
        super.onCreate()
        graph = AppGraph(this)
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try {
                graph.log.severe("uncaught exception in ${t.name}", e)
                Thread.sleep(300)
            } catch (_: Throwable) {
            }
            prev?.uncaughtException(t, e)
        }
    }
}

val Context.graph: AppGraph get() = (applicationContext as AinasaApp).graph

/**
 * Process-wide, cheap and created once (SPEC §2.3): settings, log, the library store and the dialog
 * host. The library is loaded once per process; screens and the service share it. The player
 * itself ([PlayerCore]) belongs to the [PlaybackService] and is published in [core].
 */
class AppGraph(val ctx: Context) {
    val main = Handler(Looper.getMainLooper())
    val log: Log
    private val errors = CoroutineExceptionHandler { _, e ->
        if (e !is kotlinx.coroutines.CancellationException) log.severe("error: ${e.message}", e)
    }

    /** main-thread scope of the process */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + errors)
    val settings = Settings(ctx, scope)
    val store: Store
    val ui: UiHost

    private val _libLoaded = MutableStateFlow(false)
    val libLoaded: StateFlow<Boolean> = _libLoaded

    private val _core = MutableStateFlow<PlayerCore?>(null)

    /** the running player (null while the playback service is not running) */
    val core: StateFlow<PlayerCore?> = _core

    init {
        log = Log(scope) { logDir() }
        log.onToast = { toast(it) }
        store = Store({ AinasaDb.open(ctx) }) { settings.playEventLimit }
        ui = UiHost(this)
        scope.launch {
            try {
                store.reload()
                store.seedGenreMixes(GenreMixes.DEFAULTS)
            } catch (e: Exception) {
                log.severe("loading the database failed: ${e.message}", e)
            }
            _libLoaded.value = true
        }
    }

    internal fun attach(c: PlayerCore?) {
        _core.value = c
    }

    suspend fun awaitCore(): PlayerCore = core.filterNotNull().first()

    suspend fun awaitLibrary() {
        libLoaded.first { it }
    }

    fun logDir(): File {
        val b = settings.backupFolder
        if (b != null && hasFileAccess()) return File(b)
        return ctx.filesDir
    }

    fun hasFileAccess() = Environment.isExternalStorageManager()

    /** ainasa starts again in a new process, which reads everything anew (after a full restore, SPEC §15.0) */
    fun restart() {
        val i = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName) ?: return
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        ctx.startActivity(i)
        Runtime.getRuntime().exit(0)
    }

    fun toast(text: String) {
        main.post { Toast.makeText(ctx, text, Toast.LENGTH_SHORT).show() }
    }

    /** starts the playback service (allowed while the app is in the foreground) */
    fun startService(action: String? = null) {
        val i = Intent(ctx, PlaybackService::class.java)
        if (action != null) i.action = action
        try {
            ctx.startForegroundService(i)
        } catch (e: Exception) {
            log.warning("cannot start the playback service: ${e.message}")
        }
    }

    /** SPEC §3.1 primary folder (setting, default "library", else the first) */
    val primaryFolder: Folder?
        get() {
            val fs = store.lib.value.folders
            val n = settings.primaryFolderSetting
            return fs.firstOrNull { it.name.equals(n, true) } ?: fs.firstOrNull { it.name.equals("library", true) } ?: fs.firstOrNull()
        }

    val rejectedFolder: Folder?
        get() = store.lib.value.folders.firstOrNull { it.name.equals(settings.rejectedFolderSetting ?: "rejected", true) }
}
