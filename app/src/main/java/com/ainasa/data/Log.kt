package com.ainasa.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** SPEC §13.8: Logcat + a daily text file, written by one background writer */
class Log(scope: CoroutineScope, private val dir: () -> File) {
    enum class Level { INFO, WARNING, SEVERE }

    private class Entry(val time: LocalDateTime, val level: Level, val msg: String)

    private val channel = Channel<Entry>(Channel.UNLIMITED)

    /** warnings and severe errors: toast + (in state normal) error beep; set by the app */
    var onProblem: (Level, String) -> Unit = { _, _ -> }
    var onToast: (String) -> Unit = {}

    init {
        scope.launch(Dispatchers.IO) {
            var cleaned = false
            for (e in channel) {
                try {
                    val f = fileFor(e.time.toLocalDate())
                    f.parentFile?.mkdirs()
                    val lines = StringBuilder()
                    lines.append(format(e)).append('\n')
                    // take whatever else is waiting, so that the file is opened once per burst
                    while (true) {
                        val n = channel.tryReceive().getOrNull() ?: break
                        if (n.time.toLocalDate() != e.time.toLocalDate()) {
                            fileFor(n.time.toLocalDate()).apply { parentFile?.mkdirs() }.appendText(format(n) + "\n")
                        } else lines.append(format(n)).append('\n')
                    }
                    f.appendText(lines.toString())
                    if (!cleaned) {
                        cleaned = true
                        cleanUp()
                    }
                } catch (_: Exception) {
                }
            }
        }
    }

    private val tf = DateTimeFormatter.ofPattern("HH:mm:ss")
    private val mf = DateTimeFormatter.ofPattern("yyyy-MM")
    private val df = DateTimeFormatter.ofPattern("yyyy-MM-dd")

    private fun format(e: Entry) = tf.format(e.time) + when (e.level) {
        Level.INFO -> " info: "
        Level.WARNING -> " !warning!: "
        Level.SEVERE -> " !!!!!severe!!!!!: "
    } + e.msg

    fun fileFor(d: LocalDate): File = File(dir(), "enasalog/" + mf.format(d) + "/" + df.format(d) + "_enasa_log.txt")
    fun today(): File = fileFor(LocalDate.now())

    private fun cleanUp() {
        val limit = LocalDate.now().minusMonths(12)
        File(dir(), "enasalog").listFiles()?.forEach { m ->
            val d = try { LocalDate.parse(m.name + "-01") } catch (_: Exception) { return@forEach }
            if (d.isBefore(limit.withDayOfMonth(1))) m.deleteRecursively()
        }
    }

    private fun put(level: Level, msg: String) {
        when (level) {
            Level.INFO -> android.util.Log.i(TAG, msg)
            Level.WARNING -> android.util.Log.w(TAG, msg)
            Level.SEVERE -> android.util.Log.e(TAG, msg)
        }
        channel.trySend(Entry(LocalDateTime.now(), level, msg))
    }

    fun info(msg: String, toast: Boolean = false) {
        put(Level.INFO, msg)
        if (toast) onToast(msg)
    }

    fun warning(msg: String) {
        put(Level.WARNING, msg)
        onProblem(Level.WARNING, msg)
    }

    fun severe(msg: String, e: Throwable? = null) {
        put(Level.SEVERE, if (e == null) msg else msg + "\n" + android.util.Log.getStackTraceString(e))
        onProblem(Level.SEVERE, msg)
    }

    companion object {
        const val TAG = "ainasa"
    }
}
