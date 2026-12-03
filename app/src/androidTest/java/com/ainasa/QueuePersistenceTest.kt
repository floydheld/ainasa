package com.ainasa

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ainasa.data.Settings
import com.ainasa.domain.Mp3
import com.ainasa.playback.Playa
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** SPEC §6.3 / §19: the queue survives a restart; entries of vanished files are dropped, the current index follows */
@RunWith(AndroidJUnit4::class)
class QueuePersistenceTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private fun main(f: () -> Unit) = InstrumentationRegistry.getInstrumentation().runOnMainSync(f)

    @Test
    fun queueSurvivesARestart() {
        val g = ctx.graph
        val core = runBlocking {
            kotlinx.coroutines.withTimeout(20_000) {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { g.startService() }
                g.awaitCore().also { it.awaitReady() }
            }
        }
        val store = g.store
        val origQueue = g.settings.queueJson
        val folderName = "zz queue test"
        try {
            val files = runBlocking {
                store.addFolder(folderName, "/sdcard/ainasa-queue-test/", 0xFF848484.toInt())
                val folder = store.lib.value.folders.first { it.name == folderName }
                for (i in 1..4) store.insertFile(Mp3(artist = "zz queue test", titleUni = "title $i", folder = folder, filename = "t$i.mp3", duration = 60.0))
                store.lib.value.files.filter { it.folder?.id == folder.id }.sortedBy { it.titleUni }
            }
            // first run: two playlists, the second replaces what follows the current entry
            main {
                val p1 = Playa(core)
                p1.newPlaylist(files.take(2), "first", dontPlay = true)
                p1.newPlaylist(files.drop(2), "second", dontPlay = true)
                p1.save()
                p1.exo.release()
            }
            Thread.sleep(800) // p1's delayed saves are done
            // the third file vanishes; second run
            runBlocking { store.deleteFiles(listOf(files[2].id)) }
            main {
                val p2 = Playa(core)
                p2.restore()
                val q = p2.queue.value
                assertEquals(listOf(files[0].id, files[3].id), q.entries.map { it.id })
                assertEquals(listOf("first", "second"), q.entries.map { it.origin })
                assertEquals(0, q.current)
                p2.exo.release()
            }
            // an entry before the current one vanishes: the current entry stays the same file
            val saved = Playa.Saved(listOf(files[0].id, files[1].id, files[3].id), listOf("a", "b", "c"), 2)
            g.settings.set(Settings.K.Queue, Json.encodeToString(Playa.Saved.serializer(), saved))
            runBlocking { store.deleteFiles(listOf(files[0].id)) }
            main {
                val p3 = Playa(core)
                p3.restore()
                val q = p3.queue.value
                assertEquals(listOf(files[1].id, files[3].id), q.entries.map { it.id })
                assertEquals(files[3].id, q.currentEntry?.id)
                assertEquals("c", q.currentEntry?.origin)
                p3.exo.release()
            }
        } finally {
            g.settings.set(Settings.K.Queue, origQueue)
            runBlocking { store.lib.value.folders.firstOrNull { it.name == folderName }?.let { store.removeFolder(it.id) } }
        }
    }
}
