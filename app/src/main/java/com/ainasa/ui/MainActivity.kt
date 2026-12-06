package com.ainasa.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.lifecycle.lifecycleScope
import android.annotation.SuppressLint
import android.os.PowerManager
import com.ainasa.graph
import kotlinx.coroutines.launch
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp


import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** the only activity: shows what the running player has; it never loads or greets by itself */
class MainActivity : ComponentActivity() {
    private val g get() = graph
    private val askPermissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        g.core.value?.bt?.start()
    }

    var hasFiles by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        g.ui.attach()
        g.startService()
        setContent { AinasaTheme { Root() } }
        if (savedInstanceState == null) {
            handleIntent(intent)
            askOnce()
        }
    }

    /** permissions, and the battery exemption that keeps the always-on player from being stopped */
    private fun askOnce() {
        val want = listOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.READ_PHONE_STATE, "android.permission.POST_NOTIFICATIONS")
            .filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (want.isNotEmpty()) askPermissions.launch(want.toTypedArray())
        val pm = getSystemService(PowerManager::class.java)
        if (!pm.isIgnoringBatteryOptimizations(packageName) && g.settings.prefs.value[ASKED_BATTERY] != true) {
            g.settings.set(ASKED_BATTERY, true)
            try {
                @SuppressLint("BatteryLife")
                val i = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))
                startActivity(i)
            } catch (_: Exception) {
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    override fun onStart() {
        super.onStart()
        g.ui.setForeground(true)
        g.startService()
    }

    override fun onResume() {
        super.onResume()
        hasFiles = g.hasFileAccess()
    }

    override fun onStop() {
        // the bedtime question's exception ends when the screen goes away (or the phone is locked again)
        lockScreenAllowed(false)
        g.ui.setForeground(false)
        super.onStop()
    }

    override fun onDestroy() {
        g.ui.detach()
        super.onDestroy()
    }

    private fun handleIntent(i: Intent?) {
        i ?: return
        val bedtime = i.getStringExtra(EXTRA_OPEN) == OPEN_BEDTIME
        if (bedtime) i.removeExtra(EXTRA_OPEN)
        // never over the lock screen, except the bedtime screen opened by the "bedtime?" full-screen intent (SPEC §11.6)
        if (bedtime) lockScreenAllowed(true)
        lifecycleScope.launch {
            val core = g.awaitCore()
            core.awaitReady()
            if (bedtime) core.flows.openBedtime() else core.flows.handleIntent(i)
        }
    }

    private fun lockScreenAllowed(on: Boolean) {
        setShowWhenLocked(on)
        setTurnScreenOn(on)
    }

    fun requestFileAccess() {
        try {
            startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")))
        } catch (_: Exception) {
            startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
        }
    }

    @Composable
    private fun Root() {
        val core = g.core.collectAsState().value
        if (core == null) {
            Box(Modifier.fillMaxSize().background(pal.bg)) // the player is starting
            return
        }
        CompositionLocalProvider(LocalCore provides core) { Content() }
    }

    @Composable
    private fun Content() {
        val p = pal
        Box(Modifier.fillMaxSize().background(p.bg).systemBarsPadding().imePadding()) {
            Column(Modifier.fillMaxSize()) {
                if (!hasFiles) {
                    Column(Modifier.fillMaxWidth().background(p.header).clickable { requestFileAccess() }.padding(8.dp)) {
                        Txt("grant file access first", 17.sp, p.warn, bold = true)
                        Txt("ainasa reads, tags, moves and deletes your music files by path. tap here to allow access to all files.", 14.sp, maxLines = 4)
                    }
                }
                // a new installation: restoring a full backup is one tap away (SPEC §15.0)
                val lib by g.store.lib.collectAsState()
                val loaded by g.libLoaded.collectAsState()
                if (hasFiles && loaded && lib.folders.isEmpty()) {
                    val core = LocalCore.current
                    Column(Modifier.fillMaxWidth().background(p.header).clickable { core.backups.restoreAll() }.padding(8.dp)) {
                        Txt("the library is empty", 17.sp, p.warn, bold = true)
                        Txt("tap here to restore a backup of ainasa (menu → backup and restore), or add your music in menu → manage folders.", 14.sp, maxLines = 4)
                    }
                }
                MainScreen(Modifier.weight(1f))
            }
            val overlays = g.ui.overlays
            BackHandler(enabled = overlays.isNotEmpty()) { g.ui.closeTop() }
            for ((i, o) in overlays.withIndex()) {
                androidx.compose.runtime.key(o.id) {
                    when (o) {
                        is Overlay.Dialog -> DialogView(o)
                        is Overlay.Screen -> if (o.dialog) Box(
                            Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.25f))
                                .clickable(remember { MutableInteractionSource() }, null) { o.result.complete(null) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                Modifier.fillMaxWidth(0.94f).fillMaxHeight(0.9f).background(p.bg).border(hair, p.border)
                                    .clickable(remember { MutableInteractionSource() }, null) {},
                            ) { o.content { o.result.complete(it) } }
                        } else Box(Modifier.fillMaxSize().background(p.bg).clickable(remember { MutableInteractionSource() }, null) {}) {
                            o.content { o.result.complete(it) }
                        }
                    }
                }
                @Suppress("UNUSED_EXPRESSION") i
            }
        }
    }

    companion object {
        private val ASKED_BATTERY = androidx.datastore.preferences.core.booleanPreferencesKey("AskedBattery")
        const val EXTRA_OPEN = "open"
        const val OPEN_BEDTIME = "bedtime"
    }
}

/** SPEC §14.2 the generic dialog, anchored at the bottom, 94 % wide */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DialogView(d: Overlay.Dialog) {
    val p = pal
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { visible = true }
    BoxWithConstraints(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.25f))
            .clickable(remember { MutableInteractionSource() }, null) { if (d.cancellable) d.result.complete(null) },
        contentAlignment = Alignment.BottomCenter,
    ) {
        val maxH = maxHeight * 0.94f
        AnimatedVisibility(visible, enter = fadeIn(), exit = fadeOut()) {
            Column(
                Modifier.fillMaxWidth(0.94f).heightIn(max = maxH).padding(bottom = 8.dp).background(p.bg).border(hair, p.border)
                    .clickable(remember { MutableInteractionSource() }, null) {}.padding(8.dp),
            ) {
                val header = d.header ?: d.progress?.header
                if (!header.isNullOrEmpty()) Txt(header, 20.sp, maxLines = 3)
                val suffixes = remember { mutableStateMapOf<Int, Pair<String, List<Int>>>() }
                val pending = d.choices.indices.count { d.choices[it].suffix != null && it !in suffixes }
                val pr = d.progress
                if (pr != null) {
                    if (pr.max > 0) {
                        LinearProgressIndicator(progress = { pr.n.toFloat() / pr.max }, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), color = p.text, trackColor = p.border)
                        Txt("${pr.n}/${pr.max}", 13.sp)
                    } else LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 4.dp), color = p.text, trackColor = p.border)
                    if (pr.message.isNotEmpty()) Txt(pr.message, 15.sp, maxLines = 6)
                    pr.song?.let { SongRow(it) }
                    if (pr.cancellable) Bttn("cancel") { pr.cancelled = true }
                } else if (pending > 0) LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 4.dp), color = p.text, trackColor = p.border)
                if (!d.message.isNullOrEmpty()) {
                    Column(Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState()).padding(vertical = 4.dp)) {
                        Txt(d.message, 15.sp, maxLines = 1000)
                    }
                }
                if (d.songs.isNotEmpty()) {
                    val h = if (d.choices.isNotEmpty() && d.songs.size > 1) Modifier.height(200.dp) else Modifier.heightIn(max = 320.dp)
                    LazyColumn(h.fillMaxWidth()) {
                        itemsIndexed(d.songs.take(100)) { _, m -> SongRow(m, path = com.ainasa.domain.Fmt.fullPathShort(m)) }
                    }
                }
                if (d.choices.isNotEmpty()) {
                    LaunchedEffect(Unit) {
                        for ((i, c) in d.choices.withIndex()) {
                            val f = c.suffix ?: continue
                            val r = try { withContext(Dispatchers.Default) { f() } } catch (_: Exception) { "" to emptyList() }
                            suffixes[i] = r
                        }
                    }
                    // as high as the screen allows (enasa: the dialog grows with its choices)
                    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                        for ((i, c) in d.choices.withIndex()) {
                            val s = suffixes[i]
                            val colors = (c.colors + (s?.second ?: emptyList())).distinct()
                            val text = c.text + (s?.first?.let { " $it" } ?: "")
                            Box(
                                Modifier.fillMaxWidth().padding(2.dp).border(hair, p.border)
                                    .clickable { d.result.complete(ChoiceResult.Picked(i, c.text)) }.padding(horizontal = 8.dp, vertical = 10.dp),
                            ) { ColorTxt(text, colors, 16.sp, weight = FontWeight.Medium) }
                        }
                    }
                }
                if (d.textInput != null) {
                    var tv by remember { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(d.textInput, androidx.compose.ui.text.TextRange(d.textInput.length))) }
                    val t = tv.text
                    val fr = remember { FocusRequester() }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            tv, { tv = it }, Modifier.weight(1f).focusRequester(fr), singleLine = true,
                            placeholder = { Text(d.inputHint, color = p.border) },
                            textStyle = TextStyle(color = p.text, fontSize = 16.sp),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = { d.result.complete(ChoiceResult.Typed(t)) }),
                        )
                        Bttn("ok") { d.result.complete(ChoiceResult.Typed(t)) }
                    }
                    LaunchedEffect(Unit) { if (d.choices.isEmpty()) try { fr.requestFocus() } catch (_: Exception) {} }
                }
                if (d.ok) Bttn("ok", Modifier.fillMaxWidth()) { d.result.complete(Unit) }
                Spacer(Modifier.height(2.dp))
            }
        }
    }
}
