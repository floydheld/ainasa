## UI architecture (v9)
- All logic off main thread; UI events -> ThreadPool -> App static functions with an IUserInteraction (UserInteractionAndroid(activity)), which shows BLOCKING dialogs (FragDialog etc.) and returns results. IUserCallback observer for state. Theme: light, white bg, grey (#848484) sans-serif-light text, borderless buttons with 1px #dadada border (2dp when pressed), no action bar, portrait only, dialogs fade in/out.
- IUserInteraction: showMessage(header, message, mp3s), showPolar(header, message, textTrue="yes", textFalse="no", mp3s) -> bool, showChoices(header, message, choices(strings or Choice{text, colors[], lazy 'fix' giving count text+colors}), textInputDefault, allowCancel, mp3s) -> string|null, showTextInput(header, message, default, mp3s) -> string|null, showProgress(header, message) -> IDialog{setProgress(progress, max, message, mp3), close}, showGenreChoosa(mp3s) -> genre string, showPickaForPlaylist(foldernames, show(view name), search, mp3Kong, dontSaveState), showPickaForMp3Kongs(...) -> FoldersMp3Kongs, showTagEdita(mp3s) -> List<Mp3>, showConflictResolva(src1, mp31, src2, mp32) -> Mp3, showMp3Compara(mp3s) -> bool(continue), showStats(), showImportFiles(mp3s), openPreferences/FolderManaga/MixManaga/BtDeviceManaga/WebserverManaga/Sleepa, openYoutubeSearch(mp3), openWebSearch(mp3), openExternalTagEdita(mp3).
- dialog.axml (FragDialog generic): header, loading progress bar, processing progress bar + "n/m" text, scrollable message, scrollable list of mp3 rows (row_song), scrollable choices (buttons) + text input (hint "type here") with "ok", bottom "ok" button.
## Enasa activity (main screen, singleTask, portrait, launcher). Intent filters: VIEW/SEND/SEND_MULTIPLE audio/* (only shows a debug message with the URI - import not implemented); VIEW http://mp3kong.enasa/... (enasa share link) -> opens Picka for playlist with decoded Mp3Kong (view: Artist -> by artist,album or by artist if no albums; Album -> by album (artist "") or by artist,album; Title/Song -> by artist,album; Genre -> songs by genre).
Requests runtime permissions one by one at start. Beep (beepInfo) at start.
Layout top->bottom:
 [genre icon] "[genre]" (22sp; long-click => edit genre of current song)
 [artist icon] artist
 [title icon] "NN.  title" bold, colored in the song's FOLDER color
 [album icon] "YYYY  album"
 stats block (right aligned, click => playevents editor for current song): "loaded 22h 22m ago" / "played 22m ago" / "99x  100%" ; next to it tracka toggle image button (trackaon / trackaoff icon)
 [prev] [play/pause] [next] image buttons
 time elapsed "m:ss" (left) ... "-m:ss" remaining (right); (total duration hidden)
 seek bar (max = duration secs; user drag seeks immediately on every progress change)
 [find] [edit (long-click: edit and move)] [share] [genre-mix] buttons
 status icons row (visible when true): at-home (unused), mqtt/bt-transfer connected, speaker connected, headphones connected
 origin text (origin label of current playlist entry)
 "N songs left, next:" / "no song to come"; next song "artist - NN.  title" (marquee); [playlist] button -> ActivityPlaylist
 bottom bar buttons: mix (click: open Mixa; long-click: pick saved mix -> new playlist "mix: <name>") | artists | albums | songs (open Picka with last used view of that category, all folders = null, saving state) | menu
Position ticker: local 1 s timer increments displayed position while playing (re-synced on playStateChanged).
find button -> App.thisSongFind; edit -> thisSongEdit; share -> thisSongShare (all for current song; error message "currently there is no mp3 playing or loaded!!!").
Genre-mix button: (re)creates predefined genre mixes ("hack"): "best"{playDate -1, playCount +1, esteem +1}, "new"{loadDate +1, playDate -1}, "new & hot"{loadDate+1, playDate-1, playCount+1, esteem+1}, "neglected hits"{playDate-1, playCount-1, esteem+1}, "-often"{playDate-1, playCount-1}, "-recently"{playDate-1}, "rnd"{sortRandomly 1}. Flow: Picka (genres view, PRIMARY folder "library" only) to pick genre(s) -> choose ranking among genre mix names -> Mix with that sorting over selected genres -> top 84 -> newPlaylist origin "<ranking>: [genre], [genre]"; toast "new playlist with N song(s) created".
## UserInteractionAndroid: maps IUserInteraction to FragDialog / Frag* dialogs / activities. openSleepa body commented out (=> bedtime UI unreachable in v9; and menu item "start/stop bedtime" commented out). openYoutubeSearch: ACTION_SEARCH to package com.google.android.youtube with query "artist titleUni"; openWebSearch: ACTION_WEB_SEARCH query "artist titleUni"; openExternalTagEdita: ACTION_SEND audio/* via FileProvider "<pkg>.fileProvider" to package com.fillobotto.mp3tagger. startModalActivity doesn't actually wait (TODO).
## FragDialog (generic bottom-anchored dialog, width 94% of screen, blocking via ManualResetEvent):
- showMessage (ok button), showPolar (2 choice buttons; not cancelable), showChoices (list of left-aligned buttons, optional colored text; optional text input; cancelable => null), showTextInput (edit text + ok; returns trimmed text; cancel => null), showProgress (non-blocking; indeterminate "loading" bar or determinate bar + "p/max"; setProgress throttled to every 0.3 s unless message/mp3 changes; can show current mp3 row).
- Shows up to 100 mp3 rows (row_song) in scroll area (200dp high when choices also present and >1 mp3).
- Lazy "fix" for choices: after display, computes each choice suffix (e.g. "(12)") + colors in background, shows loading bar meanwhile.
