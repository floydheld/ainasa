package com.ainasa.ui

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

import com.ainasa.domain.Mp3
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** a choice in a choices dialog; [suffix] is computed lazily ("(12)" + colours) */
class Choice(
    val text: String,
    val colors: List<Int> = emptyList(),
    val suffix: (suspend () -> Pair<String, List<Int>>)? = null,
)

sealed class ChoiceResult {
    data class Picked(val index: Int, val text: String) : ChoiceResult()
    data class Typed(val text: String) : ChoiceResult()
}

class NoUiException : Exception("no user interface attached")

/** a progress dialog (SPEC §14.2 showProgress) */
class Progress internal constructor(private val main: android.os.Handler, val header: String, message: String, val cancellable: Boolean) {
    var message by mutableStateOf(message)
    var n by mutableStateOf(0)
    var max by mutableStateOf(0)
    var song by mutableStateOf<Mp3?>(null)
    @Volatile
    var cancelled = false
    private var last = 0L
    internal var onClose: () -> Unit = {}

    fun set(n: Int, max: Int, message: String? = null, song: Mp3? = null) {
        val now = SystemClock.elapsedRealtime()
        val changed = (message != null && message != this.message) || song != this.song
        if (!changed && now - last < 300 && n != max) return
        last = now
        main.post {
            this.n = n; this.max = max
            if (message != null) this.message = message
            this.song = song
        }
    }

    fun close() = main.post { onClose() }

    fun check() {
        if (cancelled) throw CancellationException("cancelled")
    }
}

/** everything shown above the main screen, from bottom to top */
sealed class Overlay {
    var id = nextId++

    class Dialog(
        val header: String?,
        val message: String?,
        val songs: List<Mp3>,
        val choices: List<Choice>,
        val textInput: String?,
        val inputHint: String = "type here",
        val ok: Boolean,
        val cancellable: Boolean,
        val progress: Progress?,
        val result: CompletableDeferred<Any?>,
    ) : Overlay()

    /** [dialog]: shown as a 94 %-wide dialog over the dimmed screen instead of full screen */
    class Screen(
        val name: String, val content: @Composable (close: (Any?) -> Unit) -> Unit, val result: CompletableDeferred<Any?>,
        val dialog: Boolean = false,
    ) : Overlay()

    companion object {
        private var nextId = 1
    }
}

/**
 * SPEC §2.3: the dialog primitives as suspend functions, implemented by the activity's
 * overlay stack. Lives in the application, so rotation/recreation keeps open dialogs.
 */
class UiHost(private val g: com.ainasa.AppGraph) {
    val overlays = mutableStateListOf<Overlay>()
    private var attachedCount = 0
    var attached = false
        private set
    var foreground = false
        private set

    fun attach() {
        attachedCount++; attached = true
    }

    fun detach() {
        attachedCount--; attached = attachedCount > 0
    }

    fun setForeground(f: Boolean) {
        foreground = f
    }

    private fun check() {
        if (!attached) {
            g.log.warning("a dialog was requested while no screen is open")
            throw NoUiException()
        }
    }

    private suspend fun show(d: Overlay.Dialog): Any? {
        check()
        g.main.post { overlays.add(d) }
        try {
            return d.result.await()
        } finally {
            g.main.post { overlays.remove(d) }
        }
    }

    suspend fun message(header: String, message: String, songs: List<Mp3> = emptyList()) {
        show(Overlay.Dialog(header, message, songs, emptyList(), null, ok = true, cancellable = true, progress = null, result = CompletableDeferred()))
    }

    suspend fun polar(header: String, message: String, yes: String = "yes", no: String = "no", songs: List<Mp3> = emptyList()): Boolean {
        val r = show(Overlay.Dialog(header, message, songs, listOf(Choice(yes), Choice(no)), null, ok = false, cancellable = false, progress = null, result = CompletableDeferred()))
        return (r as? ChoiceResult.Picked)?.index == 0
    }

    suspend fun choices(
        header: String, message: String?, choices: List<Choice>, textInputDefault: String? = null,
        allowCancel: Boolean = true, songs: List<Mp3> = emptyList(),
    ): ChoiceResult? =
        show(Overlay.Dialog(header, message, songs, choices, textInputDefault, ok = false, cancellable = allowCancel, progress = null, result = CompletableDeferred())) as? ChoiceResult

    /** index of the picked choice or null */
    suspend fun choose(header: String, message: String?, choices: List<Choice>, songs: List<Mp3> = emptyList()): Int? =
        (choices(header, message, choices, songs = songs) as? ChoiceResult.Picked)?.index

    suspend fun textInput(header: String, message: String?, default: String = "", songs: List<Mp3> = emptyList()): String? {
        val r = show(Overlay.Dialog(header, message, songs, emptyList(), default, ok = false, cancellable = true, progress = null, result = CompletableDeferred()))
        return (r as? ChoiceResult.Typed)?.text?.trim()
    }

    fun progress(header: String, message: String = "", cancellable: Boolean = false): Progress {
        val p = Progress(g.main, header, message, cancellable)
        val d = Overlay.Dialog(header, null, emptyList(), emptyList(), null, ok = false, cancellable = false, progress = p, result = CompletableDeferred())
        p.onClose = { overlays.remove(d) }
        if (attached) g.main.post { overlays.add(d) }
        return p
    }

    suspend fun <T> screen(name: String, dialog: Boolean = false, content: @Composable (close: (T?) -> Unit) -> Unit): T? {
        check()
        val d = CompletableDeferred<Any?>()
        @Suppress("UNCHECKED_CAST")
        val s = Overlay.Screen(name, { close -> content { close(it) } }, d, dialog)
        g.main.post { overlays.add(s) }
        try {
            @Suppress("UNCHECKED_CAST")
            return d.await() as T?
        } finally {
            g.main.post { overlays.remove(s) }
        }
    }

    /** opens a screen without waiting for it */
    fun open(name: String, dialog: Boolean = false, content: @Composable (close: (Any?) -> Unit) -> Unit) {
        launch { screen<Any>(name, dialog, content) }
    }

    fun isOpen(name: String) = overlays.any { it is Overlay.Screen && it.name == name }

    fun closeTop() {
        when (val o = overlays.lastOrNull()) {
            is Overlay.Dialog -> if (o.cancellable) o.result.complete(null)
            is Overlay.Screen -> o.result.complete(null)
            null -> {}
        }
    }

    /** runs a workflow; errors are logged, a missing UI ends it quietly */
    fun launch(block: suspend () -> Unit): Job = g.scope.launch {
        try {
            block()
        } catch (_: NoUiException) {
        } catch (e: CancellationException) {
            g.log.info("cancelled")
        } catch (e: Exception) {
            g.log.severe("error: ${e.message}", e)
        }
    }
}
