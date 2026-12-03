package com.ainasa

import android.database.sqlite.SQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ainasa.data.AinasaDb
import com.ainasa.data.EnasaUpgrade
import com.ainasa.domain.Esteem
import com.ainasa.domain.Ticks
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * SPEC §5.3 / §19: v1 -> v2 upgrade with the reference database. The file holds the owner's
 * listening history, so it is not part of the project: push it before running
 * (adb push "2020-04-06 095224_enasalib.db" /sdcard/ainasa-test/enasalib.db).
 */
@RunWith(AndroidJUnit4::class)
class UpgradeTest {
    private val src = File("/sdcard/ainasa-test/enasalib.db")

    @Test
    fun upgradeReferenceDatabase() {
        assumeTrue("reference database not pushed", src.canRead())
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "upgrade_test.db"
        val report = EnasaUpgrade.upgrade(ctx, src, name)
        val db = AinasaDb.open(ctx, name)
        try {
            val s = db.sql
            fun count(t: String) = s.query("SELECT COUNT(*) FROM $t").use { it.moveToFirst(); it.getInt(0) }
            assertEquals(4, count("Folders"))
            assertEquals(8032, count("Songs"))
            assertEquals(6933, count("Files"))
            assertEquals(128984, count("Playevents"))
            assertEquals(0, s.query("SELECT COUNT(*) FROM Genres WHERE TRIM(Genre) = ''").use { it.moveToFirst(); it.getInt(0) })
            // a sample of play info values equals enasa's computation on the old file
            val old = SQLiteDatabase.openDatabase(src.path, null, SQLiteDatabase.OPEN_READONLY)
            old.use {
                old.rawQuery("SELECT SongId FROM Songs ORDER BY SongId LIMIT 50 OFFSET 1000", null).use { c ->
                    while (c.moveToNext()) {
                        val id = c.getLong(0)
                        val oldEvents = old.rawQuery("SELECT Date, Percentage FROM Playevents WHERE SongId = ?", arrayOf(id.toString())).use { e ->
                            val l = ArrayList<Pair<Long, Int>>()
                            while (e.moveToNext()) l.add(Ticks.toEpochMs(e.getLong(0)) to e.getInt(1))
                            l
                        }
                        val newEvents = s.query("SELECT Date, Percentage FROM Playevents WHERE SongId = ?", arrayOf(id)).use { e ->
                            val l = ArrayList<Pair<Long, Int>>()
                            while (e.moveToNext()) l.add(e.getLong(0) to e.getInt(1))
                            l
                        }
                        assertEquals(oldEvents.sortedBy { it.first }, newEvents.sortedBy { it.first })
                        assertEquals(Esteem.compute(oldEvents.map { it.second }, 84), Esteem.compute(newEvents.map { it.second }, 84))
                    }
                }
            }
            assertEquals(true, report.contains("playevents: 128984 of 128984"))
        } finally {
            db.close()
            ctx.deleteDatabase(name)
        }
    }
}
