## BroadcastReceiva (manifest filter: MEDIA_BUTTON, com.enasa.previous / com.enasa.playpause / com.enasa.next; priority 999; dynamic filters registered in App)
- AIRPLANE_MODE_CHANGED -> stateChanged(AirplaneModeEnabled)
- BluetoothAdapter STATE_CHANGED -> stateChanged(BluetoothEnabled, on/off)
- A2DP PLAYING_STATE_CHANGED -> log only
- AUDIO_BECOMING_NOISY -> App.playbackInterrupted() (pause)
- com.enasa.previous/playpause/next -> playa.prev/playPause/next ; MEDIA_BUTTON -> playa.play()
- BluetoothHeadset CONNECTION_STATE_CHANGED: in normal state, when a KNOWN (configured) headset connects while A2DP currently on a different device -> connect A2DP to that headset too (2 attempts).
- BluetoothA2dp CONNECTION_STATE_CHANGED: if RegulateVolume: recallSystemVolume(); on disconnect: SpeakerConnected=false if addr == the hard-coded speaker address, HeadphonesConnected=false if addr == the hard-coded headphones address; on connect: if normal state and no music active and device config.autoPlayOnConnect -> playa.play(); set SpeakerConnected/HeadphonesConnected by those hard-coded addresses.
- PHONE_STATE -> App.phoneStateChanged(extra state)
- Alarm: StateManaga.setAlarm fires a broadcast WITHOUT action to this receiver -> falls into default branch => only a warning "ERROR uncaught event" => **alarm does not start in v9 (regression/bug)**. Intended: -> startState(alarm). Historic: integration with "Sleep as Android" (com.urbandroid.sleep.alarmclock.* intents: ALARM_ALERT_START -> alarm, SNOOZE -> beforeWaking, DISMISS / SLEEP_TRACKING_STOPPED -> normal). Historic: CONNECTIVITY_ACTION wifi with home Wi-Fi SSID => HomeWlanConnected(ip) => AtHome.
## MediaSessionCallback: onPlay/onPause/onSkipToNext/onSkipToPrevious/onSeekTo(ms)/onStop(=pause); onMediaButtonEvent (key down, repeat 0): PLAY_PAUSE, PAUSE, PLAY, NEXT, PREVIOUS.
## Observa: ContentObserver on Settings.System -> stateManaga.volumeChanged() (also used as class name for media button receiver component - leftover).
## Preserva: foreground Service (NotSticky), notification id 1 "enasa"/"loading..." in MEDIA_PLAYBACK_CHANNEL, ongoing; calls App.preservaIsReady() -> publish current mp3 info. Purpose: keep process alive.
## BluetoothDeviceConfig (JSON in prefs): name, address, autoconnectOnPlay, autoPlayOnConnect, addressToConnectAfterDisconnect, useForEspHomeConnection.
## BluetoothHelpa: A2DP profile proxy; uses hidden API via reflection: BluetoothA2dp.connect(device), disconnect(device), getConnectionState(device), isA2dpPlaying(device). (Hidden APIs blocked on modern Android => needs replacement strategy.)
- enableBt(): BluetoothAdapter.enable() (deprecated/blocked API 33+), waits (30 s timeouts), then waitForSilence(8 s) (no paired device connecting/disconnecting for 8 s, max 60 s). disableBt(): adapter.disable() with waits.
- connect(config|device, attempts): ensure proxy+BT on; if connected ok; toast "connecting <name>"; invoke connect; wait until Connected (30 s) ; retry sleep 1 s. disconnect(config).
- getDeviceCurrent(): if playa is playing: the bonded device for which isA2dpPlaying; else first KNOWN (configured) bonded device whose connection state == connected. getDeviceCurrent(onlyKnown) -> config (or ad-hoc config).
- listDevicesPaired(), listDevicesPairedUnknown() (paired but not configured).
- autoconnectAtPlay(): (normal state) 1.5 s after play starts: if no A2DP device is playing, connect first configured paired device with autoconnectOnPlay.
- connectOther(deviceNot) (private, for addressToConnectAfterDisconnect idea; unused).
