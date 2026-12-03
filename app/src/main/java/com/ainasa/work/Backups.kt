package com.ainasa.work


import com.ainasa.playback.PlayerCore
import com.ainasa.data.AinasaDb
import com.ainasa.data.EnasaUpgrade
import com.ainasa.data.Settings
import com.ainasa.domain.BtDevice
import com.ainasa.domain.Folder
import com.ainasa.domain.Fmt
import com.ainasa.domain.LibTxt
import com.ainasa.domain.MixDef
import com.ainasa.domain.SleepStats
import com.ainasa.ui.Choice
import com.ainasa.ui.ColorPickerScreen
import com.ainasa.ui.DirectoryPickerScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** SPEC §9.2 folders and §15 backup, export, import */
class Backups(private val core: PlayerCore) {
    private val g get() = core.g
    private val ui get() = g.ui
    private val store get() = g.store
    private val lib get() = g.store.lib.value

    private suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) { block() }

    // ------------------------------------------------------------------ folders

    val PRESETS = mapOf("library" to 0xA2000000.toInt(), "inbox" to 0xFF006400.toInt(), "archive" to 0xFF00008B.toInt(), "rejected" to 0xFF8B0000.toInt())

    suspend fun pickDirectory(start: String? = null): String? = ui.screen("dirpicker") { close -> DirectoryPickerScreen(start, close) }

    fun selectBackupFolder() = ui.launch { selectBackupFolderS() }

    suspend fun selectBackupFolderS(): String? {
        g.toast("please select the folder where your backups should be located")
        val d = pickDirectory(g.settings.backupFolder) ?: return null
        g.settings.set(Settings.K.FolderDatabaseBackup, d)
        return d
    }

    fun addFolder() = ui.launch {
        if (!g.hasFileAccess()) {
            ui.message("error", "grant file access first"); return@launch
        }
        g.toast("please select the folder with songs you want to add")
        val path0 = pickDirectory() ?: return@launch
        val path = if (path0.endsWith("/")) path0 else "$path0/"
        val proposed = File(path).name
        val name = ui.textInput("name", "the name of the folder", proposed) ?: return@launch
        val err = validateFolder(name, path, null)
        if (err != null) {
            ui.message("error", "folder $name not created\n$err"); return@launch
        }
        val color = PRESETS[name.lowercase()] ?: 0xFF848484.toInt()
        try {
            store.addFolder(name, path, color)
            g.log.info("folder $name added: $path")
        } catch (e: Exception) {
            ui.message("error", "folder $name not created\n${e.message}")
        }
    }

    private fun validateFolder(name: String, path: String, exceptId: Long?): String? {
        if (name.isBlank()) return "the name is empty"
        if (name.contains('/')) return "the name must not contain /"
        if (path == "/" || path.isBlank()) return "the root is not allowed"
        for (f in lib.folders) {
            if (f.id == exceptId) continue
            if (f.name.equals(name, true)) return "there is a folder with that name"
            if (f.path.equals(path, true)) return "there is a folder with that path"
            if (f.path.startsWith(path, true) || path.startsWith(f.path, true)) return "folders must not be inside each other (${f.name})"
        }
        return null
    }

    fun renameFolder(f: Folder) = ui.launch {
        val n = ui.textInput("rename", "enter a new name for the folder", f.name) ?: return@launch
        val err = validateFolder(n, f.path, f.id)
        if (err != null) {
            ui.message("error", "new name not applied\n$err"); return@launch
        }
        try {
            store.updateFolder(f.id, name = n)
        } catch (e: Exception) {
            ui.message("error", "new name not applied")
        }
    }

    fun changePath(f: Folder) = ui.launch {
        val p0 = pickDirectory() ?: return@launch
        val p = if (p0.endsWith("/")) p0 else "$p0/"
        val err = validateFolder(f.name, p, f.id)
        if (err != null) {
            ui.message("error", "new path not applied\n$err"); return@launch
        }
        store.updateFolder(f.id, path = p)
    }

    fun recolor(f: Folder) = ui.launch {
        val c: Int = ui.screen("color") { close -> ColorPickerScreen(f.color, close) } ?: return@launch
        try {
            store.updateFolder(f.id, color = c)
        } catch (e: Exception) {
            ui.message("error", "new color not applied")
        }
    }

    fun removeFolder(f: Folder) = ui.launch {
        val text = "do you want to remove the folder ${f.name} and associated database entries? (playback logs will remain in database)"
        if (!ui.polar("really?", text)) return@launch
        if (ui.polar("really really?", text, "no", "yes")) return@launch
        core.playa.beginBlock(null)
        try {
            store.removeFolder(f.id)
            g.log.info("folder ${f.name} removed")
        } finally {
            core.playa.endBlock()
        }
    }

    // ------------------------------------------------------------------ backup folder helpers

    private suspend fun backupDir(forImport: Boolean): File? {
        val b = g.settings.backupFolder
        if (b == null) {
            ui.message(if (forImport) "where from?" else "where to?", "please select a backup folder first")
            return null
        }
        val d = File(b)
        if (!forImport) d.mkdirs()
        return d
    }

    private suspend fun chooseBackup(dir: File, header: String, match: (String) -> Boolean): File? {
        val files = io { dir.walkTopDown().maxDepth(4).filter { it.isFile && match(it.name) }.sortedBy { it.name }.toList() }
        if (files.isEmpty()) {
            ui.message("error", "no backups found in backup folder"); return null
        }
        val i = ui.choose(header, null, files.map { Choice(it.path.removePrefix(dir.path).trimStart('/')) }) ?: return null
        return files[i]
    }

    private fun stamp() = Fmt.fileStamp()

    // ------------------------------------------------------------------ database file (SPEC §15.1)

    fun backupDatabase() = ui.launch {
        val d = backupDir(false) ?: return@launch
        val f = File(d, DateTimeFormatter.ofPattern("yyyy-MM-dd HHmmss").format(Instant.now().atZone(ZoneId.systemDefault())) + "_ainasalib.db")
        store.backupTo(f.path)
        g.log.info("database backed up to ${f.path}")
        ui.message("ok", "done\n${f.path}")
    }

    /** automatic backup before destructive bulk operations (SPEC §19) */
    private suspend fun autoBackup(tag: String): File? {
        val b = g.settings.backupFolder ?: g.ctx.filesDir.path
        val f = File(b, DateTimeFormatter.ofPattern("yyyy-MM-dd HHmmss").format(Instant.now().atZone(ZoneId.systemDefault())) + "_${tag}_ainasalib.db")
        return try {
            f.parentFile?.mkdirs()
            store.backupTo(f.path); f
        } catch (e: Exception) {
            g.log.warning("automatic backup failed: ${e.message}"); null
        }
    }

    fun restoreDatabase() = ui.launch {
        val d = backupDir(true) ?: return@launch
        val f = chooseBackup(d, "select a db backup") { it.endsWith("_ainasalib.db", true) || it.endsWith("_enasalib.db", true) } ?: return@launch
        if (!ui.polar("restore", "this replaces the whole library. continue?")) return@launch
        val playa = core.playa
        playa.beginBlock(null)
        val pr = ui.progress("restore database file", f.name)
        var report = ""
        try {
            autoBackup("before_restore")
            val ctx = g.ctx
            val tmpName = "restore_tmp.db"
            val version = io { EnasaUpgrade.userVersion(f) }
            if (version == 1) {
                report = io { EnasaUpgrade.upgrade(ctx, f, tmpName) }
            } else {
                io {
                    ctx.deleteDatabase(tmpName)
                    f.copyTo(ctx.getDatabasePath(tmpName), overwrite = true)
                    // check that it opens as an ainasa database
                    AinasaDb.open(ctx, tmpName).apply { sql.query("SELECT COUNT(*) FROM Files").close(); close() }
                }
            }
            store.close()
            io {
                val target = ctx.getDatabasePath(AinasaDb.NAME)
                for (suffix in listOf("", "-journal", "-wal", "-shm")) File(target.path + suffix).delete()
                if (!ctx.getDatabasePath(tmpName).renameTo(target)) error("cannot move the restored database into place")
                ctx.deleteDatabase(tmpName)
            }
            store.reload()
            core.bt.reloadDevices()
            g.log.info("database restored from ${f.path}\n$report")
        } catch (e: Exception) {
            g.log.severe("restore failed: ${e.message}", e)
            store.close()
            store.reload()
            pr.close()
            ui.message("error", "restore failed\n${e.message}")
            return@launch
        } finally {
            pr.close()
            playa.endBlock()
        }
        ui.message("ok", "done" + if (report.isNotEmpty()) "\n\n$report" else "")
    }

    // ------------------------------------------------------------------ library text (SPEC §15.2)

    fun exportLib() = ui.launch {
        val d = backupDir(false) ?: return@launch
        val f = File(d, stamp() + "lib.txt")
        core.playa.beginBlock(null)
        val pr = ui.progress("exporting database", "", cancellable = true)
        try {
            io {
                val l = lib
                val songs = store.allSongsWithEvents()
                val filesBySong = l.filesBySong
                val warn: (String) -> Unit = { g.log.warning(it) }
                f.bufferedWriter().use { w ->
                    val nEvents = songs.sumOf { it.events.size }
                    for (line in LibTxt.header(System.currentTimeMillis(), l.folders.size, songs.size, l.files.size, nEvents)) w.write(line + "\n")
                    for (fo in l.folders) w.write(LibTxt.folderLine(fo) + "\n")
                    for ((i, s) in songs.withIndex()) {
                        pr.check()
                        if (i % 100 == 0) pr.set(i, songs.size, s.artist + "\n" + s.titleUni)
                        w.write(LibTxt.songLine(s.artist, s.titleUni, warn) + "\n")
                        for (m in filesBySong[s.id] ?: emptyList()) w.write(LibTxt.fileLine(m, warn) + "\n")
                        for ((date, pct) in s.events) w.write(LibTxt.eventLine(date, pct) + "\n")
                    }
                }
            }
            g.log.info("library exported to ${f.path}")
        } catch (e: Exception) {
            f.delete()
            throw e
        } finally {
            pr.close()
            core.playa.endBlock()
        }
        core.hints.say("finished")
        ui.message("ok", "done\n${f.path}")
    }

    fun importLib() = ui.launch {
        val d = backupDir(true) ?: return@launch
        val f = chooseBackup(d, "select a backup") { it.endsWith("lib.txt", true) } ?: return@launch
        val parsed = try {
            io { LibTxt.parse(f.readLines()) }
        } catch (e: LibTxt.ParseError) {
            ui.message("error, aborting", e.message ?: ""); return@launch
        }
        var clearEvents = false
        if (ui.polar("remove all playevents?", "Do you want to clear playevents before importing?")) {
            clearEvents = !ui.polar("really?", "Are you sure you want to clear playevents before importing?", "no", "yes")
        }
        var clearFiles = false
        if (parsed.hasFiles && ui.polar("remove all files?", "Do you want to clear files before importing?")) {
            clearFiles = !ui.polar("really?", "Are you sure you want to clear files before importing?", "no", "yes")
        }
        val summary = (if (clearEvents) "playevents are CLEARED" else "playevents are not cleared") +
            (if (clearFiles) "\nfiles are CLEARED" else "") +
            "\nbackup file: ${f.path}\ncreated on ${parsed.exportedOn ?: "?"}\nsongs with playevents are imported"
        if (ui.polar("please confirm", summary, "cancel", "do it now")) return@launch
        if (clearEvents || clearFiles) autoBackup("before_import")
        // folders first, each on its own: a folder that cannot be created can be skipped (its file lines are left out)
        for (fo in parsed.folders) {
            if (lib.folders.any { it.name.equals(fo.name, true) }) continue
            try {
                store.addFolder(fo.name, if (fo.path.endsWith("/")) fo.path else fo.path + "/", fo.color)
            } catch (e: Exception) {
                if (!ui.polar("Error", "folder ${fo.name} could not be created:\n${e.message}", "continue", "abort")) return@launch
            }
        }
        core.playa.beginBlock(null)
        val pr = ui.progress("importing database", "", cancellable = true)
        val r = try {
            store.importLib(parsed, clearEvents, clearFiles, { n, max, msg -> pr.set(n, max, msg) }, { pr.cancelled })
        } finally {
            pr.close()
            core.playa.endBlock()
        }
        g.log.info("imported ${f.path}: ${r.songs} songs, ${r.events} events, ${r.files} files, ${r.skippedEvents} events already there")
        core.hints.say("finished")
        val expected = parsed.songCount
        if (expected != null && expected != parsed.songs.size) ui.message("finished, but...", "supposed to insert $expected songs, but inserted ${parsed.songs.size}")
        ui.message("Finished", "successfully finished\n${r.songs} songs\n${r.events} statistics" + if (r.skippedEvents > 0) "\n(${r.skippedEvents} were there already)" else "")
    }

    // ------------------------------------------------------------------ mixes (SPEC §15.3)

    fun exportMixes() = ui.launch {
        val d = backupDir(false) ?: return@launch
        val mixes = io { store.mixes() }
        val f = File(d, stamp() + "mixes.txt")
        io { f.writeText(MixDef.listToJson(mixes)) }
        ui.message("ok", "${mixes.size} mix(es) exported\n${f.path}")
    }

    fun importMixes() = ui.launch {
        val d = backupDir(true) ?: return@launch
        val f = chooseBackup(d, "select a backup") { it.contains("mixes", true) && it.endsWith(".txt", true) } ?: return@launch
        val list = try {
            io { MixDef.listFromJson(f.readText()) }
        } catch (e: Exception) {
            ui.message("error", "cannot read ${f.name}\n${e.message}"); return@launch
        }
        val existing = io { store.mixNames() }.map { it.lowercase() }.toSet()
        var n = 0
        for (m in list) {
            val name = m.name ?: continue
            if (name.lowercase() in existing && !ui.polar("mix already exists", "do you want to import and overwrite existing mix $name?")) continue
            store.saveMix(m); n++
        }
        ui.message("ok", "$n mix(es) imported")
    }

    // ------------------------------------------------------------------ bluetooth devices (SPEC §15.4)

    fun exportBt() = ui.launch {
        val d = backupDir(false) ?: return@launch
        val list = io { store.btDevices() }
        val f = File(d, stamp() + "bluetooth_devices.txt")
        io { f.writeText(BtDevice.listToJson(list)) }
        ui.message("ok", "${list.size} device(s) exported\n${f.path}")
    }

    fun importBt() = ui.launch {
        val d = backupDir(true) ?: return@launch
        val f = chooseBackup(d, "select a backup") { it.contains("bluetooth_devices", true) } ?: return@launch
        val list = try {
            io { BtDevice.listFromJson(f.readText()) }
        } catch (e: Exception) {
            ui.message("error", "cannot read ${f.name}\n${e.message}"); return@launch
        }
        val existing = io { store.btDevices() }
        var n = 0
        for (dev0 in list) {
            val dev = (if (dev0.icon.lowercase() in BtDevice.ICONS) dev0.copy(icon = dev0.icon.lowercase()) else dev0.copy(icon = "none")).copy(address = dev0.address.uppercase())
            val ex = existing.firstOrNull { it.address.equals(dev.address, true) }
            if (ex != null && !ui.polar("${dev.name} already exists", "do you want to import ${dev.name} and overwrite ${ex.name}?")) continue
            if (!core.bt.isPaired(dev.address) && !ui.polar("${dev.name} is not a paired device", "do you still want to import ${dev.name}?")) continue
            store.saveBtDevice(dev); n++
        }
        core.bt.reloadDevices()
        ui.message("ok", "$n device(s) imported")
    }

    // ------------------------------------------------------------------ sleep statistics (SPEC §11.9)

    fun exportSleep() = ui.launch {
        val d = backupDir(false) ?: return@launch
        val nights = io { store.sleepLog() }
        val f = File(d, stamp() + "sleepstatistics.txt")
        io { f.writeText(nights.joinToString("\n") { SleepStats.line(it) } + "\n") }
        ui.message("ok", "${nights.size} night(s) exported\n${f.path}")
    }

    fun importSleep() = ui.launch {
        val d = backupDir(true) ?: return@launch
        val f = chooseBackup(d, "select a backup") { it.contains("sleepstatistics", true) } ?: return@launch
        val nights = io { SleepStats.parse(f.readLines(Charsets.ISO_8859_1)) }
        val n = store.importSleepLog(nights)
        ui.message("ok", "$n night(s) imported")
    }
}
