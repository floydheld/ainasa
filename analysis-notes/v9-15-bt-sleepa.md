## ActivityBtDeviceManaga ("manage bluetooth devices")
Row per configured device: name | rename | delete (polar "really?" "do you want to delete the device X?"); address; checkbox "autoplay on connect"; "on disconnect connect" button showing target device name or "none" (handler buggy: casts sender to CheckBox; lists only unknown paired devices) ; checkbox "use for esp-home connection". ("autoconnect on play" checkbox commented out in UI but field/handler exist.)
Menu: "select backup folder" (here: ACTION_OPEN_DOCUMENT_TREE - result unhandled), "add bluetooth device" (choose among paired-but-unconfigured devices by name), "export bluetooth devices (N)" -> <backup>/yyyy-MM-dd_HH.mm_bluetooth_devices.txt JSON array; "import bluetooth devices" (choose *_bluetooth_devices.txt; ask overwrite "<name> already exists"; ask if "<name> is not a paired device" "do you still want to import").
## ActivitySleepa (bedtime setup; in v9 unreachable because openSleepa()/menu entry are commented out — feature to be restored)
OnCreate forces startState(normal). Controls (minus/plus image buttons with auto-repeat: RepeatListener 500 ms initial, 250 ms interval):
 - [x] "lullaby duration": value H:MM step 5 min (min 5); unchecking => no lullaby (sleep immediately); default Conf.LulDur (40 min)
 - [x] "wakeup time": clock time (now + sleepDur; steps aligned to 10 min; not earlier than now+lullaby+10min); unchecking => no alarm (sleepDur = infinity)
 - "sleep duration": H:MM step 10 min (> lullabyDur); coupled with wake time (wakeTime = now + sleepDur; display refresh every 30 s)
 - "bt device": button choosing among configured BT devices ("bluetooth device to connect to") or "<none>"; "turn bt on" button
 - "fade in duration": H:MM step 1 min (default 8 min)
 - big lullaby image button: if alarm enabled: persist BtDeviceAddress + FadeDur; progress "good night"; stateManaga.setAlarm(sleepDur); startLullabyOrSleeping(lullabyDur); finish. Disabled if neither lullaby nor alarm.
 Disabled controls alpha 0.2.
