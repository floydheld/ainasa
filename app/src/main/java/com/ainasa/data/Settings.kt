package com.ainasa.data

import android.content.Context
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

private val Context.store by preferencesDataStore("ainasa")

/** SPEC §6. Reads are synchronous from the cached preferences; writes go to DataStore in the background. */
class Settings(ctx: Context, private val scope: CoroutineScope) {
    private val ds = ctx.store
    private val _prefs = MutableStateFlow(runBlocking { try { ds.data.first() } catch (_: Exception) { emptyPreferences() } })
    val prefs: StateFlow<Preferences> = _prefs

    init {
        scope.launch { ds.data.collect { _prefs.value = it } }
    }

    private fun <T> get(k: Preferences.Key<T>, d: T): T = _prefs.value[k] ?: d

    private fun edit(f: (MutablePreferences) -> Unit) {
        // update the cache at once so that a read right after a write sees the new value
        val m = _prefs.value.toMutablePreferences()
        f(m)
        _prefs.value = m.toPreferences()
        scope.launch { ds.edit { f(it) } }
    }

    fun <T> set(k: Preferences.Key<T>, v: T?) = edit { if (v == null) it.remove(k) else it[k] = v }

    /** all settings by name (full backup, SPEC §15.0) */
    fun all(): Map<String, Any> = _prefs.value.asMap().mapKeys { it.key.name }

    /** replaces all settings except [keep] with [values], written before it returns (full restore, SPEC §15.0) */
    suspend fun replaceAll(values: Map<String, Any>, keep: Set<String>) {
        val p = ds.edit { m ->
            for (k in m.asMap().keys.toList()) if (k.name !in keep) m.remove(k)
            for ((name, v) in values) {
                if (name in keep) continue
                @Suppress("UNCHECKED_CAST")
                when (v) {
                    is Boolean -> m[booleanPreferencesKey(name)] = v
                    is Int -> m[intPreferencesKey(name)] = v
                    is Long -> m[longPreferencesKey(name)] = v
                    is Float -> m[floatPreferencesKey(name)] = v
                    is Double -> m[doublePreferencesKey(name)] = v
                    is String -> m[stringPreferencesKey(name)] = v
                    is Set<*> -> m[stringSetPreferencesKey(name)] = v as Set<String>
                }
            }
        }
        _prefs.value = p
    }

    // user settings (SPEC §6.1)
    val playEventLimit get() = get(K.PlayEventLimit, 84)
    val volPlayaLullaby get() = get(K.VolPlayaLullaby, 20)
    val volSysLullaby get() = get(K.VolSysLullaby, 50)
    val volSysAlarm get() = get(K.VolSysAlarm, 70)
    val lulDur get() = get(K.LulDur, 40) // minutes
    val sleepDur get() = get(K.SleepDur, 8 * 60)
    val audioHints get() = !get(K.NoAudioHints, false)
    /** bedtime sets the phone volume (lullaby, sleeping, alarm) and restores it afterwards; old key kept */
    val bedtimePhoneVolume get() = get(K.RegulateVolume, false)
    val volumeKeyGestures get() = get(K.VolumeKeyGestures, true)
    val snoozeMin get() = get(K.SnoozeMin, 5)
    val user get() = get(K.User, "")

    // colours (SPEC §14.1a)
    val colorPresets get() = com.ainasa.domain.Themes.parse(_prefs.value[K.ColorPresets])
    fun setColorPresets(l: List<com.ainasa.domain.ColorPreset>) = set(K.ColorPresets, com.ainasa.domain.Themes.encode(l))
    val themeDay get() = get(K.ThemeDay, com.ainasa.domain.Themes.DEFAULT_DAY)
    val themeNight get() = get(K.ThemeNight, com.ainasa.domain.Themes.DEFAULT_NIGHT)
    val themeWidget get() = get(K.ThemeWidget, com.ainasa.domain.Themes.DEFAULT_WIDGET)
    /** not set yet (before 2026-11-18 widget and notification shared one preset): the widget's */
    val themeNotification get() = _prefs.value[K.ThemeNotification] ?: themeWidget
    fun preset(name: String, fallback: String) = com.ainasa.domain.Themes.find(colorPresets, name, fallback)
    val dayPreset get() = preset(themeDay, com.ainasa.domain.Themes.DEFAULT_DAY)
    val nightPreset get() = preset(themeNight, com.ainasa.domain.Themes.DEFAULT_NIGHT)
    val widgetPreset get() = preset(themeWidget, com.ainasa.domain.Themes.DEFAULT_WIDGET)
    val notificationPreset get() = preset(themeNotification, com.ainasa.domain.Themes.DEFAULT_NOTIFICATION)

    // internal (SPEC §6.2)
    val folderNames: List<String>? get() = _prefs.value[K.FolderNames]?.split(';')?.filter { it.isNotEmpty() }
    fun setFolderNames(n: List<String>) = set(K.FolderNames, n.joinToString(";"))
    fun show(kind: String, default: String) = get(stringPreferencesKey("Show$kind"), default)
    fun setShow(kind: String, v: String) = set(stringPreferencesKey("Show$kind"), v)
    fun search(kind: String) = get(stringPreferencesKey("SearchString$kind"), "")
    fun setSearch(kind: String, v: String) = set(stringPreferencesKey("SearchString$kind"), v)
    fun scroll(kind: String) = get(intPreferencesKey("ScrollPos$kind"), 0)
    fun setScroll(kind: String, v: Int) = set(intPreferencesKey("ScrollPos$kind"), v)
    val backupFolder: String? get() = _prefs.value[K.FolderDatabaseBackup]
    val btDeviceAddress: String? get() = _prefs.value[K.BtDeviceAddress]
    val fadeDur get() = get(K.FadeDur, 8) // minutes
    val primaryFolderSetting: String? get() = _prefs.value[K.PrimaryFolder]
    val rejectedFolderSetting: String? get() = _prefs.value[K.RejectedFolder]

    // album mixes (SPEC §14.21)
    val albumSorting: com.ainasa.domain.Sorting
        get() = _prefs.value[K.AlbumSorting]?.let {
            try { com.ainasa.domain.MixDef.json.decodeFromString(com.ainasa.domain.Sorting.serializer(), it) } catch (_: Exception) { null }
        } ?: com.ainasa.domain.GenreMixes.DEFAULTS.first().second
    fun setAlbumSorting(s: com.ainasa.domain.Sorting) = set(K.AlbumSorting, com.ainasa.domain.MixDef.json.encodeToString(com.ainasa.domain.Sorting.serializer(), s))
    val albumTab get() = get(K.AlbumTab, "proposals")
    val albumFolders: List<String>? get() = _prefs.value[K.AlbumFolders]?.split(';')?.filter { it.isNotEmpty() }
    fun setAlbumFolders(n: List<String>) = set(K.AlbumFolders, n.joinToString(";"))

    // persisted state
    val queueJson: String? get() = _prefs.value[K.Queue]
    val trackPosition: Long get() = get(K.TrackPosition, 0L)
    val bedtimeJson: String? get() = _prefs.value[K.Bedtime]

    object K {
        val PlayEventLimit = intPreferencesKey("PlayEventLimit")
        val VolPlayaLullaby = intPreferencesKey("VolPlayaLullaby")
        val VolSysLullaby = intPreferencesKey("VolSysLullaby")
        val VolSysAlarm = intPreferencesKey("VolSysAlarm")
        val LulDur = intPreferencesKey("LulDur")
        val SleepDur = intPreferencesKey("SleepDur")
        val NoAudioHints = booleanPreferencesKey("NoAudioHints")
        val RegulateVolume = booleanPreferencesKey("RegulateVolume")
        val VolumeKeyGestures = booleanPreferencesKey("VolumeKeyGestures")
        val SnoozeMin = intPreferencesKey("SnoozeMin")
        val User = stringPreferencesKey("User")
        val FolderNames = stringPreferencesKey("FolderNames")
        val FolderDatabaseBackup = stringPreferencesKey("FolderDatabaseBackup")
        val BtDeviceAddress = stringPreferencesKey("BtDeviceAddress")
        val FadeDur = intPreferencesKey("FadeDur")
        val PrimaryFolder = stringPreferencesKey("PrimaryFolder")
        val RejectedFolder = stringPreferencesKey("RejectedFolder")
        val Queue = stringPreferencesKey("Queue")
        val TrackPosition = longPreferencesKey("TrackPosition")
        val Bedtime = stringPreferencesKey("Bedtime")
        val Seeded = booleanPreferencesKey("Seeded")
        val ColorPresets = stringPreferencesKey("ColorPresets")
        val ThemeDay = stringPreferencesKey("ThemeDay")
        val ThemeNight = stringPreferencesKey("ThemeNight")
        val ThemeWidget = stringPreferencesKey("ThemeWidget")
        val ThemeNotification = stringPreferencesKey("ThemeNotification")
        val AlbumSorting = stringPreferencesKey("AlbumSorting")
        val AlbumTab = stringPreferencesKey("AlbumTab")
        val AlbumFolders = stringPreferencesKey("AlbumFolders")
    }
}
