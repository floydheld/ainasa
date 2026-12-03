## MqttClient.cs (NOT a real MQTT client: MQTT-like bridge over Bluetooth Classic RFCOMM/SPP to an ESP32 ("EspHome" gateway) that relays to the broker). Currently never instantiated in v9 (creation commented in App.startOrStopMqttClient; intended: only when BT enabled && at home; device = BT config with useForEspHomeConnection).
Transport: RFCOMM socket to SPP UUID 00001101-0000-1000-8000-00805F9B34FB; reconnect loop w/ 5 s sleep; publishes state MqttConnected.
Frame (both directions): preamble int32 LE 0x534d8008 (bytes 08 80 4D 53), int32 LE topicLen, int32 LE payloadLen, topic UTF8, payload; outgoing additionally appends byte qos (1 = at least once), byte retain(0/1). Empty payload sent as " ". Incoming accepted if topicLen+payloadLen < 1000.
Topics (user_ = conf User, default: the owner's name): 
 IN  enasa/<user>/cmd/playback : play | playPause | playIfIdle | pause | next | prev
 IN  enasa/<user>/cmd/tracka : "1"/"0" -> tracka.setEnabled
 IN  enasa/<user>/cmd/connectBt : "speakers" | "headphones" | <bt address> -> bt.connect(config, 3 attempts); enasa/<user>/cmd/disconnectBt likewise. (speaker and headphones addresses hard-coded)
 OUT enasa/<user>/playing "1"/"0"; genre; artist; trackTitle; yearAlbum; durationStr; ldStr; pdStr; pcStr (current song; empty strings / "0:00" when none); artistTrackTitleNext (or "no song to come"); tracka "1"/"0"; speakerConnected; headphonesConnected.
 Historic (commented): last will enasa/<user>/alive "cya!", alive "OY!", lifesign "."; per-room ESP32 MACs (one per room); MqttEnabled pref; real MQTT lib (MQTTnet-like) before.
## BigBrotha.cs (fully commented out): BLE scanner for fixed ESP32 beacon MACs (one per room, plus a test one), averages RSSI over last 3 s per beacon each second => room presence / AtHome detection; planned to publish "distances" via mqtt and log rssi csv with current song. Experimental; not active.
