package com.ainasa.ui

import android.os.Environment
import android.os.storage.StorageManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

import com.ainasa.domain.BtDevice


import java.io.File
import kotlin.math.roundToInt

/** list + backup folder line + menu button (folder, mix and bluetooth managers) */
@Composable
fun ManagerFrame(backupFolder: String?, onMenu: () -> Unit, content: LazyListScope.() -> Unit) {
    val p = pal
    Column(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), content = content)
        Sep()
        if (backupFolder != null) Txt("backup folder:\n$backupFolder", 14.sp, maxLines = 3, modifier = Modifier.padding(6.dp))
        else Txt("no backup folder selected", 14.sp, p.warn, modifier = Modifier.padding(6.dp))
        Bttn("menu", Modifier.fillMaxWidth(), onClick = onMenu)
    }
}

/** SPEC §14.8 */
@Composable
fun FolderManagerScreen(@Suppress("UNUSED_PARAMETER") close: (Any?) -> Unit) {
    val core = LocalCore.current
    val g = core.g
    val p = pal
    val lib by g.store.lib.collectAsState()
    g.settings.prefs.collectAsState().value
    ManagerFrame(
        g.settings.backupFolder,
        onMenu = {
            g.ui.launch {
                val n = lib.folders.size
                val c = listOf(
                    "select backup folder", "add a folder", "find new files in all folders ($n)", "sync all folders ($n)",
                    "export database ($n folders)", "import database", "backup database file", "restore database file",
                )
                when (g.ui.choose("menu", null, c.map { Choice(it) })) {
                    0 -> core.backups.selectBackupFolderS()
                    1 -> core.backups.addFolder()
                    2 -> core.flows.scan(lib.folders, false)
                    3 -> core.flows.scan(lib.folders, true)
                    4 -> core.backups.exportLib()
                    5 -> core.backups.importLib()
                    6 -> core.backups.backupDatabase()
                    7 -> core.backups.restoreDatabase()
                }
            }
        },
    ) {
        items(lib.folders, key = { it.id }) { f ->
            Column(Modifier.fillMaxWidth().padding(6.dp)) {
                Txt(f.name, 19.sp, p.folder(f.color), bold = true)
                Txt(f.path, 13.sp)
                val exists = remember(f.path) { File(f.path).isDirectory }
                if (!exists) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Txt("this path does not exist", 13.sp, p.warn, modifier = Modifier.weight(1f))
                        Bttn("change path") { core.backups.changePath(f) }
                    }
                }
                Row {
                    Bttn("rename", Modifier.weight(1f)) { core.backups.renameFolder(f) }
                    Bttn("change color", Modifier.weight(1f)) { core.backups.recolor(f) }
                    Bttn("remove folder", Modifier.weight(1f)) { core.backups.removeFolder(f) }
                }
                Row {
                    Bttn("find new files", Modifier.weight(1f)) { core.flows.scan(listOf(f), false) }
                    Bttn("sync folder", Modifier.weight(1f)) { core.flows.scan(listOf(f), true) }
                    Bttn("restructure files", Modifier.weight(1f)) { core.flows.restructure(f) }
                }
            }
            Sep()
        }
    }
}

/** SPEC §14.8 directory picker (D-1) */
@Composable
fun DirectoryPickerScreen(start: String?, close: (String?) -> Unit) {
    val core = LocalCore.current
    val g = core.g
    val ctx = g.ctx
    val roots = remember {
        val sm = ctx.getSystemService(StorageManager::class.java)
        sm.storageVolumes.mapNotNull { it.directory?.path }.ifEmpty { listOf(Environment.getExternalStorageDirectory().path) }
    }
    var dir by remember { mutableStateOf(start?.trimEnd('/')?.takeIf { File(it).isDirectory } ?: roots.first()) }
    var tick by remember { mutableIntStateOf(0) }
    val subdirs = remember(dir, tick) {
        File(dir).listFiles()?.filter { it.isDirectory && !it.name.startsWith(".") }?.sortedBy { it.name.lowercase() } ?: emptyList()
    }
    val root = roots.firstOrNull { dir.startsWith(it) } ?: roots.first()
    Column(Modifier.fillMaxSize()) {
        Txt(dir, 15.sp, bold = true, maxLines = 3, modifier = Modifier.padding(6.dp))
        if (roots.size > 1) {
            Row {
                for (r in roots) Bttn(File(r).name, Modifier.weight(1f)) { dir = r }
            }
        }
        Sep()
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            if (dir != root) item {
                Txt("..", 19.sp, modifier = Modifier.fillMaxWidth().clickable { dir = File(dir).parent ?: dir }.padding(10.dp))
                Sep()
            }
            items(subdirs, key = { it.path }) { d ->
                Txt(d.name, 19.sp, modifier = Modifier.fillMaxWidth().clickable { dir = d.path }.padding(10.dp))
                Sep()
            }
        }
        Sep()
        Row {
            Bttn("new folder", Modifier.weight(1f)) {
                g.ui.launch {
                    val n = g.ui.textInput("new folder", "name of the new folder", "") ?: return@launch
                    if (n.isBlank() || n.contains('/')) return@launch
                    if (!File(dir, n).mkdirs()) g.toast("could not create $n") else dir = File(dir, n).path
                    tick++
                }
            }
            Bttn("cancel", Modifier.weight(1f)) { close(null) }
            Bttn("select this folder", Modifier.weight(1f)) { close("$dir/") }
        }
    }
}

/** SPEC §14.9a */
@Composable
fun ColorPickerScreen(initial: Int, close: (Int?) -> Unit) {
    val p = pal
    var r by remember { mutableIntStateOf((initial shr 16) and 0xff) }
    var g by remember { mutableIntStateOf((initial shr 8) and 0xff) }
    var b by remember { mutableIntStateOf(initial and 0xff) }
    var hex by remember { mutableStateOf("%02x%02x%02x".format(r, g, b)) }
    fun sync() { hex = "%02x%02x%02x".format(r, g, b) }
    val color = (0xff shl 24) or (r shl 16) or (g shl 8) or b
    Column(Modifier.fillMaxSize().padding(10.dp)) {
        @Composable
        fun slider(label: String, v: Int, set: (Int) -> Unit) {
            Txt(label, 15.sp)
            ThinSlider(v.toFloat(), 255f, onChange = { set(it.roundToInt()); sync() })
        }
        slider("monochrome", (r + g + b) / 3) { r = it; g = it; b = it }
        slider("red", r) { r = it }
        slider("green", g) { g = it }
        slider("blue", b) { b = it }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Txt("hex color code:", 15.sp)
            OutlinedTextField(
                hex, { t ->
                    hex = t
                    val c = t.trim().removePrefix("#").toLongOrNull(16)
                    if (c != null && (t.trim().removePrefix("#").length == 6 || t.trim().removePrefix("#").length == 8)) {
                        r = ((c shr 16) and 0xff).toInt(); g = ((c shr 8) and 0xff).toInt(); b = (c and 0xff).toInt()
                    }
                },
                singleLine = true, textStyle = TextStyle(color = p.text, fontSize = 16.sp), modifier = Modifier.padding(start = 8.dp),
            )
        }
        Row(Modifier.padding(vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Txt("preview:", 15.sp)
            Box(Modifier.size(8.dp))
            Txt("02. The Color of Spring", 22.sp, p.folder(color), bold = true)
        }
        Box(Modifier.fillMaxWidth().height(24.dp).background(Color(color)))
        Box(Modifier.weight(1f))
        Row {
            Bttn("cancel", Modifier.weight(1f)) { close(null) }
            Bttn("ok", Modifier.weight(1f)) { close(color) }
        }
    }
}

/** SPEC §14.18 */
@Composable
fun BtManagerScreen(@Suppress("UNUSED_PARAMETER") close: (Any?) -> Unit) {
    val core = LocalCore.current
    val g = core.g
    var devices by remember { mutableStateOf<List<BtDevice>>(emptyList()) }
    var tick by remember { mutableIntStateOf(0) }
    g.settings.prefs.collectAsState().value
    LaunchedEffect(tick) {
        devices = g.store.read { g.store.btDevices() }
        core.bt.reloadDevices()
    }
    fun save(d: BtDevice) = g.ui.launch {
        g.store.saveBtDevice(d); tick++
    }
    ManagerFrame(
        g.settings.backupFolder,
        onMenu = {
            g.ui.launch {
                val c = listOf("select backup folder", "add bluetooth device", "export bluetooth devices (${devices.size})", "import bluetooth devices")
                when (g.ui.choose("menu", null, c.map { Choice(it) })) {
                    0 -> core.backups.selectBackupFolderS()
                    1 -> {
                        if (!core.bt.hasPermission()) {
                            g.ui.message("error", "bluetooth permission missing"); return@launch
                        }
                        val have = devices.map { it.address.uppercase() }.toSet()
                        val paired = core.bt.paired().filter { it.address.uppercase() !in have }
                        if (paired.isEmpty()) {
                            g.ui.message("add a bluetooth device", "no paired device left to add"); return@launch
                        }
                        val i = g.ui.choose("add a bluetooth device", null, paired.map { Choice(core.bt.nameOf(it)) }) ?: return@launch
                        g.store.saveBtDevice(BtDevice(core.bt.nameOf(paired[i]), paired[i].address))
                    }
                    2 -> core.backups.exportBt().join()
                    3 -> core.backups.importBt().join()
                }
                tick++
            }
        },
    ) {
        items(devices, key = { it.address }) { d ->
            Column(Modifier.fillMaxWidth().padding(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Txt(d.name, 19.sp, bold = true, modifier = Modifier.weight(1f))
                    Bttn("rename") {
                        g.ui.launch {
                            val n = g.ui.textInput("rename", "enter a new name for the device", d.name) ?: return@launch
                            if (n.isNotBlank()) save(d.copy(name = n))
                        }
                    }
                    Bttn("delete") {
                        g.ui.launch {
                            if (g.ui.polar("really?", "do you want to delete the device ${d.name}?")) {
                                g.store.deleteBtDevice(d.address); tick++
                            }
                        }
                    }
                }
                Txt(d.address, 14.sp)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Check(d.autoPlayOnConnect) { save(d.copy(autoPlayOnConnect = it)) }
                    Txt("autoplay on connect", 15.sp)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Check(d.autoconnectOnPlay) { save(d.copy(autoconnectOnPlay = it)) }
                    Txt("autoconnect on play", 15.sp)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Txt("on disconnect connect", 15.sp, modifier = Modifier.weight(1f))
                    val target = devices.firstOrNull { it.address.equals(d.addressToConnectAfterDisconnect, true) }
                    Bttn(target?.name ?: "none") {
                        g.ui.launch {
                            val others = devices.filter { it.address != d.address }
                            val i = g.ui.choose("on disconnect connect", null, others.map { Choice(it.name) } + Choice("none")) ?: return@launch
                            save(d.copy(addressToConnectAfterDisconnect = others.getOrNull(i)?.address))
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Txt("icon", 15.sp, modifier = Modifier.weight(1f))
                    Bttn(d.icon) {
                        val i = BtDevice.ICONS.indexOf(d.icon)
                        save(d.copy(icon = BtDevice.ICONS[(i + 1) % BtDevice.ICONS.size]))
                    }
                }
            }
            Sep()
        }
    }
}
