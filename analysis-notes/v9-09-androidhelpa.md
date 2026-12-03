## AndroidHelpa.cs
Row rendering helpers:
- row_view (generic 2-line row for artists/albums/genres): tvLine1 (bold optional, colored per-folder), tvLine2, cbSelected (checkbox visible only when "anySelected" i.e. multi-select mode), ibttnLevelDown (drill-down button; hidden in select mode). Text coloring: colorThisString(text, colors[]): 1 color => whole text; several folder colors => each CHARACTER colored cycling through the colors (random start + direction) => visual hint that item spans several folders.
- row_song (title row): tvGenre ("[ genre ]"), tvArtist, tvTrackTitle (colored with folder color), tvYearAlbum, tvDuration (m:ss), tvLd ("loaded 3m 2d ago"/"never played"), tvPd ("played 2d 3h ago"), tvPc ("12x  87%"), tvFoldernameFilename ("folder:/rel/path.mp3", hidden if empty), cbSelected. Click/long-click/touch handlers on all subviews.
- makeScrollable(TextView): single line, ellipsize; if text wider than view: ping-pong horizontal scroll animation (marquee) duration 1000+5*overflowPx ms, infinite reverse.
- row_header_playlist: tvHeader (origin label). row_playevent: tvDate "yyyy-MM-dd HH:mm:ss", tvTime relative, tvPercentage "NN%", edit + delete buttons.
Logging: info/warn/severe -> daily file "<FolderDatabaseBackup>/enasalog/yyyy-MM/yyyy-MM-dd_enasa_log.txt" lines "HH:mm:ss info: msg" / " !warning!: " / " !!!!!severe!!!!!: " (+ logcat tag "enasa"); warn/severe also toast + error beep (only in normal state: ToneGenerator CdmaOneMinBeep); info optional toast. Fallback log folder /storage/emulated/0/sound/enasabackup/enasalog/.
beepInfo: ToneGenerator(STREAM_MUSIC,100) CdmaPip 100 ms. 
systemVolume (percent of STREAM_MUSIC max): get; set ramps 1 index step per 100 ms on bg thread.
isMusicActive. wifiIpAddress (disabled, returns null). acquire/releaseWifiLock ("enasaWifiLock", full, not ref-counted) (for webserver).
runOnUiBlocking(activity, action). ensureNotMainThread (debug assert): ALL logic is expected off main thread; UI dialogs are *blocking* calls from worker threads (IUserInteraction).
FileAbstraction: TagLib IFileAbstraction over FileStream (direct file path access => needs MANAGE_EXTERNAL_STORAGE).
