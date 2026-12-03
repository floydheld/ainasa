package com.ainasa.ui

import android.content.Intent
import android.provider.Settings.ACTION_AIRPLANE_MODE_SETTINGS
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.Preferences

import com.ainasa.R
import com.ainasa.data.Settings
import com.ainasa.domain.Fmt
import com.ainasa.domain.SleepStats

import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/** − / + icon button that repeats while held (500 ms, then every 250 ms) */
@Composable
fun RepeatBttn(res: Int, enabled: Boolean, onStep: () -> Unit) {
    val scope = rememberCoroutineScope()
    val step by rememberUpdatedState(onStep)
    var job by remember { mutableStateOf<Job?>(null) }
    Box(
        Modifier.size(52.dp).padding(2.dp).border(hair, pal.border).alpha(if (enabled) 1f else 0.2f)
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures(onPress = {
                    step()
                    job = scope.launch {
                        delay(500)
                        while (true) {
                            step(); delay(250)
                        }
                    }
                    tryAwaitRelease()
                    job?.cancel()
                })
            },
        contentAlignment = Alignment.Center,
    ) { androidx.compose.foundation.Image(painterResource(res), null, Modifier.size(36.dp), colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(pal.text)) }
}

// ------------------------------------------------------------------ bedtime (SPEC §14.16)

@Composable
fun BedtimeScreen(close: (Any?) -> Unit) {
    val core = LocalCore.current
    val g = core.g
    val p = pal
    val st = g.settings
    var lulOn by remember { mutableStateOf(true) }
    var lul by remember { mutableIntStateOf(st.lulDur.coerceAtLeast(5)) }
    var wakeOn by remember { mutableStateOf(true) }
    var sleep by remember { mutableIntStateOf(st.sleepDur) }
    var fade by remember { mutableIntStateOf(st.fadeDur) }
    var bt by remember { mutableStateOf(st.btDeviceAddress) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val airplane by core.airplane.collectAsState()
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000); now = System.currentTimeMillis()
        }
    }
    val lulEff = if (lulOn) lul else 0
    val minSleep = lulEff + 10
    if (sleep < minSleep) sleep = minSleep
    val wake = now + sleep * 60_000L
    val wakeTime = LocalDateTime.ofInstant(Instant.ofEpochMilli(wake), ZoneId.systemDefault())

    fun setWake(t: LocalDateTime) {
        val ms = t.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        sleep = (((ms - now) / 60_000).toInt()).coerceAtLeast(minSleep)
    }

    @Composable
    fun valueRow(label: String, value: String, enabled: Boolean, check: Boolean?, onCheck: (Boolean) -> Unit = {}, minus: () -> Unit, plus: () -> Unit) {
        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (check != null) Check(check) { onCheck(it) }
            Txt(label, 17.sp, bold = check != null, modifier = Modifier.weight(1f).alpha(if (enabled) 1f else 0.2f))
            RepeatBttn(R.drawable.minus, enabled, minus)
            Txt(value, 22.sp, modifier = Modifier.width(90.dp).alpha(if (enabled) 1f else 0.2f), align = TextAlign.Center)
            RepeatBttn(R.drawable.plus, enabled, plus)
        }
    }

    Column(Modifier.fillMaxSize().padding(10.dp).verticalScroll(rememberScrollState())) {
        valueRow("lullaby duration", Fmt.hmm(lul), lulOn, lulOn, { lulOn = it }, { lul = (lul - 5).coerceAtLeast(5) }, { lul += 5 })
        valueRow("wakeup time", "%02d:%02d".format(wakeTime.hour, wakeTime.minute), wakeOn, wakeOn, { wakeOn = it }, {
            val t = wakeTime.withSecond(0).withNano(0)
            val m = t.minute % 10
            setWake(if (m == 0) t.minusMinutes(10) else t.minusMinutes(m.toLong()))
        }, {
            val t = wakeTime.withSecond(0).withNano(0)
            setWake(t.plusMinutes((10 - t.minute % 10).toLong()))
        })
        valueRow("sleep duration", Fmt.hmm(sleep), wakeOn, null, {}, { sleep = (sleep - 10).coerceAtLeast(minSleep) }, { sleep += 10 })
        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Txt("bt device", 17.sp, modifier = Modifier.weight(1f))
            Bttn(core.bt.device(bt)?.name ?: "<none>") {
                g.ui.launch {
                    val ds = g.store.read { g.store.btDevices() }
                    val i = g.ui.choose("bluetooth device to connect to", null, ds.map { Choice(it.name) } + Choice("<none>")) ?: return@launch
                    bt = ds.getOrNull(i)?.address
                }
            }
            Bttn("turn bt on") { g.ui.launch { core.bt.enable() } }
        }
        valueRow("fade in duration", Fmt.hmm(fade), wakeOn, null, {}, { fade = (fade - 1).coerceAtLeast(0) }, { fade += 1 })
        if (!airplane) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Txt("airplane mode is off", 15.sp, p.warn, modifier = Modifier.weight(1f))
                Bttn("settings") {
                    try {
                        g.ctx.startActivity(Intent(ACTION_AIRPLANE_MODE_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    } catch (_: Exception) {
                    }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
        val canStart = lulOn || wakeOn
        IconBttn(R.drawable.lullaby, Modifier.fillMaxWidth(), 96.dp, enabled = canStart) {
            g.ui.launch {
                offerBedtimeMixes(g, lulOn, wakeOn)
                val pr = g.ui.progress("good night")
                try {
                    core.bedtime.start(lulEff, if (wakeOn) System.currentTimeMillis() + sleep * 60_000L else 0, bt, fade)
                } finally {
                    pr.close()
                }
                close(null)
            }
        }
    }
}

/** SPEC §10.3: the reserved mixes lullaby and alarm are offered with their defaults when missing */
private suspend fun offerBedtimeMixes(g: com.ainasa.AppGraph, lullaby: Boolean, alarm: Boolean) {
    val store = g.store
    val prim = g.primaryFolder ?: return
    for ((name, genres, wanted) in listOf(
        Triple("lullaby", com.ainasa.domain.BedtimeMixes.LULLABY_GENRES, lullaby),
        Triple("alarm", com.ainasa.domain.BedtimeMixes.ALARM_GENRES, alarm),
    )) {
        if (!wanted || store.read { store.mix(name) } != null) continue
        if (!g.ui.polar("mix $name", "there is no mix \"$name\" yet. create it from the default genres? (you can change it in the mix editor)")) continue
        val existing = store.lib.value.files.flatMap { it.genres }
        store.saveMix(com.ainasa.domain.BedtimeMixes.create(name, prim.name, genres, existing))
        g.toast("mix $name saved")
    }
}

// ------------------------------------------------------------------ preferences (SPEC §14.17)

private class Pref(
    val title: String, val summary: String, val kind: Char, // i = int, d = duration (minutes), b = boolean, f = folder
    val key: Preferences.Key<*>?, val min: Int = 0, val max: Int = 100, val step: Int = 1,
    val get: () -> Any?, val set: (Any?) -> Unit,
)

@Composable
fun PreferencesScreen() {
    val core = LocalCore.current
    val g = core.g
    val prefs by g.settings.prefs.collectAsState()
    val st = g.settings
    val list = listOf(
        Pref("Play event", "When a song is played by ####% it counts as 'played'", 'i', Settings.K.PlayEventLimit, 5, 100, 1, { st.playEventLimit }) {
            st.set(Settings.K.PlayEventLimit, it as Int); g.scope.launch { g.store.limitChanged() }
        },
        Pref("Lullaby attenuation", "The lullaby is played at ####% of the normal volume", 'i', Settings.K.VolPlayaLullaby, 1, 100, 1, { st.volPlayaLullaby }) { st.set(Settings.K.VolPlayaLullaby, it as Int) },
        Pref("Lullaby phone volume", "ainasa sets the phone's media volume to ####% for the lullaby", 'i', Settings.K.VolSysLullaby, 1, 100, 1, { st.volSysLullaby }) { st.set(Settings.K.VolSysLullaby, it as Int) },
        Pref("Alarm phone volume", "ainasa sets the phone's media volume to ####% for the alarm", 'i', Settings.K.VolSysAlarm, 1, 100, 1, { st.volSysAlarm }) { st.set(Settings.K.VolSysAlarm, it as Int) },
        Pref("Default lullaby duration", "ainasa proposes #### of lullaby before the music stops", 'd', Settings.K.LulDur, 5, 240, 5, { st.lulDur }) { st.set(Settings.K.LulDur, it as Int) },
        Pref("Default sleep duration", "ainasa proposes #### of sleep before the music starts", 'd', Settings.K.SleepDur, 10, 24 * 60, 10, { st.sleepDur }) { st.set(Settings.K.SleepDur, it as Int) },
        Pref("Snooze", "The alarm stays quiet for #### minutes when snoozed", 'i', Settings.K.SnoozeMin, 1, 60, 1, { st.snoozeMin }) { st.set(Settings.K.SnoozeMin, it as Int) },
        Pref("Audio hints", "Spoken hints and beeps are ####", 'b', Settings.K.NoAudioHints, get = { st.audioHints }) { st.set(Settings.K.NoAudioHints, !(it as Boolean)) },
        Pref("Bedtime phone volume", "ainasa sets the phone's media volume for lullaby, sleep and alarm and restores it afterwards", 'b', Settings.K.RegulateVolume, get = { st.bedtimePhoneVolume }) { st.set(Settings.K.RegulateVolume, it as Boolean) },
        Pref("Volume key gestures", "up-down = play/pause, down-up = next", 'b', Settings.K.VolumeKeyGestures, get = { st.volumeKeyGestures }) { st.set(Settings.K.VolumeKeyGestures, it as Boolean) },
        Pref("Primary folder", "genres and genre mixes come from ####", 'f', Settings.K.PrimaryFolder, get = { g.primaryFolder?.name ?: "" }) { st.set(Settings.K.PrimaryFolder, it as String) },
        Pref("Rejected folder", "a song moved to #### is skipped", 'f', Settings.K.RejectedFolder, get = { g.rejectedFolder?.name ?: "<none>" }) { st.set(Settings.K.RejectedFolder, it as String) },
    )
    prefs.hashCode()
    LazyColumn(Modifier.fillMaxSize()) {
        // SPEC §14.1a: the colours are a page of their own
        item(key = "colours") {
            Row(Modifier.fillMaxWidth().clickable { g.ui.open("colours") { ColorsScreen() } }.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Txt("Colours", 18.sp)
                    Txt("day: ${st.dayPreset.name}, night: ${st.nightPreset.name}, widget: ${st.widgetPreset.name}, notification: ${st.notificationPreset.name}", 14.sp, maxLines = 3)
                }
                Icon(R.drawable.arrow_right, 24.dp)
            }
            Sep()
        }
        items(list, key = { it.title }) { pr ->
            val v = pr.get()
            val shown = when (pr.kind) {
                'd' -> Fmt.hmm(v as Int)
                'b' -> if (pr.title == "Audio hints") (if (v as Boolean) "on" else "off") else ""
                else -> v.toString()
            }
            Row(
                Modifier.fillMaxWidth().clickable {
                    when (pr.kind) {
                        'b' -> pr.set(!(v as Boolean))
                        'f' -> g.ui.launch {
                            val fs = g.store.lib.value.folders
                            val i = g.ui.choose(pr.title, null, fs.map { Choice(it.name, listOf(it.color)) }) ?: return@launch
                            pr.set(fs[i].name)
                        }
                        else -> g.ui.launch {
                            val n: Int = g.ui.screen("number") { close -> NumberEditor(pr.title, v as Int, pr.min, pr.max, pr.step, pr.kind == 'd', close) } ?: return@launch
                            pr.set(n)
                        }
                    }
                }.padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Txt(pr.title, 18.sp)
                    Txt(pr.summary.replace("####", shown), 14.sp, maxLines = 3)
                }
                if (pr.kind == 'b') Switch(
                    v as Boolean, { pr.set(it) },
                    colors = SwitchDefaults.colors(checkedThumbColor = pal.bg, checkedTrackColor = pal.text, uncheckedThumbColor = pal.text, uncheckedTrackColor = pal.bg, uncheckedBorderColor = pal.border),
                )
            }
            Sep()
        }
    }
}

/** SPEC §14.17: number wheel, or hours:minutes wheels (minute wheel in the setting's step) */
@Composable
fun NumberEditor(title: String, initial: Int, min: Int, max: Int, step: Int, duration: Boolean, close: (Int?) -> Unit) {
    var v by remember { mutableIntStateOf(initial.coerceIn(min, max)) }
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.Center) {
        Txt(title, 20.sp, modifier = Modifier.fillMaxWidth(), align = TextAlign.Center)
        Row(Modifier.fillMaxWidth().padding(vertical = 16.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            if (duration) {
                val hours = (0..max / 60).toList()
                val minutes = (0 until 60 step step).toList()
                Wheel(hours.map { "$it" }, hours.indexOf(v / 60).coerceAtLeast(0), Modifier.width(90.dp)) { i ->
                    v = (hours[i] * 60 + v % 60).coerceIn(min, max)
                }
                Txt(":", 32.sp)
                Wheel(minutes.map { "%02d".format(it) }, minutes.indexOf(v % 60 / step * step).coerceAtLeast(0), Modifier.width(90.dp)) { i ->
                    v = (v / 60 * 60 + minutes[i]).coerceIn(min, max)
                }
            } else {
                val values = (min..max step step).toList()
                Wheel(values.map { "$it" }, values.indexOf(v).coerceAtLeast(0), Modifier.width(120.dp)) { i -> v = values[i] }
            }
        }
        Txt(if (duration) Fmt.hmm(v) else v.toString(), 15.sp, modifier = Modifier.fillMaxWidth(), align = TextAlign.Center)
        Row {
            Bttn("cancel", Modifier.weight(1f)) { close(null) }
            Bttn("ok", Modifier.weight(1f)) { close(v) }
        }
    }
}

/** a scroll wheel: five rows visible, the middle one is the value; snaps to rows */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Wheel(values: List<String>, index: Int, modifier: Modifier = Modifier, onIndex: (Int) -> Unit) {
    val rowH = 44.dp
    val state = rememberLazyListState(index)
    val fling = rememberSnapFlingBehavior(state, SnapPosition.Center)
    val on by rememberUpdatedState(onIndex)
    LaunchedEffect(state) {
        snapshotFlow {
            val li = state.layoutInfo
            val center = (li.viewportStartOffset + li.viewportEndOffset) / 2
            li.visibleItemsInfo.minByOrNull { kotlin.math.abs(it.offset + it.size / 2 - center) }?.index
        }.collect { if (it != null) on(it) }
    }
    Box(modifier.height(rowH * 5)) {
        LazyColumn(Modifier.fillMaxSize(), state = state, flingBehavior = fling, contentPadding = PaddingValues(vertical = rowH * 2)) {
            items(values.size) { i ->
                Box(Modifier.fillMaxWidth().height(rowH), contentAlignment = Alignment.Center) { Txt(values[i], 26.sp) }
            }
        }
        Column(Modifier.fillMaxWidth().padding(top = rowH * 2)) {
            Sep(); Box(Modifier.height(rowH - 2.dp)); Sep()
        }
    }
}

// ------------------------------------------------------------------ log viewer (SPEC §14.20)

@Composable
fun LogViewerScreen() {
    val core = LocalCore.current
    val g = core.g
    var text by remember { mutableStateOf("") }
    var tick by remember { mutableIntStateOf(0) }
    val scroll = rememberScrollState()
    LaunchedEffect(tick) {
        while (true) {
            text = g.store.read { try { g.log.today().readText() } catch (_: Exception) { "(no log yet)" } }
            delay(100)
            scroll.scrollTo(scroll.maxValue)
            delay(5000)
        }
    }
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll).padding(4.dp)) {
            Txt(text, 9.sp, maxLines = Int.MAX_VALUE)
        }
        Bttn("refresh", Modifier.fillMaxWidth()) { tick++ }
    }
}

// ------------------------------------------------------------------ sleep statistics (SPEC §11.9)

@Composable
fun SleepStatsScreen() {
    val core = LocalCore.current
    val g = core.g
    var nights by remember { mutableStateOf<List<SleepStats.Night>>(emptyList()) }
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(tick) { nights = g.store.read { g.store.sleepLog() } }
    Column(Modifier.fillMaxSize()) {
        // columns: date | asleep | awake | duration
        @Composable
        fun cols(parts: List<String>, bold: Boolean) = Row(
            Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            for ((i, t) in parts.withIndex()) Txt(t, if (bold) 15.sp else 16.sp, bold = bold, modifier = Modifier.weight(if (i == 0) 1.6f else 1f), align = if (i == 0) TextAlign.Start else TextAlign.End)
        }
        cols(listOf("date", "asleep", "awake", "duration"), true)
        Sep()
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            items(nights) { n ->
                val parts = SleepStats.line(n).split("\t")
                cols(parts + List((4 - parts.size).coerceAtLeast(0)) { "" }, false)
            }
        }
        Row {
            Bttn("export", Modifier.weight(1f)) { g.ui.launch { core.backups.exportSleep().join(); tick++ } }
            Bttn("import", Modifier.weight(1f)) { g.ui.launch { core.backups.importSleep().join(); tick++ } }
        }
    }
}
