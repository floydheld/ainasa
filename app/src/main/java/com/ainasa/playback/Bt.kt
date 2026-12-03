package com.ainasa.playback

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationManager
import android.app.PendingIntent
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.SystemClock
import android.provider.Settings
import androidx.core.app.NotificationCompat

import com.ainasa.R
import com.ainasa.domain.BedState
import com.ainasa.domain.BtDevice
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * SPEC §12. Adapter control and A2DP connect/disconnect degrade to asking the user (notification
 * that opens the Bluetooth settings) where the platform does not allow them (§12.6).
 */
@SuppressLint("MissingPermission")
class Bt(private val core: PlayerCore) {
    private val g get() = core.g
    private val ctx get() = core.ctx
    private val manager = ctx.getSystemService(BluetoothManager::class.java)
    private val adapter: BluetoothAdapter? get() = manager?.adapter
    private var a2dp: BluetoothA2dp? = null
    private var headset: BluetoothHeadset? = null
    private var lastActivity = 0L

    /** configured devices (cached from the database) */
    @Volatile
    var devices: List<BtDevice> = emptyList()
        private set

    fun hasPermission() = ctx.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    fun start() {
        if (!hasPermission()) return
        val a = adapter ?: return
        core.btEnabled.value = a.isEnabled
        try {
            a.getProfileProxy(ctx, object : BluetoothProfile.ServiceListener {
                override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                    if (profile == BluetoothProfile.A2DP) {
                        a2dp = proxy as BluetoothA2dp
                        updateOutput()
                    } else if (profile == BluetoothProfile.HEADSET) headset = proxy as BluetoothHeadset
                }

                override fun onServiceDisconnected(profile: Int) {
                    if (profile == BluetoothProfile.A2DP) a2dp = null else headset = null
                }
            }, BluetoothProfile.A2DP)
            a.getProfileProxy(ctx, object : BluetoothProfile.ServiceListener {
                override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                    headset = proxy as BluetoothHeadset
                }

                override fun onServiceDisconnected(profile: Int) {
                    headset = null
                }
            }, BluetoothProfile.HEADSET)
        } catch (e: Exception) {
            g.log.warning("bluetooth: ${e.message}")
        }
        reloadDevices()
    }

    fun reloadDevices() {
        g.scope.launch { devices = g.store.read { g.store.btDevices() } }
    }

    fun device(address: String?) = devices.firstOrNull { it.address.equals(address, true) }

    private fun updateOutput() {
        core.output.value = currentA2dp()?.address
    }

    fun currentA2dp(): BluetoothDevice? = try {
        a2dp?.connectedDevices?.firstOrNull()
    } catch (_: Exception) {
        null
    }

    fun paired(): List<BluetoothDevice> = try {
        if (hasPermission()) adapter?.bondedDevices?.toList() ?: emptyList() else emptyList()
    } catch (_: Exception) {
        emptyList()
    }

    fun nameOf(d: BluetoothDevice): String = try { d.name ?: d.address } catch (_: Exception) { d.address }

    fun isPaired(address: String) = paired().any { it.address.equals(address, true) }

    // ------------------------------------------------------------------ events (SPEC §12.3)

    val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            val dev: BluetoothDevice? = i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
            when (i.action) {
                BluetoothAdapter.ACTION_STATE_CHANGED -> {
                    val s = i.getIntExtra(BluetoothAdapter.EXTRA_STATE, -1)
                    core.btEnabled.value = s == BluetoothAdapter.STATE_ON
                    g.log.info("bluetooth " + if (s == BluetoothAdapter.STATE_ON) "on" else if (s == BluetoothAdapter.STATE_OFF) "off" else "state $s")
                    if (s == BluetoothAdapter.STATE_OFF) core.output.value = null
                    if (s == BluetoothAdapter.STATE_OFF && core.airplane.value && g.settings.btDeviceAddress != null) {
                        // keep bluetooth usable for bedtime when airplane mode switches it off (SPEC §11.6)
                        g.scope.launch {
                            delay(5000)
                            if (adapter?.isEnabled == false) enable()
                        }
                    }
                }
                BluetoothDevice.ACTION_ACL_CONNECTED, BluetoothDevice.ACTION_ACL_DISCONNECTED -> lastActivity = SystemClock.elapsedRealtime()
                BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED -> {
                    lastActivity = SystemClock.elapsedRealtime()
                    val s = i.getIntExtra(BluetoothProfile.EXTRA_STATE, -1)
                    if (dev == null) return
                    if (s == BluetoothProfile.STATE_CONNECTED) a2dpConnected(dev)
                    else if (s == BluetoothProfile.STATE_DISCONNECTED) a2dpDisconnected(dev)
                }
                BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED -> {
                    lastActivity = SystemClock.elapsedRealtime()
                    val s = i.getIntExtra(BluetoothProfile.EXTRA_STATE, -1)
                    if (dev != null && s == BluetoothProfile.STATE_CONNECTED) headsetConnected(dev)
                }
            }
        }
    }

    val filter = IntentFilter().apply {
        addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
        addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
        addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
        addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
        addAction(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED)
    }

    private fun a2dpConnected(d: BluetoothDevice) {
        g.log.info("a2dp connected: ${nameOf(d)}")
        core.output.value = d.address
        core.sysVolume.recall()
        if (core.bedState.value != BedState.NORMAL) return
        val conf = device(d.address)
        if (conf?.autoPlayOnConnect == true) g.main.postDelayed({ core.playa.playIfIdle("bluetooth autoplay") }, 1000)
    }

    private fun a2dpDisconnected(d: BluetoothDevice) {
        g.log.info("a2dp disconnected: ${nameOf(d)}")
        core.output.value = currentA2dp()?.takeIf { it.address != d.address }?.address
        core.sysVolume.recall()
        if (core.bedState.value != BedState.NORMAL) return
        if (core.playa.isPlaying) core.playa.pauseInternal()
        val next = device(d.address)?.addressToConnectAfterDisconnect
        if (next != null) g.scope.launch { connect(next, 2) }
    }

    private fun headsetConnected(d: BluetoothDevice) {
        if (core.bedState.value != BedState.NORMAL) return
        val conf = device(d.address) ?: return
        val cur = currentA2dp() ?: return
        if (cur.address != d.address) {
            g.log.info("headset ${conf.name} connected while a2dp is on ${nameOf(cur)}: switching")
            g.scope.launch { connect(d.address, 2) }
        }
    }

    // ------------------------------------------------------------------ auto-connect on play (SPEC §12.4)

    private var autoJob: Job? = null

    fun onPlaybackChanged(playing: Boolean) {
        autoJob?.cancel()
        if (!playing || core.bedState.value != BedState.NORMAL) return
        autoJob = g.scope.launch {
            delay(1500)
            if (currentA2dp() != null) return@launch
            val pairedAddr = paired().map { it.address.uppercase() }.toSet()
            val d = devices.firstOrNull { it.autoconnectOnPlay && it.address.uppercase() in pairedAddr } ?: return@launch
            connect(d.address, 1)
        }
    }

    // ------------------------------------------------------------------ control (SPEC §12.5)

    private suspend fun waitFor(timeoutMs: Long, cond: () -> Boolean): Boolean =
        withTimeoutOrNull(timeoutMs) {
            while (!cond()) delay(250)
            true
        } ?: false

    @Suppress("DEPRECATION")
    suspend fun enable(): Boolean {
        val a = adapter ?: return false
        if (!hasPermission()) return false
        if (a.isEnabled) return true
        g.log.info("enabling bluetooth")
        val asked = try { a.enable() } catch (_: Exception) { false }
        var ok = asked && waitFor(30_000) { a.isEnabled }
        if (!ok && g.ui.foreground) {
            // apps targeting API 33+ may not switch bluetooth on themselves: the system asks the user
            try {
                ctx.startActivity(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                ok = waitFor(30_000) { a.isEnabled }
            } catch (e: Exception) {
                g.log.info("bluetooth enable request failed: ${e.message}")
            }
        }
        if (!ok) {
            ask("please switch bluetooth on")
            ok = waitFor(30_000) { a.isEnabled }
            clearAsk()
        }
        if (ok) {
            // let paired devices finish connecting
            val start = SystemClock.elapsedRealtime()
            lastActivity = maxOf(lastActivity, start)
            waitFor(60_000) { SystemClock.elapsedRealtime() - lastActivity > 8000 }
        } else g.log.warning("bluetooth could not be switched on")
        return ok
    }

    @Suppress("DEPRECATION")
    suspend fun disable(): Boolean {
        val a = adapter ?: return false
        if (!hasPermission()) return false
        if (!a.isEnabled) return true
        val asked = try { a.disable() } catch (_: Exception) { false }
        val ok = asked && waitFor(30_000) { !a.isEnabled }
        if (!ok) g.log.info("switching bluetooth off skipped (not allowed)")
        return ok
    }

    private fun isConnected(address: String) = try {
        a2dp?.connectedDevices?.any { it.address.equals(address, true) } == true
    } catch (_: Exception) {
        false
    }

    private fun reflect(name: String, d: BluetoothDevice): Boolean = try {
        val p = a2dp ?: return false
        val m = BluetoothA2dp::class.java.getMethod(name, BluetoothDevice::class.java)
        m.invoke(p, d) as? Boolean ?: true
    } catch (e: Throwable) {
        g.log.info("a2dp.$name not available: ${e.javaClass.simpleName}")
        false
    }

    suspend fun connect(address: String, attempts: Int): Boolean {
        if (!hasPermission()) return false
        if (isConnected(address)) return true
        val dev = try { adapter?.getRemoteDevice(address.uppercase()) } catch (_: Exception) { null } ?: return false
        val name = device(address)?.name ?: nameOf(dev)
        if (adapter?.isEnabled != true && !enable()) return false
        if (a2dp == null) waitFor(5000) { a2dp != null }
        g.toast("connecting $name")
        g.log.info("connecting $name")
        repeat(attempts) { i ->
            if (reflect("connect", dev)) {
                if (waitFor(30_000) { isConnected(address) }) return true
            } else {
                ask("please connect $name")
                val ok = waitFor(30_000) { isConnected(address) }
                clearAsk()
                return ok
            }
            if (i < attempts - 1) delay(1000)
        }
        g.log.warning("cannot connect $name")
        return false
    }

    suspend fun disconnect(address: String): Boolean {
        if (!hasPermission()) return false
        if (!isConnected(address)) return true
        val dev = try { adapter?.getRemoteDevice(address.uppercase()) } catch (_: Exception) { null } ?: return false
        val name = device(address)?.name ?: nameOf(dev)
        g.toast("disconnecting $name")
        if (reflect("disconnect", dev)) return waitFor(30_000) { !isConnected(address) }
        return false
    }

    // ------------------------------------------------------------------ asking the user (SPEC §12.6 point 3)

    private fun ask(text: String) {
        g.log.info(text)
        val nm = ctx.getSystemService(NotificationManager::class.java)
        val pi = PendingIntent.getActivity(
            ctx, 7, Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(ctx, Notifications.CHANNEL_ALERT)
            .setSmallIcon(R.drawable.enasa_mono_white).setContentTitle(text).setContentText("tap to open the bluetooth settings")
            .setContentIntent(pi).setAutoCancel(true).setPriority(NotificationCompat.PRIORITY_HIGH).build()
        try {
            nm.notify(Notifications.ID_BT, n)
        } catch (_: Exception) {
        }
        if (g.ui.attached) g.toast(text)
    }

    private fun clearAsk() {
        ctx.getSystemService(NotificationManager::class.java).cancel(Notifications.ID_BT)
    }
}
