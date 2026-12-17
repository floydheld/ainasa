# ainasa — specification

> **Archived 2026-12-17.** This is the specification ainasa was built from (2026-11) with the changes made up to 1.1-beta4. It is no longer kept up to date: the code is the reference now. The `SPEC §…` references in the code point here.

Rewrite of the Android music player **enasa** in Kotlin.
Reference version: snapshot `original/enasa latest 2026.zip` (project `enasa2`, Xamarin.Android/C#, sources 2019–2024).

This document is self-contained: a developer who has never seen the enasa sources must be able to build ainasa from it.

---

## 0. About this document

### 0.1 Sources analysed

| Tag used below | Snapshot | What it is |
|---|---|---|
| **[2026]** | `enasa latest 2026.zip` | Reference. Project `enasa2`, package `com.enasa2`, C#/Xamarin, min/target SDK 31. Active (compiled) code. |
| **[2026-c]** | same | Code that is present but commented out or unreachable in the reference version. Included on request. |
| **[2019]** | `enasa.zip`, `enasa1.5.zip`, `Enasa before migrating to vs2017.zip` | Previous generation (project `Enasa`, package `com.enasa`), state 2018–2020. `enasa1.5` is the same code half-ported to `enasa2`. |
| **[2016]** | `2025-04-21 Enasa.zip` (files are from 2016-12), `Enasa before svn.zip`, `2016-04-09 Enasa before java binding.zip` | First Xamarin ports. |
| **[2015]** | `enasas.zip` → `enasa/` (Java, 2015-10 … 2016-07), `2015-*_enasa` | Last native Java generation. |
| **[2014]** | `2014-09-24_enasa.zip`, `enasas.zip` → `oldenasas/` (2013) | Early Java generation. |
| **[desktop]** | `enasas.zip` → `Enasa(linux)*` | Data/config files of the desktop Java version (2006–2011); no source. |
| **[NEW]** | — | Not in any snapshot; added here to fix a defect or because a decision requires it. |

Untagged statements describe [2026] behaviour.

### 0.2 Wording

"must" = required. "should" = required unless a technical obstacle is documented. Texts in `"double quotes"` are literal UI strings and must be reproduced exactly (enasa's UI is English, almost entirely lower case).

### 0.3 Decisions taken with the owner (2026-11)

| # | Topic | Decision |
|---|---|---|
| D-1 | File access | Raw file paths with the "all files" permission, plus an in-app directory picker for adding folders and choosing the backup folder. No hard-coded folders. |
| D-2 | Notification | Standard media notification (with correct data) **plus** a home-screen widget carrying the rich information. |
| D-3 | Bedtime trigger | Only enasa's own bedtime screen and own alarm. No "Sleep as Android" coupling. |
| D-4 | Smart home / remote | **Deferred.** Not part of this spec's scope. Planned direction: ainasa as a Sendspin audio source with direct Home Assistant and Music Assistant API control; possibly HTTP control and room presence. Legacy mechanisms are documented in §16 for reference only. |
| D-5 | File naming | Moves keep the relative path. A separate "restructure files" command renames by the [2015] rules. |
| D-6 | Airplane mode | Airplane mode is a **trigger**: switching it on pauses playback and opens the bedtime screen; switching it off ends bedtime. |
| D-7 | Old extras | Add the **sleep statistics log**. Not added: folder/file browser view, accelerometer lullaby prolongation, morning messages. |
| D-8 | Data migration | Same table layout as enasa; an enasa database file is accepted and upgraded once to schema version 2 (§5.3). Mixes and Bluetooth devices come in through their text exports. |
| D-9 | Text export | Full export (folders, files, songs, play events); import reads both the [2019] and the [2026] file variants. |
| D-10 | Look & feel | Same screens, element order, wording and gestures as [2026], built with a current toolkit; adds a dark theme and correct back/rotation/process-death handling. |
| D-11 | Tech stack | Kotlin, Jetpack Compose, Media3 (ExoPlayer + MediaSessionService), Room, coroutines/Flow, DataStore. |
| D-12 | Audio formats | mp3, FLAC, OGG (Vorbis and Opus), M4A — scan, play and tag from the start. (All enasa versions were mp3-only.) |
| D-13 | Commented-out code | Features that are commented out in [2026] are part of the spec unless a decision above excludes them. |
| D-14 | Play tracking | New ruleset (§8): only "next while playing" and the track end judge a song; pause + next, previous and every other way of leaving a song are neutral. Proposed 2026-11-12; **confirmed 2026-11-15 with one change:** every second of playing counts (repeated parts count again); each full 100 % is one play event, a rest of at least the limit one more (140 % = one event, 184 % = two); above 100 % there is never a skip event. |

---

## 1. Product overview

ainasa is a personal, offline music player for a **local, tagged music collection** on the phone. Its distinguishing ideas:

1. **Folders with roles and colours.** The collection lives in a few user-defined root folders (typically `library`, `inbox`, `archive`, `rejected`). Every song is displayed in the colour of its folder. New music arrives in `inbox`, is listened to, given genres and then moved to `library` (or to `rejected`).
2. **Songs vs. files.** A *song* is (artist, base title). Several files can be the same song (album version, live version, remaster, a duplicate in another folder). Listening statistics belong to the song and are shared by all its files.
3. **Play events and esteem.** Every listening is recorded as a *play event* (when, what percentage of the song was heard). From these come "loaded" (first heard), "played" (last heard), play count and **esteem** (a 0–100 % liking score). Skipping a song early lowers its esteem.
4. **Mixes.** Smart playlists: a set of sources (artists, albums, songs, genres, whole folders) plus range filters and sort preferences over the statistics, yielding the best 84 songs.
5. **Tag hygiene.** The database and the file tags are kept in sync; conflicts are shown and resolved field by field; duplicates are found and compared by ear.
6. **Bedtime.** A lullaby mix at low volume that stops when the user has stopped interacting, then an alarm mix that fades in in the morning.
7. **Bluetooth conveniences.** Auto-play on connect, connecting a configured device for bedtime.

Naming used in enasa (kept as internal vocabulary, useful when reading old code or logs):

| enasa name | Meaning |
|---|---|
| Keepa | library database |
| Playa | player + queue |
| Tracka | play-statistics tracker |
| Picka | library browser/picker |
| Mixa / Mix | mix editor / mix |
| Selecta | predecessor of Mixa |
| Sleepa / StateManaga | bedtime screen / bedtime state machine |
| Speaka | text-to-speech |
| Preserva | foreground service that keeps the app alive |
| Observa | system observer (volume, media buttons) |
| Mp3Kong ("conglomeration") | a selector for a group of files (an artist, an album, …) |
| Blocka | lock that releases files from the player during file operations |
| FolderManaga, MixManaga, BluetoothManaga | management screens |
| TagEdita, ConflictResolva, Mp3Compara, GenreChoosa, PlayeventsEdita, ColorPicka | editing dialogs |

---

## 2. Platform and architecture

### 2.1 Platform

- Language Kotlin; UI Jetpack Compose (Material 3 components styled per §14.1); playback Media3; database Room over SQLite; settings DataStore (Preferences); concurrency coroutines/Flow.
- `minSdk` 31 (Android 12), as [2026]. `targetSdk`: see §12.6 — some Bluetooth functions only work for apps targeting API ≤ 32; the choice must be made after the device test described there.
- Application id `io.github.floydheld.ainasa` [2026-12-06; the builds before 1.0 were `com.ainasa`, signed with another key, so 1.0 installs beside them and takes their data by a full backup, §15.0]; code package `com.ainasa`. App label `ainasa`. The app is sideloaded (not distributed through a store); it may therefore use the all-files permission freely.
- Portrait only for all screens [2026]. [NEW] Configuration changes and process death must not lose state or crash (see 2.3).
- All user-visible text in English, lower case as given.

### 2.2 Permissions

| Permission | Purpose |
|---|---|
| `MANAGE_EXTERNAL_STORAGE` | Read, write, move, delete audio files and backups by path (D-1). Requested on first start by sending the user to the system "all files access" screen; the app explains why first. Without it only the settings/menus work and a banner says `"grant file access first"` [NEW]. |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK` | Playback service. |
| `POST_NOTIFICATIONS` (API 33+) | Media notification, bedtime notification. |
| `BLUETOOTH_CONNECT` | Paired-device list, A2DP state, connect/disconnect, adapter on/off (§12). |
| `READ_PHONE_STATE` | Pause/resume around phone calls (§13.4). Optional: if denied, audio-focus handling alone applies. |
| `SCHEDULE_EXACT_ALARM` / `USE_EXACT_ALARM` | Wake-up alarm via `AlarmManager.setAlarmClock`. |
| `USE_FULL_SCREEN_INTENT` | Opening the bedtime screen when airplane mode is switched on (§11.6). |
| `WAKE_LOCK` | Held by Media3 during playback and by the alarm receiver until playback has started. |
| `RECEIVE_BOOT_COMPLETED` [NEW] | Re-arm a pending alarm after reboot. |

Not requested (were in [2026] but unused or tied to deferred features): location permissions, Wi-Fi state/change, `INTERNET`, `ACCESS_NETWORK_STATE`, `BLUETOOTH_PRIVILEGED` (cannot be granted to normal apps). They return with D-4 if needed.

### 2.3 Architecture (binding outline)

enasa is built from static singletons, hand-made locks, raw threads and dialogs that block worker threads. That is the main source of its instability. ainasa must be structured as follows:

- **Single-activity** Compose app + one `MediaSessionService` (`PlaybackService`) that owns the player, the queue, the tracker and the bedtime state machine. The service is the process anchor (replaces Preserva).
- **Layers:** `data` (database store, tag I/O, file I/O, DataStore), `domain` (pure Kotlin: title splitting, selectors, mix ranking, tracker arithmetic, sync logic, naming rules — all unit-tested, no Android imports), `playback` (service and the player core it owns), `work` (the workflows of §9 and §15), `ui` (Compose screens).
- **Ownership (as built, 2026-11-15):** no global singletons. The application object holds one small process-wide graph (settings, log, library store loaded once per process, dialog host). The `PlaybackService` creates and owns the player core (queue/player, tracker, bedtime, Bluetooth, volume, audio hints, workflows) and publishes it to the graph while it runs; the activity only shows what the core has (screens get it through a composition local) and never loads or greets by itself. No ViewModels: state that must outlive a screen lives in the core's flows or in the app-level dialog host, so rotation and recreation lose nothing.
- **State as flows.** What enasa pushed through `IUserCallback` (play state, queue, queue position, song details changed, song replaced, flags) becomes `StateFlow`s exposed by the service/repositories; every screen collects them. The callbacks and their semantics are listed in §7.9.
- **Workflows as suspend functions.** enasa's `IUserInteraction` (blocking `showMessage`, `showPolar`, `showChoices`, `showTextInput`, `showProgress`, …) becomes an interface of `suspend` functions implemented by the UI (a dialog host in the activity). Multi-step workflows (§9) are written once in the domain layer against this interface, exactly as enasa's `App.*` functions were, but they suspend instead of blocking a thread and are cancellable. A workflow started while no UI is attached must fail fast with a logged error, never wait forever.
- **One writer.** All database writes go through one repository with transactions; all queue mutations go through one actor/mutex in the service. No other locking.
- **Main thread** only renders. Database, tag and file work run on `Dispatchers.IO`.
- **Process death:** queue, position and bedtime state are persisted (§6.3, §11.8) and restored.

### 2.4 Libraries to evaluate

- Tag reading/writing: a library that reads **and writes** ID3v2 (mp3), Vorbis comments (FLAC, OGG Vorbis, Opus) and MP4 atoms (M4A) from a file path, e.g. JAudioTagger or a maintained fork. Opus *write* support must be verified before committing to a library (§20).
- Charts (play-event scatter chart, histogram): any Compose-capable chart library or a small own Canvas implementation; the charts are simple (§14.14, §14.15).
- JSON: kotlinx.serialization (import formats in §15 were written by Newtonsoft.Json).

---

## 3. Domain model

### 3.1 Folder

| Field | Rules |
|---|---|
| `name` | Non-empty, unique case-insensitively, must not contain `/`. Shown in the UI and used in exports, mixes and the saved queue. |
| `path` | Absolute directory path, always stored with a trailing `/`. Unique. Folder paths must not nest: a new folder is rejected if its path is a prefix of an existing folder's path or vice versa. The filesystem root is not allowed. |
| `color` | ARGB integer. Alpha must be > 0 (a colour with alpha 0 is treated as "no change" in updates). |

Special names (compared case-insensitively, like every text in ainasa — §3.3a; enasa compared them case-sensitively):

- `library` — the **primary folder**. The genre chooser lists the genres of this folder; the genre-mix button picks genres from this folder; "keep this and delete other" moves the kept file here.
- `rejected` — if the current song is in this folder when a file operation ends, the player skips to the next song instead of resuming (§9.1).

[NEW] The primary folder must be a setting (default: the folder named `library`, else the first folder) instead of a hard-coded name; the "rejected" role likewise (default: folder named `rejected`).

Conventional set-up [2026-c], offered as presets when adding a folder (name / default colour): `library` / `#A2000000` (as in the owner's data; [2026] code used opaque black), `inbox` / `#006400` (dark green), `archive` / `#00008B` (dark blue), `rejected` / `#8B0000` (dark red).

### 3.2 File (enasa: `Mp3`)

A file is one audio file inside a folder. Identity = folder + relative filename (i.e. the full path).

| Field | Type | Notes |
|---|---|---|
| `artist` | text | trimmed; required, must not contain `;` |
| `titleUni` | text | base title (see 3.4); required, must not contain `;` |
| `titleFix` | text | version suffix incl. parentheses, or empty |
| `album` | text | may be empty |
| `track` | int ≥ 0 | 0 = none |
| `year` | int ≥ 0 | 0 = none; otherwise 1000 … current year + 1 |
| `genres` | set of text | enasa keeps them as one string joined by **two spaces** (`"rock  ballad"`); that joined form is the exchange format in exports and in the UI |
| `duration` | seconds (real) | from the tag reader; corrected from the player once played (§7.6) |
| `filename` | text | path relative to the folder path, may contain sub-directories, e.g. `Gianna Nannini/Giannabest - 08 - Io Senza Te.mp3` |
| folder | → Folder | |
| play info | derived | loadDate, playDate, playCount, esteem of the file's **song** (3.6) |

Derived display strings (exact formats):

| Name | Format |
|---|---|
| `title` | `titleUni` if `titleFix` is blank, else `titleUni + " " + titleFix` |
| `trackTitle` | `title` if track = 0, else `"NN.  " + title` (track zero-padded to 2 digits, a dot, **two** spaces) |
| `artistTitle` | `artist + " - " + title` |
| `artistTrackTitle` | `artist + " - " + trackTitle` |
| `artistAlbum` | `artist + " - " + album`, with `"<nameless album>"` for an empty album |
| `yearAlbum` | `"YYYY  album"` (two spaces) / `"YYYY"` / `album` / `""` |
| `genreWP` | `"[ " + genres + " ]"` or `"<no genre>"`. (The main screen uses `"[" + genres + "]"` without inner spaces.) |
| `durationStr` | `m:ss` — minutes = ⌊seconds/60⌋, seconds = round(seconds) mod 60, two digits |
| `fullPathShort` | `foldername + ":/" + filename` |
| `ldStr` | `"never played"` if playCount = 0, else `"loaded " + rel(loadDate)` |
| `pdStr` | `""` if playCount = 0, else `"played " + rel(playDate)` |
| `pcStr` | `""` if playCount = 0, else `"{playCount}x  {esteem}%"` (two spaces) |

`rel(t)` — relative time, two largest units, months = 30 d, years = 365 d:
`"1y 2m ago"`, `"3m 4d ago"`, `"2d 5h ago"`, `"5h 12m ago"`, `"7m ago"`, `"seconds ago"`; for future times `"in …"`. A single unit is used when the second is zero (`"2y ago"`).
A "rough" variant exists for labels (`"3 months"`, `"one year"`, `"12 days"`, `"one hour"`, …).

### 3.3 Song

`Song = (artist, titleUni)`, compared case-insensitively. All files with the same artist and titleUni are the same song and share its play events. Songs outlive their files: deleting a file or a folder keeps the song row and its play events ("playback logs will remain in database"), so statistics reappear when the song is added again.

### 3.3a Texts are never case-sensitive [NEW, owner 2026-11-15]

Every comparison of text is case-insensitive: identities of songs and files, spelling lookups, searches, names of folders, mixes, genres and Bluetooth addresses, folder paths, file names found on storage, backup file names, share-link parameters. A text that differs only in case is the same text; the stored spelling is kept and shown. Changing only the case is possible as a deliberate edit (tag editor, conflict resolver).

### 3.4 Title splitting (`titleUni` / `titleFix`)

The tag stores one title. On reading it is split so that versions of a song are recognised:

```
split(title):
  title = trim(title)
  i = last index of " (" in title
  if i >= 0 and title ends with ")":
     fix = title.substring(i + 1)            // starts with "("
     if fix contains (case-insensitive) any KEYWORD:
        return (titleUni = trim(title.substring(0, i)), titleFix = trim(fix))
  return (titleUni = title, titleFix = "")
```

KEYWORDS: `feat.`, `ft.`, `featuring`, `live`, `cover`, `edit`, `mix`, `rx`, `rmx`, `remix`, `version`, `remastered`, `bonus track`, `hidden track`, `acoustic`, `acoustique`, `unplugged`, `a capella`, `(&`, `(and`, `(vs.`, `(duplicate)`.

Examples: `"Hurt (live)"` → (`Hurt`, `(live)`); `"Song (Part 2)"` → (`Song (Part 2)`, ``). Only the **last** parenthesis group is examined.
On writing, the tag title is `title` (3.2). The user edits the combined title; the split is applied on save.

### 3.5 Selector (enasa: `Mp3Kong`)

A selector names a group of files. Five optional fields; the combination of non-null fields defines the kind:

| Kind | artist | album | titleUni | titleFix | genre | Meaning | Display text |
|---|---|---|---|---|---|---|---|
| Artist | ✓ | – | – | – | – | all files of the artist | `artist` |
| Album | ✓ | ✓ | – | – | – | files with that artist and album. `artist = ""` → that album regardless of artist (compilation). `album = ""` → the artist's files without album. | `artist - album`; `album` (artist empty); `artist (loose songs)` (album empty) |
| Title | ✓ | ✓ | ✓ | ✓ | – | exactly one file identity (artist, album, titleUni, titleFix) | `artist - album - title` |
| Song | ✓ | – | ✓ | – | – | all files of the song | `artist - titleUni` |
| Genre | – | – | – | – | ✓ | all files having that genre | `[genre]` |
| All | – | – | – | – | – | every file (of the given folders) | `all` |

Matching is case-insensitive. A selector is always evaluated together with a **set of folder names**.

**Share link.** A selector can be shared as text:
`http://mp3kong.enasa/?artist=<..>&album=<..>&titleUni=<..>&titleFix=<..>&genre=<..>` — only the set fields, values URL-encoded. ainasa must both produce and accept this exact form (so links exchanged with enasa keep working) and additionally register the same handler for host `mp3kong.ainasa` [NEW]. Parsing must URL-decode each value ([2026] forgot this in the parser).

### 3.6 Play event and play info

`Playevent(songId, date, percentage)` — `percentage` 1…100 = which part of the song was heard in that listening (§8).

Per song:

- `loadDate` = earliest play-event date ("loaded" = first time heard; historically the import date)
- `playDate` = latest play-event date
- `playCount` = number of play events
- **`esteem`** = `round( ( avg(percentage) + 100 · (number of events with percentage > L) / playCount ) / 2 )`, 0 if there are no events.
  `L` = setting *play event limit* (default 84). [2026] hard-codes 84 in the query while also having the setting; [2019] used the setting — ainasa uses the setting everywhere.

A file with `playCount = 0` shows `"never played"` and empty played/count strings.

---

## 4. Tags and file formats

### 4.1 Formats (D-12)

Scanned extensions (case-insensitive): `.mp3`, `.flac`, `.ogg`, `.opus`, `.m4a`. Everything else is ignored. Wherever enasa says "mp3" (UI strings like "adding mp3(s) to selection") the wording is kept.

### 4.2 Field mapping

| ainasa field | ID3v2 (mp3) | Vorbis comment (FLAC/OGG/Opus) | MP4 (M4A) |
|---|---|---|---|
| artist | first value of TPE1 | first `ARTIST` | `©ART` |
| title | TIT2 | `TITLE` | `©nam` |
| album | TALB | `ALBUM` | `©alb` |
| track | number part of TRCK | `TRACKNUMBER` (number part) | `trkn` |
| year | TYER / year of TDRC | year of `DATE` | year of `©day` |
| genres | TCON | all `GENRE` values | `©gen` |
| duration | audio properties | audio properties | audio properties |

Reading: missing text → empty string, missing numbers → 0. **Genres:** take every genre value the tag yields, split each additionally at two consecutive spaces, trim, drop empties, de-duplicate case-insensitively.

Writing: only the six editable fields are written; all other frames, pictures etc. must be preserved. Artist is written as a single value. Genres are written as multiple values where the format supports it.

**Compatibility requirement:** files tagged by enasa (TagLib# 2.3, `Tag.Genres = string[]`, `Tag.Performers = [artist]`) must read back with identical field values, and a file written by ainasa and then read by ainasa must be "in sync" (4.3) with what was written. This must be covered by tests with real files from the owner's library, including files with two or more genres (see §20).

A file whose tag cannot be read is an "access error" in scans; a failed write returns an error text `"writing tag <fullPathShort> failed\n<reason>"`; a missing file `"<fullPathShort>\n doesn't exist!"`.

### 4.3 "In sync" comparison

Two versions of the same file's metadata (in memory / in the database / in the tag) are *in sync* when

- the genre **sets** are equal case-insensitively, and
- artist, titleUni, titleFix, album are equal case-insensitively, and track and year are equal.

Duration is not compared. The comparison yields the list of differing fields (`genre, artist, track, titleUni, titleFix, year, album`), which the conflict resolver displays (§14.11).

---

## 5. Database

One SQLite database `ainasalib.db` in the app's private database directory, accessed through Room. It holds the library **and** (new, D-8 point 7) mixes, Bluetooth device settings, approved duplicates and the sleep log, so that one backup file contains everything.

### 5.1 Schema (version 2)

Table and column names of the library part are kept from enasa (D-8).

```sql
CREATE TABLE Folders(
  FolderId    INTEGER PRIMARY KEY,
  Foldername  TEXT NOT NULL UNIQUE COLLATE NOCASE,
  Folderpath  TEXT NOT NULL UNIQUE,
  Foldercolor INTEGER NOT NULL
);

CREATE TABLE Songs(
  SongId   INTEGER PRIMARY KEY,
  Artist   TEXT NOT NULL COLLATE NOCASE,
  TitleUni TEXT NOT NULL COLLATE NOCASE,
  UNIQUE(Artist, TitleUni)
);

CREATE TABLE Files(
  FileId   INTEGER PRIMARY KEY,
  FolderId INTEGER NOT NULL REFERENCES Folders(FolderId) ON DELETE CASCADE,
  SongId   INTEGER NOT NULL REFERENCES Songs(SongId),
  Track    INTEGER NOT NULL,
  TitleFix TEXT NOT NULL COLLATE NOCASE,
  Year     INTEGER NOT NULL,
  Album    TEXT NOT NULL COLLATE NOCASE,
  Duration REAL NOT NULL,                       -- seconds
  Filename TEXT NOT NULL,                       -- relative to Folderpath
  UNIQUE(FolderId, Filename),                   -- v1: Filename unique across all folders (defect)
  UNIQUE(SongId, TitleFix, Album)
);
CREATE INDEX idxFilesSong  ON Files(SongId);
CREATE INDEX idxFilesAlbum ON Files(Album);

CREATE TABLE Genres(
  GenreId INTEGER PRIMARY KEY,
  Genre   TEXT NOT NULL UNIQUE COLLATE NOCASE
);

CREATE TABLE GenresFiles(
  GenresFilesId INTEGER PRIMARY KEY,
  GenreId INTEGER NOT NULL REFERENCES Genres(GenreId),
  FileId  INTEGER NOT NULL REFERENCES Files(FileId) ON DELETE CASCADE,   -- v1 referenced a non-existent table "File"
  UNIQUE(FileId, GenreId)
);
CREATE INDEX idxGenresFilesGenre ON GenresFiles(GenreId);

CREATE TABLE Playevents(
  PlayeventId INTEGER PRIMARY KEY,
  SongId      INTEGER NOT NULL REFERENCES Songs(SongId),
  Date        INTEGER NOT NULL,                 -- v2: milliseconds since 1970-01-01 UTC (v1: .NET ticks, local time)
  Percentage  INTEGER NOT NULL                  -- 1..100
);
CREATE INDEX idxPlayeventsSong ON Playevents(SongId, Date);

-- new in v2 (were SharedPreferences entries in enasa)
CREATE TABLE Mixes(
  MixId  INTEGER PRIMARY KEY,
  Name   TEXT NOT NULL UNIQUE,
  Json   TEXT NOT NULL                          -- sources, filter factors, sorting; structure see §10.5
);
CREATE TABLE GenreMixes(
  Name TEXT PRIMARY KEY,
  Json TEXT NOT NULL                            -- sorting only
);
CREATE TABLE BtDevices(
  Address TEXT PRIMARY KEY,                     -- MAC
  Json    TEXT NOT NULL                         -- §12.1
);
CREATE TABLE ApprovedDuplicates(
  FileId INTEGER PRIMARY KEY REFERENCES Files(FileId) ON DELETE CASCADE
);
CREATE TABLE SleepLog(                          -- D-7, §11.9
  SleepLogId   INTEGER PRIMARY KEY,
  BedtimeStart INTEGER NOT NULL,                -- ms UTC: bedtime started (lullaby or direct sleep)
  AsleepAt     INTEGER,                         -- lullaby ended -> sleeping
  AlarmAt      INTEGER,                         -- alarm state entered
  AwakeAt      INTEGER,                         -- back to normal
  EndReason    TEXT                             -- 'alarm', 'aborted', 'airplane-off', 'manual'
);
```

`Locations` (unused in every version) is dropped. Foreign keys are enforced (`PRAGMA foreign_keys=ON`).

Housekeeping the application must do (enasa did not):

- A file without genre has **no** `GenresFiles` row (enasa stored a link to an empty-string genre). All queries therefore LEFT JOIN genres.
- After a file's genres change or a file is deleted, genres that are no longer referenced are deleted.
- Deleting a folder deletes its files (cascade) but never songs or play events.
- A song row is created when the first file or play event needs it. A song with no files and no play events may be deleted.

A view equivalent to enasa's `Mp3s` may be defined (one row per file with `Artist, Track, TitleUni, TitleFix, Year, Album, Genre` (= genres joined with two spaces), `Duration, Foldername, Folderpath, Filename, Foldercolor, FolderId, FileId`).

Collations: text comparisons for identity are `NOCASE`; list ordering uses a locale-aware, case-insensitive collation (enasa: Android's `COLLATE UNICODE`; Room: `UNICODE` or `LOCALIZED`). Sorting must place `Ärzte` near `A`, not after `Z`.

### 5.2 Dates

All stored dates are UTC epoch milliseconds. Display uses the device time zone.

### 5.3 Accepting an enasa database (schema version 1 → 2)

Input: an `enasalib.db` as written by [2019]/[2026] (`PRAGMA user_version = 1`, tables `Folders, Songs, Files, Genres, GenresFiles, Playevents, Locations`, view `Mp3s`, plus `android_metadata`).
Reference file for tests: `original/enasa latest 2026.zip` → `lib/2020-04-06 095224_enasalib.db` (4 folders, 8,032 songs, 6,933 files, 55 genres, 7,133 genre links, 128,984 play events, dates from 2000 to 2020).

The upgrade runs once, in one transaction, on a copy; on any failure the copy is discarded and the user's current database is untouched:

1. Create the v2 tables.
2. Copy `Folders`, `Songs`, `Genres` unchanged (ids preserved).
3. Copy `Files`; `Duration` as real.
4. Copy `GenresFiles`, skipping rows whose file or genre does not exist and rows linking to the empty genre; drop duplicate (FileId, GenreId) pairs; then delete the empty genre and unreferenced genres.
5. Copy `Playevents`, converting `Date`: `.NET ticks` are 100-ns units since 0001-01-01 **local wall-clock time**. Convert `localDateTime = 0001-01-01T00:00 + ticks·100 ns`, interpret it in the device's current time zone (ambiguous/skipped DST times: take the earlier/next valid instant), store UTC ms. (Constant: ticks at 1970-01-01 = 621 355 968 000 000 000.) `Percentage` is clamped to 1…100. Skip events dated in the future ([2026] contained a hack that deleted future events of one song — replaced by this rule) and report their number.
6. Skip play events whose `SongId` does not exist. Songs without files are kept (they carry statistics).
7. Drop `Locations`, the old view and `android_metadata`.
8. Report: counts copied/skipped per table.

The same routine is used by "restore database file" when the chosen backup has `user_version = 1`.

### 5.4 Query semantics

All list queries take a **folder filter**: a list of folder names (never empty at the call site; "all" = every folder).

**File identity lookups** (all case-insensitive): by (folder, filename); by (artist, album, titleUni, titleFix); all files of a song (artist, titleUni) ordered by `Year, Album, Track, TitleFix`; all files of a folder ordered by path.

**Spelling lookups** used by the insert check (§9.4): stored spelling of an artist; of a song's titleUni for an artist; of an album for an artist; of an album regardless of artist — each returns the stored string or nothing.

**Standard file ordering** `Artist, Year, Album, Track, TitleUni, TitleFix`; album selectors: `Year, Album, Track, TitleUni, TitleFix`.

**Files by selectors** (`getMp3s(folders, selectors)`): union of the files matched by each selector (§3.5), with play info, in standard ordering per selector kind. Large selector lists must be chunked to respect SQLite's bind-variable limit (enasa: 999; genres 333).

**"Full album" heuristic.** A group (artist, album) is a *full album* when `fileCount > 4` **and** `2 · fileCount > max(track)`. Everything else is *incomplete* ("loose").

**Compilation detection** (albums list): group files by (artist, album). Groups with fewer than 4 files are merged by album name alone; if the merged group has more than one distinct artist, its artist is shown as empty (= compilation). Groups with ≥ 4 files stay per artist (two artists with equally named real albums stay separate).
`isAlbumCompilation(album)` = more than one distinct artist has files with that album name. `hasAlbums(artist)` = the artist's files have more than one distinct album value.

**Artists list.** Columns: artist, number of distinct albums, number of files, distinct folder colours. Modes: all / only artists having at least one full album / only artists having none. Ordered by artist. Search variant: every search term must occur in the artist name.

**Albums list.** Columns: artist ('' for compilations), distinct years (comma list), album, file count, distinct folder colours. Modes: all / full / incomplete; or the albums of one artist (ordered by year, album). Ordered by artist, year, album. Search variant: every term must occur in the album name, or in the artist name of a file that has an album.

**Titles list.** Columns: all file fields + play info. With a selector (Artist, Album, Title, Song, Genre) or, without one, everything in the folder filter ordered by:

| groupedByArtist | groupedByAlbum | order |
|---|---|---|
| yes | yes | Artist, Year, Album, Track, TitleUni, TitleFix |
| yes | no | Album, Track, Artist, TitleUni, TitleFix (as [2026]; see note) |
| no | yes | Album, Track, Artist, TitleUni, TitleFix |
| no | no | TitleUni, TitleFix |

Note: for "songs (by artist)" [2026] orders by album first, which contradicts the artist headers; ainasa orders `Artist, TitleUni, TitleFix` [NEW].
Search variant: every term must occur in artist, album, titleUni or titleFix; ordered Artist, Album, Track, TitleUni, TitleFix.

**Genres list.** Columns: genre, file count, distinct folder colours; ordered by genre; files without genre appear as one row `"<no genre>"`. Search variant: every term must occur in the **genre name** ([2026] searched the artist — defect).

**Counts with colours** (`getTitlesCount`): number of files matching a selector or a search, plus the distinct folder colours of those files; used for the lazily computed `"(n)"` suffixes in choice dialogs.

**Songs with multiple files**: songs having more than one file, ordered by artist, titleUni (§9.9).

**Histogram**: number of play events per percentage value 0…100 (§14.15).

Search terms are always bound as parameters with `LIKE '%' || ? || '%'` and proper escaping of `%`, `_` (enasa concatenated strings into SQL).

---

## 6. Settings and persisted state

### 6.1 User settings (screen "preferences", §14.17)

| Key | Title | Summary text (`####` = current value) | Type / range | Default |
|---|---|---|---|---|
| PlayEventLimit | `Play event` | `When a song is played by ####% it counts as 'played'` | int 5…100 | 84 |
| VolPlayaLullaby | `Lullaby attenuation` | `The lullaby is played at ####% of the normal volume` | int 1…100 | 20 |
| VolSysLullaby | `Lullaby phone volume` | `Enasa sets the phone's media volume to ####% for the lullaby` | int 1…100 | 50 |
| VolSysAlarm | `Alarm phone volume` | `Enasa sets the phone's media volume to ####% for the alarm` (enasa has the typo "for for") | int 1…100 | 70 |
| LulDur | `Default lullaby duration` | `Enasa proposes #### of lullaby before the music stops` | duration, 5-min steps | 0:40 |
| SleepDur | `Default sleep duration` | `Enasa proposes #### of sleep before the music starts` | duration, 10-min steps | 8:00 |
| NoAudioHints [2026-c; the entry is an unfinished stub in enasa, wording new] | `Audio hints` | `Spoken hints and beeps are ####` | on/off | hints on |
| RegulateVolume | `Bedtime phone volume` [owner 2026-11-15: replaces "remember volume per output" — Android remembers the media volume per output itself] | `ainasa sets the phone's media volume for lullaby, sleep and alarm and restores it afterwards` | on/off | off |
| VolumeKeyGestures [NEW] | `Volume key gestures` | `up-down = play/pause, down-up = next` | on/off | on |
| User | `user name` | `used for mqtt` | text | the owner's name — kept for D-4, hidden until then |

"Enasa" in the summaries becomes "ainasa".

[2026-11-17] The first entry of the preferences is `Colours` (summary `day: <preset>, night: <preset>, widget: <preset>, notification: <preset>`), which opens the colour page (§14.1a). Its keys: `ColorPresets` (the presets as JSON: name + one ARGB value per colour role; missing or invalid → the built-in presets), `ThemeDay` (default `light`), `ThemeNight` (default `dark`), `ThemeWidget` (default `dark`), `ThemeNotification` [2026-11-18] (not set: the widget's preset, as both shared one before; else default `dark`); a preset name that no longer exists falls back to the default name, then to the first preset.

### 6.2 Internal settings

| Key | Meaning | Default |
|---|---|---|
| FolderNames | folder filter of the picker: names joined by `;` | all folders |
| ShowGenre / ShowArtist / ShowAlbum / ShowTitle | last view mode per picker kind | `genres` / `artists` / `albums` / `songs (by artist, album)` |
| SearchStringGenre / Artist / Album / Title | last search text per kind | empty |
| ScrollPosGenre / Artist / Album / Title / GenreEdita | first visible row per list | 0 |
| FolderDatabaseBackup | backup folder path | unset |
| BtDeviceAddress | Bluetooth device used for bedtime | unset |
| FadeDur | alarm fade-in duration | 8 min |
| ColorPlaylistCurrentMp3 | background of the current queue row | `#EEEEEE` (light theme) |
| ColorPickaHeaderBackground | background of list section headers and of the selected row in the comparer | `#F4F4F4` (light theme) |
| PrimaryFolder / RejectedFolder [NEW] | see §3.1 | `library` / `rejected` |
| AlbumFolders / AlbumSorting / AlbumTab [2026-12-15] | album screen (§14.21): folder filter (names joined by `;`), sorting of the ranking (§10.5 `sorting` JSON), open tab | primary folder / `best` / `proposals` |
| MaxPlaylistHistory | queue entries kept before the current one | 22 (constant) |
| alarm / bedtime state | §11.8 | — |

### 6.3 Queue persistence

The queue (ordered list of file ids with their origin labels) and the current index are persisted on every change; the open listening of the tracker (§8.5) is persisted with them; the track position is persisted on pause/stop and every 10 s while playing [NEW] (enasa defined a `TrackPosition` key but never used it). On start the queue is restored; entries whose file no longer exists in the database are dropped; the current index is adjusted accordingly; the player is prepared paused at the stored position.

---

## 7. Playback and queue (enasa: Playa)

### 7.1 Queue model

- One linear queue of files. Each entry carries an **origin** label (text saying where it came from; shown as section header in the queue screen and on the main screen). An entry can occur several times.
- A *current* entry. Entries before it are **history**; at most 22 history entries are kept — older ones are dropped whenever entries are added.
- There is no shuffle and no repeat-all. A `loop` flag (repeat current track) exists internally; each loop iteration counts as a new start for the tracker.
- Origin labels used: `"picked by Artist|Album|Title|Genre"`, `"mix: <name>"`, `"nameless mix"`, `"<ranking>: [genre], [genre]"` (genre mix), `"album: <artist> - <album>"` (album button, §14.21; a compilation without artist), `"mix: lullaby"`, `"mix: alarm"`, and for a restored bedtime queue the original origins (enasa wrote `"origins not Restored"` — defect).

### 7.2 Queue operations

| Operation | Behaviour |
|---|---|
| `newPlaylist(files, origin, dontPlay=false)` | Remove everything **after** the current entry (history and current stay), append the files. If something is playing it keeps playing and the new files follow it. If nothing is playing and not `dontPlay`: advance to the first new file and play it (the previously current entry becomes history). If the queue was empty, the first new file becomes current (and plays unless `dontPlay`). With `dontPlay` nothing starts and the current entry is not changed. ([2026] has a quirk here: when the current entry is the very first queue entry, it resumes that entry instead, even with `dontPlay` — not to be reproduced.) |
| `insertAfterCurrent(files, origin)` | Insert directly after the current entry, preserving order. If the queue was empty behaves like append. If nothing is playing: advance to next and play. |
| `append(files, origin)` | Add at the end. If the queue was empty: current = first, start playing. |
| `removeIndices(indices)` | Remove entries. If the current entry is removed: stop playback, release audio focus; current becomes the following entry, else the preceding one, else none. Playback does not start by itself. |
| `remove(file)` | Remove every occurrence of a file (used when a file is deleted), same rule for the current entry. |
| `clearPlaylist()` | Stop, empty queue, no current. |
| `play(index)` | Make that entry current and play it from the start. |
| `getRemainingPlaylist()` | Current entry … end, with origins (used by bedtime to restore). |
| file replaced / details changed | Entries are updated in place (new path after a move, new tags after an edit). |

Every change emits the new queue (files, origins, current index); a pure position change emits only the index.

### 7.3 Transport commands

`play()`, `pause()`, `playPause()`, `stop()`, `next(userSkipped)`, `prev()`, `seek(seconds)`, `playIfIdle()` (play only if no other app is currently playing music).

- `play()`:
  1. bedtime state *sleeping* → instead call "start lullaby or alarm" (§11.4) and return;
  2. bedtime state *lullaby* and the lullaby time is over → go to *sleeping* and return (this check runs at every track start, so the lullaby ends between songs);
  3. no current entry → audio hint `"nothing to play"`, return;
  4. state *normal* → player volume 100;
  5. if the file is blocked by a file operation (§9.1) → return;
  6. prepare the file if needed; if this is the **last** entry of the queue → audio hint `"last one"`; if tracking is off and state is normal → info beep (reminder that statistics are not recorded);
  7. request audio focus; on grant start; publish play state; correct the stored duration from the player's real duration (§7.6).
  A file that cannot be opened is logged, a toast is shown, and [NEW] the player advances to the next entry (enasa stayed stuck).
- `pause()`: in state *lullaby* → go to *sleeping*; in state *alarm* → go to *normal* (this is how the alarm is dismissed); otherwise pause and abandon audio focus.
- `stop()`: release the file; the UI shows it like a pause at the same position.
- `next(userSkipped=true)`: if `userSkipped` and state *lullaby* → prolong the lullaby (§11.3). No next entry → hint `"the end"`, stop. Else advance and play. Automatic advance at track end calls `next(false)`.
- `prev()`: state *lullaby* → prolong the lullaby (and go to the previous entry). State *alarm* → **snooze** (§11.5) and return. No previous entry → hint `"the beginning"`, stop. Else go back one entry and play from the start. (There is no "restart current track if position > n seconds" rule.)
- `seek`: allowed while playing or paused; publishes the new position.

### 7.4 Volume

The player has its own volume 5…100 (percent of the system media volume; values below 5 are raised to 5). It is applied on a perceptual curve: `gain = 10 ^ ( log4(volume/100) )`, i.e. `volume = 50` → gain ≈ 0.32, `25` → 0.1, `100` → 1.
A **fader** changes the player volume linearly in 1-% steps from the current value to a target over a duration (step interval = duration / steps, at least 50 ms); starting a new fade or any bedtime state change cancels a running fade.
In state *normal* every `play()` resets the volume to 100.

### 7.5 Audio focus, noisy, calls

Audio attributes: usage *media*, content type *music*. Focus is requested as permanent gain, accepting delayed gain.
Only in bedtime state *normal*:

| Event | Reaction |
|---|---|
| focus loss (permanent or transient) | "playback interrupted": pause, remember the time |
| focus loss, may duck | player volume 25 |
| focus gain (after ducking) | player volume 100 |
| focus gain (after loss) | player volume 100 and **resume** — but [NEW] only if the pause was caused by the focus loss, not if the user paused in between (enasa resumed unconditionally) |
| `ACTION_AUDIO_BECOMING_NOISY` (headphones unplugged, Bluetooth gone) | "playback interrupted": pause |
| A2DP device disconnected [2026-c] | pause |

Phone calls (needs `READ_PHONE_STATE`; only in state *normal*): idle → ringing/off-hook: if playing, pause and mark "paused by call"; if playback was interrupted less than 3 s ago (the call's focus loss arrived first), also mark. → idle: if marked, wait 2 s, then play; clear the mark. A manual pause by the user clears the mark [2019].

In the other bedtime states focus changes and calls are ignored (the alarm keeps playing).

### 7.6 Duration correction

When a file starts playing, the duration reported by the player replaces the stored duration if they differ after rounding to whole seconds (tag-derived durations of VBR files are often wrong). The change is published as "details changed".

### 7.7 Gapless / crossfade

None in any version. Media3's default gapless playback of consecutive items is welcome but not required.

### 7.8 Audio hints

Spoken via text-to-speech [2019]/[2026-c] (§13.7), suppressed by the *Audio hints* setting: `"nothing to play"`, `"last one"`, `"the beginning"`, `"the end"`. Info beep: short pip tone on the music stream (enasa: `ToneGenerator`, `TONE_CDMA_PIP`, 100 ms). Error beep: `TONE_CDMA_ONE_MIN_BEEP`, only in state *normal* (never wake the user at night).

### 7.9 Published state (replaces `IUserCallback`)

| Flow | Content |
|---|---|
| play state | playing yes/no + track position (s) at the moment of change; consumers extrapolate while playing |
| queue | files, origins, current index |
| file details changed | a file's tags or statistics changed → every screen showing it refreshes |
| file replaced | old file → new file (moved) or → none (deleted) |
| flags | tracking enabled; Bluetooth enabled; airplane mode; a configured Bluetooth output connected (which one, with its icon §12.1); bedtime state; (reserved: at home, remote connected — D-4) |

A new subscriber immediately receives the complete current state.

---

## 8. Play tracking (enasa: Tracka)

Purpose: turn listening into play events without the user having to think about it, so that esteem (§3.6) reflects whether a song is appreciated.

**Status: ruleset D-14, confirmed 2026-11-15, replaces the enasa tracker.** §8.8 lists what changes against enasa.

### 8.1 Principle

Only two things say something about a song:

- it was **heard** (practically) to the end → it is appreciated;
- it was **skipped while it was playing** → it was not wanted.

Every other way of leaving a song — pausing, going back, picking something else, a call, the queue being replaced — says nothing about the song and must leave no trace in the statistics. The one deliberate gesture is **pause, then next**: "leave this song without judging it".

### 8.2 Terms

- **Listening**: one sitting with one song (song = artist + base title, so all files of the song share it). It starts when the song starts playing and no listening for it is open, and ends when it is *concluded* (8.4).
- **Heard part `h`**: the playing time of the listening relative to the track's duration, in percent. Every second the player is playing counts — a stretch played twice counts twice, a stretch jumped over by seeking does not count, seeking itself adds nothing. `h` can exceed 100. Nothing needs to be remembered about *which* parts were heard.
- **Events of `h`**: every full 100 % of `h` is one play event of 100 %; the rest, if it is at least `L`, is one more event with that percentage. A rest of 98 % or more counts as a full 100 %. Examples with `L` = 84: 90 % → one event 90 %; 100 % or 140 % → one event 100 %; 184 % → two events (100 %, 84 %); 200 % → two events of 100 %.
- **Limit `L`**: the setting *play event limit* (default 84 %).
- **Zapping threshold**: 5 seconds heard.

### 8.3 How a song is left

| Way of leaving the current song | Class |
|---|---|
| **next** pressed **while the song is playing** — any source: main screen, notification, widget, headset/Bluetooth button, volume-key gesture | **skip** |
| the track reaches its end | **end** |
| **next** pressed while paused (pause + next) | neutral |
| **previous** pressed (playing or paused) | neutral |
| another queue entry is tapped; the queue is replaced or cleared; the entry is removed from the queue | neutral |
| a new playlist is started while the song is paused (the player moves on to the first new song) | neutral |
| automatic advance that the user did not ask for (e.g. after a file was moved to the *rejected* folder) | neutral |
| the file is deleted, moved or re-tagged | neutral |
| bedtime starts, the app is closed or killed | neutral |

Pausing — by the user, a phone call, another app taking the audio, headphones unplugged, Bluetooth disconnecting — does not leave the song at all. The song stays current and its listening stays open, for as long as it takes.

### 8.4 What is recorded

The tracker evaluates at every pause and whenever the current song is left (8.3), by the first matching rule:

| # | Situation | Result |
|---|---|---|
| 1 | Tracking is switched off | Nothing is recorded and nothing is remembered; music played while tracking is off does not add to `h`. |
| 2 | `h ≥ L` — at a pause, at the track end, or on leaving in **any** way | The **play events of `h`** (§8.2). The song was heard; how it is left afterwards does not matter, and above 100 % there is never a skip event. Events are written at the first evaluation that finds them and their percentage is raised, or a further event added, if more is heard before the song is left (pause at 90 %, resume, end → one event, 100 %). The listening is concluded when the song is left. |
| 3 | left by **skip**, less than 5 s heard | Nothing. The listening is discarded (zapping through the queue is not a judgement). |
| 4 | left by **skip**, `h < L` | **Play event** with percentage `h` (at least 1) — the negative signal. The event is *provisional* (8.5). |
| 5 | left by **end**, `h < L` (large parts were jumped over by seeking) | **Play event** with percentage `h`; concluded. |
| 6 | left **neutral**, `h < L` | **Nothing is recorded.** The listening is *set aside* with its heard part (8.5). |
| 7 | pause, `h < L` | Nothing; the listening stays open. |

A play event's date is the moment it is recorded.

**Hearing a song again.** After a listening is concluded (rules 2 and 5), the next time the song plays a new listening starts — so a song heard twice in a row gives two events. Without leaving the song, replaying it (seeking back, repeat) simply adds playing time: two full plays are 200 % = two events.

### 8.5 Coming back to a song

- **Set-aside listenings** (rule 6) are remembered. If the song plays again, the listening simply continues: the earlier heard part still counts, and whatever happens next is judged by 8.4 as one listening. Example: song B is at 40 %, *previous* is pressed to hear A once more; B then plays again from the start to the end → one event, 100 %.
- **Provisional skips** (rule 4): if a skipped song is played again while it is still remembered (the classic case: skipped by mistake, *previous* pressed), the skip event is **deleted** and the listening continues with its heard part as if the skip had not happened.
- **How long:** a set-aside listening or provisional skip is remembered for **60 minutes** after the song was last the current song, and at most for the 25 most recent songs. After that a set-aside listening is dropped without any record and a skip event becomes final. A song that is still the current song (paused) is never dropped, however long the pause.
- The open listening of the current song (song, playing seconds, ids of its events) is persisted with the queue (§6.3), so a restart of the app in the middle of a song neither loses the heard part nor creates a second event.

### 8.6 Examples

| What happens | Recorded |
|---|---|
| Song plays to the end | 100 % |
| Listened to 90 %, then next | 90 % (≥ limit: counts as played) |
| Pause at 90 %, resume, song ends | 100 %, one event |
| Next after 1:00 of a 4:00 song, while playing | 25 % (skip) |
| Next after 3 seconds | nothing |
| Pause at 1:00, then next | nothing |
| Pause at 1:00, an hour later a new mix is started | nothing |
| Pause at 1:00, resumed next morning, heard to the end | 100 %, one event |
| At 40 % of B press previous, hear A again, B then plays through | A: one more event (if heard ≥ limit); B: 100 %, one event |
| Skipped B at 20 % by mistake, previous, B heard to the end | 100 %, one event (the 20 % skip is withdrawn) |
| Skipped B at 20 %, never came back | 20 % |
| Phone call during a song, song continues afterwards to the end | 100 %, one event |
| Jumped by seek bar from 0:30 to the last 30 s of a 4:00 song, song ends | 25 % |
| Favourite part heard three times by seeking back, then to the end (150 %) | 100 %, one event |
| Song heard completely, seek to start, heard completely again | two events of 100 % |
| Song heard completely, seek to start, next after 40 % more (140 %) | 100 %, one event (no skip) |
| Song heard completely, seek to start, next after 84 % more (184 %) | two events: 100 %, 84 % |
| Tapped another song in the queue at 50 % | nothing |
| Anything while tracking is off, or during lullaby / sleeping / alarm | nothing |

### 8.7 Other rules

- **Enabled flag**, toggled by the tracker button on the main screen; published as a flag; default on. Switched off in bedtime states lullaby, sleeping and alarm and on again when bedtime returns to normal (music played by bedtime must not distort the statistics).
- When tracking is off in state normal, starting a song gives the info beep (§7.3) as a reminder.
- After an event is inserted, changed or deleted, the song's play info is recomputed and "details changed" is published for its files.
- The tracker receives from the player: *started playing (file, position)*, *paused (position)*, *seeked (from, to)*, *left current song (class per 8.3)*. The class must be passed explicitly by whoever causes the change; the tracker never guesses it.
- Manual editing of play events: §14.14.

### 8.8 Differences from enasa [2026]

| enasa | ainasa |
|---|---|
| Any change to another song records the partial listening as an event, however the song was left (pause + next, previous, new playlist, removal …). | Only *next while playing* and the track end record a partial listening; everything else is neutral. |
| Heard amount = wall-clock playing time ÷ duration, accumulated without limit; replaying a part counts again; the surplus above 100 % is carried into further events. | Same measure (playing time, repeats count); each full 100 % is one event and a rest ≥ `L` one more; never a skip event above 100 %. |
| A partial event is extended when the song is resumed (same idea as the provisional skip), with no time limit, for the 25 most recent songs. | Same, limited to 60 minutes after the song was last current. |
| With tracking off the heard time is still accumulated and can be recorded once tracking is switched on. | Nothing is counted while tracking is off. |
| Less than 5 s heard is ignored. | Unchanged. |
| Events ≥ 98 % become 100 %. | Unchanged. |

Existing play events are not touched by the new rules.

---

## 9. Library management

All workflows below are driven from menus and buttons described in §14 and talk to the user through the dialog primitives of §14.2. "Polar" = yes/no question.

### 9.1 File-operation lock (enasa: Blocka)

Before files are renamed, moved, deleted, re-tagged, or the whole library is scanned/exported/imported, the player must let go of them:

- `beginBlock(paths | all)`: remember whether the player was playing and (if the current file is affected or `all`) the track position minus 0.25 s; stop the player. Nested calls are counted; paths of nested calls are added.
- `endBlock(fromTrackStart=false)`: when the outermost block ends, restore: if the current entry's folder is the *rejected* folder → `next()`; otherwise prepare the current file at the remembered position (or 0 if `fromTrackStart`) and resume playing only if it was playing before.
- While blocked, `play()` on an affected file does nothing.

### 9.2 Folders

Add, rename, recolour, remove (§14.8). Renaming keeps the path. Removing a folder removes its files from the database (not from storage) and keeps statistics. Constraints §3.1.

### 9.3 Scanning: "find new files" (fast) and "sync folder" (full)

For one folder or all folders; inside a block for the whole library; progress dialog titled `"find new files"` / `"sync folder"` with the step texts below.

1. `"looking for songs in database (<folder>)"` — load the folder's files from the database.
2. `"looking for songs on storage (<folder>)"` — list audio files recursively.
3. `"checking for dead entries in database"` — database entries without a file are *dead*. File names are compared case-insensitively; an entry whose name differs only in case is not dead, its stored name is corrected to the one on storage (logged).
4. Full sync only: `"reading tags and checking with database"` — for each existing entry read the tag and compare (§4.3); unreadable → *access error*; different → *out of sync*.
5. `"reading tags of newly found files"` — files on storage not in the database are *new* (unreadable → access error).
6. Write the complete result lists to the log. Show message `"result"`:
   ```
   N accesss errors
   N dead database entries
   N new songs found
   N songs out of sync

   treating them now.. continue?      (or: nothing to do)
   ```
7. Access errors: message listing the paths, `"not doing anything about it..."`.
8. Dead entries: polar `"these songs.."` / `"are about to be removed from database because N file(s) don't exist"` (+ line `"(only showing 30)"` when more) + line `"ok?"`, buttons `"do it"` / `"no!"`, showing the songs. On yes remove each (retry/skip on failure). [2026-c] Approved-duplicate marks of removed files disappear with them (automatic through the foreign key).
9. New files: [2026] asks a polar `"these songs.."` / `"are about to be added to the database (N)"` (+ `"(only showing 30)"`, `"ok?"`; `"do it"` / `"no!"`) showing at most 30 songs; [2026-c] the intended replacement is the review list (§14.19) showing all of them, with that text as its header — ainasa uses the review list. On confirmation run the insert check (§9.4) for each file.
10. Out of sync: for each, resolve database vs. tag in the conflict resolver (§9.6); if the user gives up on one, ask `"continue?"`.

[NEW] Every loop over many files must be cancellable from the progress dialog.

### 9.4 Insert check (`checkAndInsertFile`)

Runs for every new file; loops until the file is acceptable or the user cancels (cancel = file is not inserted). The file's row(s) are shown in each dialog.

1. Already in the database (folder + filename) → error `"the song is already in the database:"` + path.
2. `;` in artist or titleUni → text input `"please remove all semicolons (;) in artist|titleUni"`.
3. Artist empty → text input `"please enter the artist for this song"`.
4. Title empty → text input `"please enter the title for this song"` (split per §3.4).
5. Year not 0 and outside 1000 … current year + 1 → text input `"please enter the year for this song"`.
6. Identity (artist, album, titleUni, titleFix) already exists → choices, message `"the first song below is already in the database.\nin order to add the second song below you have to change one of the following:"`, showing existing and new file: `"artist"`, `"album"`, `"title"` (each → text input), `"skip"`, `"add (duplicate)"` (sets titleFix to `"(duplicate)"`; if a titleFix exists already: message `"sorry"` / `"can't add (duplicate) because there is <titleFix>"`).
7. Spelling normalisation — if the artist exists with different upper/lower case, adopt the stored spelling; likewise the song's titleUni for that artist; likewise the album (first for that artist, else any artist). No question ([2026-c] asked `"correcting the case from <new> to <stored>. ok?"`) and the tag is not rewritten for a case difference alone (§3.3a).
8. [2026-c] Album-year consistency: if the album (same artist) already has files and the set of years including the new file's has more than one value: error beep, choices `"<artist> - <album>\nWhat is the year for this album?"` with the distinct years and `"ignore"`. A chosen year is written to **all** files of the album (tag + database) and to the new file.
9. If anything was changed, write the tag (failure → message `"error writing tag"`, file not inserted).
10. Insert the file (creating song and genres as needed).

### 9.5 Applying an edited file (`sync`)

Input: a file object with new field values. Inside a block for that file, progress `"applying"`.

1. Read the tag (`"can't read tag:"` on failure) and the database row (`"not in lib:"`).
2. If the new values equal both → done.
3. If identity fields changed and another file already has the new identity → message `"duplicate"` / `"the changes aren't possible because the following songs would be duplicates:"`, abort.
4. If artist or titleUni changed, the **song** changes. All *other* files of the old song are affected too: they get the new artist/titleUni (their tags are rewritten); check each of them for identity duplicates as in 3. If a song with the new (artist, titleUni) already exists, ask polar `"merging song"` / `"mp3(s) found with same song, they will share the merged statistics, ok?"` showing the files; no → abort.
5. Write the tag of the edited file; failure → message `"error writing tag"`, abort.
6. Write the tags of the other affected files; on a failure offer `"retry"` / `"continue"` with the text `"this file's (i/n of the affected) tag could not be written. the database must still be updated and this song will have wrong tag data"`.
7. Update the database in one transaction: genres; track, titleFix, year, album; and if the song changed — either rename the song row (no existing target) or move this file, all other files of the old song and all its play events to the existing target song and delete the old song.
8. Publish "details changed" for the file and every other affected file.

### 9.6 Keeping memory, tag and database in sync (`ensureInSync`)

Before any editing dialog opens for a file, compare three versions: the object held by the UI (*ref*), the tag, the database row.

- all equal → continue with *ref*;
- tag = database ≠ *ref* → the UI object is stale: continue with the database version (log a warning);
- *ref* equals only one of them (tag ≠ database) → open the **conflict resolver** (§14.11) with left = `"lib"` (database), right = `"tag"`; its result is applied through `sync` and returned; cancel → the edit is abandoned;
- none equal → log error, abandon.

For several files a progress dialog `"checking integrity..."` is shown.

### 9.7 Edit genre / edit tags / edit and move / delete / move

- **Edit genre** (long-press on the genre line of the main screen): ensureInSync → genre chooser (§14.13) → `sync` each file with the new genres; on an error ask `"because of the error the title below is left unchanged. continue?"`.
- **Edit tags**: tag editor (§14.10).
- **Edit and move**: ensureInSync → genre chooser → choices `"move to folder"` listing all folders except the one all selected files are already in (names in folder colour, files shown with the new genre) → per file: block, apply genre if changed, then move.
- **Move** (file → other folder): target path = target folder path + same relative filename; create directories; if the target exists, propose inserting `+` before the extension (`"file '<path>' already exists, trying '<path+>'"`, `"ok"` / `"skip"`), repeatedly; move; update the database; publish "file replaced". On an exception offer `"retry"` / `"skip"`. [NEW] A move across storage volumes must fall back to copy + verify + delete.
- **Delete**: polar `"really?"` / `"this file will be deleted. permanently."` (plural: `"these files will be deleted. permanently."`), buttons `"do it"` / `"no!!"`, files shown → block → delete the file (missing file → message `"the file doesn't exist:"`), remove from database, publish "file replaced → none" (which removes it from the queue) → end block from track start.

### 9.8 Restructure files (D-5) [2015]

Menu entry in the folder manager, per folder: `"restructure files"`.

Naming rule — target relative path computed from the tags; `clean(x)` replaces each of `/ : * ? " \ < > |` by a space; `ext` = the file's extension in lower case; counts are numbers of files **in the whole database** with that artist / album / artist+album:

| Case | Condition (first match) | Relative path |
|---|---|---|
| a | artist+album count ≥ 4 | `clean(artist)/[clean(year) - ]clean(album)/[clean(track) - ]clean(title).ext`; with empty album: `clean(artist)/clean(title).ext` |
| b | artist count ≥ 4 | `clean(artist)/[clean(album) - [clean(track) - ]]clean(title).ext` |
| c | album count ≥ 4 | `various artists/clean(album)/clean(artist) - [clean(track) - ]clean(title).ext`; with empty album: `various artists/loose tracks/clean(artist) - clean(title).ext` |
| d | otherwise | `various artists/loose tracks/clean(artist) - [clean(album) - [clean(track) - ]]clean(title).ext` |

`track` is written with two digits; bracketed parts are omitted when the field is empty/0; `title` is the full title (§3.2).

Procedure: polar `"Do you really.."` / `"..want to restructure all (previously read in) songs? (N)\n<folder path>"` → block all → for each file of the folder: read the tag, compute the target; equal to the current path → nothing; otherwise rename (via a temporary name so that case-only changes work), creating directories; target exists → error `"Error moving"` / `"The destination file already exists:\n<path>"` and count as failed; update database and queue. After a failure ask `"Now?"` with `"continue"` / `"abort"`. Summary message `"Result"`: `"N file(s) processed"`, `"N file(s) could not be moved"` (if any), `"N file(s) moved"`; hint `"finished"`. Then polar `"Clean up.."` / `".. all the empty directories?\n<folder path>"` → recursively delete empty directories below the folder.

### 9.9 Duplicates: "treat similar songs"

Menu entry. Inside a block for the whole library; progress `"loading"`. For each song that has more than one file, unless all its files are marked as approved duplicates: open the comparer (§14.12) with the song's files. The comparer returns "continue" (approved, or resolved by deleting) or "stop" (dialog cancelled), which ends the run.

### 9.10 "Show related songs"

For one file; choices dialog `"show related songs"` showing the file; each choice gets its count and folder colours computed lazily:

| Choice text | Opens |
|---|---|
| `<artist> (n)` | picker, titles of that artist: view `songs (by artist, album)` if the artist has several albums, else `songs (by artist)` |
| `<artist> - <album> (n)` / `<album> (n)` for a compilation (only if the file has an album) | picker, titles of the album: `songs (by album)` for a compilation, else `songs (by artist, album)` |
| `<artist> - <titleUni> (n)` | the comparer with all files of this song |
| `search for <artist> (n)` | picker, titles, search preset to the artist |
| `search for <titleUni> (n)` | picker, titles, search preset to the titleUni |

All pickers opened from here use all folders, do not persist their state, and are in "for playlist" mode.

### 9.11 Putting songs into the queue (`mp3sForPlaylist`)

If no entries follow the current one: new playlist, toast `"new playlist with N song(s) created"`. Otherwise choices `"where would you like these N songs?"` / `"you still have M songs queued"` (songs listed if ≤ 30): `"new playlist"` (toast as above), `"insert after current"` (toast `"inserted N song(s)"`), `"append at the end"` (toast `"appended N song(s) to current playlist"`); cancel → nothing.

### 9.12 The "this song" menus

Used from the main screen (current song), the queue screen and the picker (selected files, or the current song if nothing is selected).

- **find**: one file → `"show related songs"`, `"search youtube"`, `"search web"`; several files → not available (enasa shows a placeholder).
  - search youtube: `ACTION_SEARCH` to the YouTube app with query `artist + " " + titleUni`; search web: `ACTION_WEB_SEARCH` with the same query.
- **edit**: `"edit tag"`/`"edit tags"`, `"edit and move"` (only if more than one folder exists), `"delete audio file"`/`"delete audio files"`.
- **share**: `"add song to a mix"` (choose a saved mix `"pick a mix to add it to"`; adds a Title selector for the file with all folders to that mix and saves; no mixes → message `"no"` / `"no mix found in storage"`), `"share enasa-link to artist"`, `"share enasa-link to album"` (only with an album; compilation → artist empty), `"share enasa-link to song"`, `"share file"`.
  Links (§3.5) are shared as plain text with subject `"enasa"` and chooser title `"share song(s) with a friend"`; for several selected files one link per distinct selector, one per line [2019]. The file is shared through a `FileProvider` content URI with its audio MIME type, chooser title `"share song with a friend"`. (In [2026] the share calls are empty stubs.)

The picker's combined button opens a first-level choice `"this song"`/`"these songs"`: `"find"`, `"edit"`, `"share"`.

---

## 10. Mixes

### 10.1 Definition

A mix consists of

- **sources**: a list of (folder-name set, list of selectors). Adding selectors with a folder set that already exists in the list appends to that entry;
- **filter factors**: eight numbers 0…1 — minimum and maximum for load date, play date, play count and esteem (defaults min 0, max 1; the UI offers steps of 0.1);
- **sorting**: `sortByLoadDate`, `sortByPlayDate`, `sortByPlayCount`, `sortByEsteem` each −1, 0 or +1, and `sortRandomly` 0, 0.2 or 0.4 (genre mixes may use 1).

Meaning of +1: load date = *new* first; play date = *recently* played first; play count = *often* played first; esteem = *high* first. −1 is the opposite.

### 10.2 Evaluation

1. **Candidates**: all files matched by the sources, with play info. A file matched by several sources must appear once [NEW] (enasa could list it twice).
2. **Ranges** over the candidates: `minLoad, maxLoad` over files with a load date (stored as min − 1, max + 1), same for play date; `minCount = min(playCount)`, `maxCount = max(playCount) + 1`; `minEsteem = min(esteem)`, `maxEsteem = max(esteem) + 1`.
3. **Filter**: absolute bound = `factor · (max − min) + min` per statistic. A file is **out** if
   `(loadDate ≠ 0 and loadDate outside [lo, hi])` or `(playDate ≠ 0 and outside)` or `playCount outside` or `esteem outside`.
   Never-played files therefore pass the date filters but are excluded as soon as the play-count or esteem minimum is raised above the lowest value.
   If no candidate has a load date (or play date), that date filter excludes nothing.
4. **Sort factors**, each in 0…1 (`span = max − min`; factor 1 when the criterion is off or span = 0):

   | Criterion | +1 | −1 |
   |---|---|---|
   | load date | `1 − (maxLoad − ld)/span`; never played → 1 | `(maxLoad − ld)/span`; never played → 0 |
   | play date | `1 − (maxPlay − pd)/span`; never played → 0 | `(maxPlay − pd)/span`; never played → 1 |
   | play count | `1 − (maxCount − pc)/span`; never played → 0 | `(maxCount − pc)/span`; never played → 1 |
   | esteem | `1 − (maxEsteem − e)/span`; esteem 0 → 1 | `(maxEsteem − e)/span`; esteem 0 → 0 |

   Random factor: `1 − r + rnd·r` with `r = sortRandomly` and `rnd` uniform in [0,1); drawn once per file and re-drawn only when the random setting changes (so the list does not reshuffle on every other change).
   **Ranking** = product of the five factors.
5. **Order**: files that pass the filter first, by ranking descending; ties by artist (case-insensitive), album, track, titleUni, titleFix.
6. **Result**: the first **84** files that pass the filter.

The preview list in the mix editor shows, in place of the path line, the ranking: `"<ranking %> (<ld> ⋅ <pd> ⋅ <pc> ⋅ <esteem> ⋅ <rnd>)"` with each factor as a rounded percentage.

### 10.3 Named mixes

Stored by name (table `Mixes`). Operations: save (overwrite confirmation), load, rename, delete, export/import (§15.3). [2026-c] `"wipe mixes"` (delete all, with confirmation) in the mix manager menu.
Reserved names: **`lullaby`** and **`alarm`** are played by bedtime (§11). If they do not exist, ainasa offers to create them [NEW] with the [2016] defaults:

- `lullaby`: primary folder, genres `ambient, dreaming, klassik, blues, easy listening, unto di haut, melancholisch`; sorting load date +1, play date −1, random 0.4 (the [2016] default was the command list "+new, −recently, 6 × rnd" of the old ranking scheme; this is its closest equivalent).
- `alarm`: primary folder, genres `allegro, alternative, geil, hit me, groove, rock, hard rock, alternative rock, southern rock, misc joy, pop, punk`; same sorting.

(Genres that do not exist in the library are simply left out.)

### 10.4 Genre mixes

Predefined rankings (sorting only), applied to genres picked on the spot (§14.3, genre-mix button):

| Name | loadDate | playDate | playCount | esteem | random |
|---|---|---|---|---|---|
| `best` | 0 | −1 | +1 | +1 | 0 |
| `new` | +1 | −1 | 0 | 0 | 0 |
| `new & hot` | +1 | −1 | +1 | +1 | 0 |
| `neglected hits` | 0 | −1 | −1 | +1 | 0 |
| `-often` | 0 | −1 | −1 | 0 | 0 |
| `-recently` | 0 | −1 | 0 | 0 | 0 |
| `rnd` | 0 | 0 | 0 | 0 | 1 |

enasa re-creates these seven on every press of the button; ainasa seeds them once and keeps them in table `GenreMixes` (editable later if desired).

### 10.5 Serialised form

`Mixes.Json` / export entries use this structure (compatible with enasa's export, §15.3):

```json
{ "name": "…",
  "foldersMp3KongsList": [ { "foldernames": ["library"],
                             "mp3Kongs": [ {"artist":null,"album":null,"titleUni":null,"titleFix":null,"genre":"rock"} ] } ],
  "filterFactors": {"minLoadDate":0.0,"maxLoadDate":1.0,"minPlayDate":0.0,"maxPlayDate":1.0,
                    "minPlayCount":0.0,"maxPlayCount":1.0,"minEsteem":0.0,"maxEsteem":1.0},
  "sorting": {"sortByLoadDate":1,"sortByPlayDate":-1,"sortByPlayCount":0,"sortByEsteem":0,"sortRandomly":0.4} }
```

Mixes refer to folders by name and to content by text, so they survive re-imports of the library; a mix whose folders or selectors match nothing is simply empty.

### 10.6 Album mixes [2026-12-15, owner: "I want to listen to albums more"]

The album button (§14.3, §14.21) chooses **one** album and plays it from the first track to the last. It works on **full albums** only: groups of the albums list (§5.4, with its compilation detection) that have a name and pass the full-album heuristic; loose songs and nameless albums are left out. The folders are the primary folder unless chosen otherwise (setting `AlbumFolders`).

**Album figures**, made from the play events of its songs (a song with several files in the album counts once; a *play* is an event of at least the play-event limit):

| Figure | Meaning |
|---|---|
| songs | distinct songs; duration = sum of their durations |
| heard | songs with at least one play |
| load date | the first event of any of its songs ("first heard"); none = never played |
| play date | the last play of any of its songs |
| plays per song | the **median** of its songs' plays, never-played songs included: how often its typical song was heard, whatever its length; one song played a lot does not lift it [owner 2026-12-15] |
| esteem | the **median** of its songs' esteems (§3.6), of the songs with events: a song heard very often does not decide it [owner 2026-12-15] |
| runs | [owner 2026-12-17] in the stream of **all** play events (oldest first): the album's songs one after the other, less than 30 min apart, with at most **one** other song inside (a second one ends the run); kept with 3+ different songs and only when **roughly in track order**: the longest non-decreasing sequence of their track numbers is at least 80 % of the run (skipping and jumping ahead are fine, a repeat too, shuffling is not). A song on two albums (album and compilation) runs on both. |
| album listens | runs with at least 60 % of its songs (at least 3): it was listened to *as an album*. A shuffled album or one interleaved with other songs does not count. |
| genres | share of its files per genre; the main genres are the three most common |

**Ranking** ("albums can be sorted like the songs of a mix"): the sorting of §10.1/§10.2 applied to the album figures — load date = first heard, play date = last played, play count = plays per song, esteem; never-played albums get the special values of the table in §10.2; random as there (one random number per album while the screen is open). Ranges: min − 1 / max + 1 for the dates, `max + 1` for plays per song and esteem, as for songs. Ties: artist, year, album. No filter sliders. The rankings of the genre mixes (§10.4) are offered as presets. A **genre** choice keeps the albums of which at least a third of the files have one of the chosen genres.

**Proposals**, in this order, three albums each (an album appears only once; the album of the current song never); a group without candidates is left out.

| Group | Candidates | Reason shown |
|---|---|---|
| `unfinished` | the album's last run (in track order) ended 1 h … 10 days ago, with less than 75 % of its songs | `started 2 days ago, 6 of 11 songs still to hear` |
| `genres of the last hours` (`… of the current song` without recent events) | genre vector of the events ≥ 50 % of the last 3 h (each song's first file) plus the current song (weight 2); albums by cosine similarity of their genre shares, at least 0.5 | `fits 87%: [a] [b] [c]`; the header names the three strongest genres |
| `for a <weekday> <part of day>` | parts: early morning 5–8, morning 8–12, midday 12–14, afternoon 14–18, evening 18–22, late evening 22–24, night 0–5, on weekdays or weekends like now. Albums with 6+ plays of which at least 3 fell into that window and at least 1.5 × the share of all music; by lift × ln(1 + plays in window) | `41% of its plays on weekday evenings, all music 12%` |
| `for <early/mid/late> <month>`, note `in other years` | plays of earlier years within ±14 days of today's day of the year (and older than 60 days): at least 2 different years, or 4+ plays at 2 × the usual share; lift ≥ 1.2; by years × lift | `played around this time in 2017, 2019, 2023` |
| `half discovered` (note `the album behind a favourite`) | its most played song has 5+ plays, at most half of its songs heard | `you know “Title” (23x), 8 of 12 songs never heard` |
| `forgotten favourites` | plays per song at least the 75th percentile of played albums and at least 1.5, not played for 180 days | `3.4 plays a song, last heard 2 years ago` |
| `anniversaries` | first heard within ±7 days of this day 1+ years ago; or released (one distinct year) a multiple of 5 years ago, at least 10 | `first heard 6 years ago this week` / `released 2001, 25 years ago` |
| `on the rise` | 4+ plays in the last 30 days, at least twice the monthly average before plus 2 | `7 plays in the last 30 days, 1.2 a month before` |
| `more of <artist>` | the current song's artist's other albums, by esteem | `as an album last 3 months ago` / `never listened to as an album` |
| `your classics` | plays per song ≥ 1, at least 60 % heard, not played for 30 days; by esteem × plays per song × heard share | `88% esteem, 4.1 plays a song, last 3 months ago` |
| `never played` (note `N albums`) | albums without events, shuffled anew every day | `12 songs, 47 min, never played` |

---

## 11. Bedtime (enasa: StateManaga + Sleepa)

### 11.1 States

`normal` → `lullaby` → `sleeping` → `alarm` → `normal`, with shortcuts. The state is published as a flag and shown by icons on the widget (§13.3) and the main screen [NEW].

### 11.2 Starting bedtime

From the bedtime screen (§14.16) with: lullaby duration (or none), sleep duration / wake time (or none), Bluetooth device (or none), fade-in duration.

1. If an alarm is wanted: persist the chosen Bluetooth device and fade duration; remember the **remaining queue** (current entry … end, with origins) for the morning; schedule the alarm (`AlarmManager.setAlarmClock`, so the system shows the next alarm; its "show" intent opens ainasa) at now + sleep duration.
2. Lullaby duration > 0 → state `lullaby`; else → state `sleeping`.
3. Write a sleep-log entry (§11.9).

A progress dialog `"good night"` is shown while this runs; then the bedtime screen closes.

### 11.3 Lullaby

Entering `lullaby` (not from `alarm`):

- If a Bluetooth device is configured for bedtime: make sure Bluetooth is on and connect it (4 attempts; progress texts `"enabling bluetooth"`, `"connecting <name>"`). [2026-c] If it cannot be connected, cancel the lullaby (`"cannot connect, cancelling lullaby!"`) — ainasa asks instead: `"<name> not connected. play on the phone speaker?"` yes/no [NEW].
- Load mix `lullaby` → `newPlaylist(files, "mix: lullaby")` and play. Tracking off.
- Fade the player volume to *Lullaby attenuation* (default 20) within 4 s.
- If *Bedtime phone volume* is on: set the system media volume to *Lullaby phone volume*.
- When coming from `normal`: after 4 s say `"good night"`.

While in `lullaby`:

- `lullabyEnd = now + lullabyDuration`. It is pushed out again to `now + lullabyDuration` ("prolong") whenever the user shows they are awake: a manual next or previous, or any change of the system media volume.
- At every track start: if `now > lullabyEnd` → state `sleeping`. (The lullaby thus always ends between two songs.)
- Manual pause → state `sleeping`.

### 11.4 Sleeping

Entering `sleeping` (not from `alarm`): player volume to minimum, pause; if coming from `lullaby`: switch Bluetooth off (§12.6); system volume to 10 % if *Bedtime phone volume* is on. Sleep-log: `AsleepAt`.

A **play** command while sleeping (media button, widget, notification) means the user is awake: between 06:00 and 13:59 → state `alarm`; otherwise → `lullaby` again.

### 11.5 Alarm

Triggered by the scheduled alarm (or by "play" while sleeping in the morning). The alarm receiver must start the playback service as a foreground service and hold a wake lock until audio is playing. If the service cannot start, fall back to 10 error beeps 2 s apart [2019].

Entering `alarm`:

- player volume 10; cancel the scheduled alarm;
- switch Bluetooth on and connect the bedtime device (5 attempts); on failure continue on the phone speaker;
- load mix `alarm` → `newPlaylist(files, "mix: alarm")` and play (if the mix does not exist or is empty: play the current queue);
- fade the player volume to 100 over the fade-in duration (default 8 min);
- system media volume to *Alarm phone volume* if *Bedtime phone volume* is on. Tracking stays off.

While in `alarm`:

- **pause** (any source) = dismiss → state `normal`;
- **previous** = snooze: fade to 10 within 2 s, [NEW] stay there for a snooze time (setting, default 5 min; enasa waited only 5 s, which makes the function pointless), then fade to 100 over the fade-in duration again;
- next = next song.

### 11.6 Back to normal; airplane-mode trigger (D-6)

Entering `normal`: stop any fade; say `"good morning"` (from sleeping/alarm) or `"lullaby cancelled"` (from lullaby); cancel the scheduled alarm; tracking on; restore the remembered queue **paused** (`newPlaylist(saved, origins, dontPlay)`), keeping origins; if a bedtime Bluetooth device is configured: Bluetooth on and connect it (2 attempts); fade the player volume to 100 within 4 s; restore the system volume from before bedtime if *Bedtime phone volume* is on. Sleep-log: `AwakeAt`, `EndReason`.

Manual abort: menu `"start/stop bedtime"` (§14.4) while not in `normal` asks polar `"abort bedtime?"` with the message `"<h:mm> to sleep"` (lullaby time remaining) and, if an alarm is set, a second line `"alarm at <H:MM>"`.

**Airplane mode as trigger:**

- Airplane mode switched **on** while in `normal`: pause playback and open the bedtime screen. Because Android does not let background apps open screens freely, ainasa posts a high-priority notification `"bedtime?"` with a full-screen intent to the bedtime screen (which opens it directly when the phone is locked or the permission allows) — tapping the notification opens it otherwise. If ainasa is in the foreground the screen opens directly. [2026-12-03] ainasa never shows over the lock screen; the only exception is the bedtime screen opened by this full-screen intent, and only until it leaves the screen. The notification disappears when airplane mode is switched off again or bedtime starts.
- Airplane mode switched **off** while in `lullaby`, `sleeping` or `alarm`: → state `normal` (EndReason `airplane-off`).
- Starting bedtime from the menu does not require airplane mode ([2026] refused with `"no! you forgot to turn on airplane mode"`); [NEW] if airplane mode is off, the bedtime screen shows the hint `"airplane mode is off"` with a button opening the airplane-mode settings.
- When airplane mode is switched on, Bluetooth must stay usable for bedtime: if a bedtime device is configured and Bluetooth went off, switch it on again after 5 s [2026] (subject to §12.6).

### 11.7 Bedtime phone volume

Only when *Bedtime phone volume* is on:

- When bedtime starts, the current system media volume is remembered (persisted with the bedtime state).
- On every bedtime state change, and on A2DP connect/disconnect while not in `normal`, the volume is set: `lullaby` → *Lullaby phone volume*; `alarm` → *Alarm phone volume*; `sleeping` → 10 %; back to `normal` → the remembered volume.
- Setting the system volume is done as a ramp, one index step per 100 ms.

Always: system volume 0 while playing → pause.

ainasa does not remember volumes per output (enasa did): Android keeps the media volume per output itself (phone speaker, wired, Bluetooth; with absolute volume per Bluetooth device).

### 11.8 Persistence

Bedtime state, lullaby end/duration, alarm time, saved queue and the running sleep-log id are persisted. After a process restart: in `lullaby`/`alarm` playback is not resumed automatically, but the state, the scheduled alarm and "pause = dismiss" keep working; after a reboot the alarm is re-armed.

### 11.9 Sleep statistics log (D-7) [desktop]

One `SleepLog` row per night (§5.1). A screen "sleep statistics" (menu §14.4) lists newest first: `date  asleep  awake  duration`, e.g. `10.11.2006  05:12  10:30  05:17` — date = date of falling asleep (`AsleepAt`, or `BedtimeStart` if the lullaby was skipped), `asleep` = `AsleepAt`, `awake` = `AwakeAt`, duration = difference as `hh:mm`. Nights without `AwakeAt` (aborted before sleeping) are shown without duration. A menu entry exports the list as a text file `yyyy-MM-dd_HH.mm_sleepstatistics.txt` into the backup folder, one line per night in exactly that tab-separated form, and can import the same form (the desktop file starts with a line `Am 09.11.2006: von 02:21   bis 07:30,    also …` which must be tolerated and skipped or parsed).

---

## 12. Bluetooth

### 12.1 Configured devices

The user registers paired audio devices (table `BtDevices`). Per device:

| Field | Meaning |
|---|---|
| `name` | display name, editable (initially the Bluetooth name) |
| `address` | MAC address (identity) |
| `autoPlayOnConnect` | start playing when this device's A2DP connects (§12.3) |
| `autoconnectOnPlay` [2026-c] | connect this device when playback starts and no A2DP device is active (§12.4) |
| `addressToConnectAfterDisconnect` | another configured device to connect when this one disconnects (§12.5) |
| `icon` [NEW] | `none`, `speaker`, `headphones` — which status icon the main screen shows while this device is the A2DP output. Replaces the two MAC addresses hard-coded in [2026] (speaker, headphones). |
| `useForEspHomeConnection` | reserved for D-4; imported and exported, no function now |

Export/import: §15.4.

### 12.2 Current output

"Current A2DP device" = the connected A2DP sink (`BluetoothA2dp.getConnectedDevices()`; enasa used the hidden `isA2dpPlaying` and a scan over configured devices). Used for the status icons.

### 12.3 Reactions to connection events (state `normal` only, unless noted)

- **A2DP connected:** in a bedtime state set the bedtime phone volume again (§11.7). If the device is configured with `autoPlayOnConnect` and no other app is playing music → `play()`. Update status icons.
- **A2DP disconnected:** in a bedtime state set the bedtime phone volume again (§11.7). [2026-c] Pause playback. [2026-c] If the device has `addressToConnectAfterDisconnect`, try to connect that device. Update status icons.
- **Headset (HFP) profile connected** for a configured device while A2DP is connected to a *different* device: connect A2DP to the newly connected device (2 attempts) — so that switching on the headphones takes over from the speaker.
- **Bluetooth adapter on/off:** published as flag.

### 12.4 Auto-connect on play [2026-c]

1.5 s after playback starts in state `normal`: if no A2DP device is connected, try to connect the first configured, paired device with `autoconnectOnPlay`.

### 12.5 Connect / disconnect / adapter control

Needed for bedtime (connect the bedtime device, switch Bluetooth off after the lullaby, on for the alarm), for §12.3/12.4 and for D-4 later. Required behaviour of the helper:

- `enableBluetooth()` / `disableBluetooth()`: wait until the adapter has reached the state (timeout 30 s); after enabling wait until no paired device has been connecting/disconnecting for 8 s (max 60 s) before continuing.
- `connect(device, attempts)`: already connected → success. Otherwise request the A2DP connection and wait up to 30 s for *connected*; retry after 1 s up to `attempts` times. Toast `"connecting <name>"`.
- `disconnect(device)`: analogous, toast `"disconnecting <name>"`.
- List paired devices; list paired devices not yet configured (for "add bluetooth device").

### 12.6 Platform restrictions — must be verified on the owner's phone before implementation

enasa relies on functions that Android has progressively closed:

- `BluetoothAdapter.enable()/disable()` are documented to work only for apps **targeting API ≤ 32**.
- `BluetoothA2dp.connect()/disconnect()` are non-SDK methods called by reflection in enasa; on recent Android versions they are protected by a privileged permission.

Therefore:

1. Build a small test (or use enasa 2026 itself) on the target phone and record which of *enable, disable, connect, disconnect* still work with target SDK 31/32.
2. If they work: implement as in 12.5 and keep `targetSdk` ≤ 32.
3. For every function that does not work, the helper must degrade gracefully instead of failing silently: show a notification/dialog `"please switch bluetooth on|off"` / `"please connect <name>"` that opens the Bluetooth settings panel, wait for the expected state with the timeouts above, and continue the bedtime transition regardless on timeout. Switching Bluetooth off after the lullaby is then skipped (logged).

The bedtime logic of §11 must be written against the helper interface only.

---

## 13. System integration

### 13.1 Playback service and media session

`PlaybackService : MediaSessionService` is started when the app, the widget, a media button or the alarm first needs it, and after boot, and then **stays a foreground service permanently, also while paused** — exactly like enasa's Preserva (ongoing notification, §13.2). This is required so that the reactions that must work while nothing is playing keep working: auto-play on Bluetooth connect, the airplane-mode trigger, call handling, volume-key gestures, the alarm. It must therefore not adopt Media3's default of leaving the foreground when paused. Implementation: foreground types `mediaPlayback|specialUse` (special use alone where media playback may not be started, e.g. from boot); the notification is re-posted at once if the user swipes it away; removing the task does not stop the service; the app asks once for the battery-optimisation exemption. [2026-11-18] No greeting (enasa said "hello enassa" when the service started; removed by the owner). Media session:

- Metadata: artist, title (full title), album, track number, year, genre, duration. Empty queue: artist `"enasa"` → `"ainasa"`, title `"playlist empty"`.
- Playback state: playing/paused, position (unknown while not in state `normal`), speed 1; actions previous, play/pause, next, seek.
- Commands map to §7.3 (so bedtime semantics apply to every controller: headset buttons, lock screen, Bluetooth AVRCP, Android Auto, assistants). `stop` = pause.
- [2026-11-19] Every controller gets all player commands. Media3's default gives controllers it cannot verify as trusted (other apps; with targetSdk 30+ it cannot even see their package without a `<queries>` entry) read access only and silently drops their commands: the Pebble app showed the song, but its buttons did nothing. The log names the controlling app: `next (media session: <package>)`.
- Media buttons: PLAY_PAUSE, PLAY, PAUSE, NEXT, PREVIOUS, HEADSETHOOK (= play/pause) on key-down, repeat count 0.
- The session activity is the main screen.

### 13.2 Notification (D-2)

Standard Media3 media notification on a low-importance channel (superseded 2026-11-17, see below) `"ainasa playback"` (enasa: id `MEDIA_PLAYBACK_CHANNEL`, name `"enasa playback"`, description `"Media Playback Controls"`): small icon = monochrome app icon; title = `trackTitle`, text = artist (enasa 2026 shows the placeholders "Song Title"/"Artist Name" — defect); actions previous / play-pause / next, all three in the compact view; public on the lock screen; silent; tap opens the main screen.

[2026-11-17] (replaces the media notification above and the 2026-11-16 rule) The stock media notification cannot show custom content (from Android 13 the system draws the player from the media session alone: title, artist, artwork, buttons), so ainasa **never posts a media notification** and Android shows no stock player (shade, quick settings, lock screen). The one notification, playing or paused, uses the **widget's layout** (§13.3): expanded = the large widget, collapsed = the small widget (genre, artist, title; play/pause, next), with the widget's buttons instead of notification actions. Differences to the widget: **no logo** (Android 12+ always draws the app icon beside a custom notification, some phones large; it cannot be removed), **all text 14 sp** (the collapsed form has about 52 dp for its three lines), button icons 10 % smaller (collapsed 32 dp, expanded 40 dp). It is a **colorized foreground-service notification** in the colours of the `notification` preset (§14.1a), which Android puts in its own section **at the top of the shade** (above alerting and silent notifications; as the top entry it is shown expanded) and never hides; public on the lock screen, where its buttons work without unlocking. Its channel `"ainasa playback"` has **default importance** without sound, vibration or badge (Android hides low-importance, "silent" notifications on the lock screen by default); it replaces the low-importance channel, which is deleted. [2026-12-09] (owner: highest priority) The channel has **high importance** (new id; the default-importance channel is deleted) and the notification priority MAX, so it ranks above all other notifications, also on phones that do not give foreground-service notifications their own top section; it is posted silently, so it never pops up as a heads-up. The media session stays: headset, Bluetooth, car and watch controls use it.

### 13.3 Home-screen widget (D-2) [2019] / [2026-c]

One widget, resizable; minimum 4×1 cells (enasa: 294×72 dp). Tapping the texts opens the main screen. Content mirrors enasa's custom notification layouts:

- **Small (one cell high):** line 1 genre (`"[genres]"` or `"<no genre>"`), line 2 artist, line 3 `trackTitle` bold in the **folder colour**; at the right status icons (20 dp): *tracker off* (shown only when tracking is disabled), *bedtime* (lullaby or sleeping), *waketime* (alarm); buttons play/pause and next (48 dp).
- **Large (two or more cells high):** additionally `yearAlbum`; right-aligned duration, `"l'd <rel>"`, `"p'd <rel>"`, `"Nx  E%"` (`"never played"` when there are no events); a button row previous / play-pause / next.
- No song: artist `"no song"`, other fields empty. App not running: the widget shows the last known song; its buttons start the service ([2019]: "enasa started by request").

Implemented with Glance or RemoteViews; updated on every play-state, queue-position, details, tracker and bedtime change.

[2026-11-17] (replaces the 2026-11-16 day/night colours) The widget has a rounded background **without border** in the highlight colour of the `widget` preset (§14.1a; default `dark`: grey `#262626`), text and icons in its text colour, the title in the folder colour (lightened on a dark background, §14.1). The **enasa logo** (monochrome) stands left of the genre. Text and buttons are **25 % bigger** than enasa's (text 19 sp, small text 16 sp, buttons 60 dp, status icons 25 dp); the large layout is used from 150 dp height. Long texts first shrink to 85 % and are then cut in the middle (as §14.1); widget and notification lines have a fixed height so the size does not stick after a shrink.

[2026-11-17] **Player not running:** the widget shows the big logo and `tap to start ainasa`; a tap opens the app (which starts the player). It is shown when the system asks for an update while no player is running (e.g. after boot or when the widget is placed) and when the player service is stopped; it is also the widget's initial layout. When ainasa is force-stopped (by the user or by the phone's battery management) Android tells the app nothing and cancels all of its widget taps, so the widget keeps showing what it showed and does not react until ainasa is started from the launcher; only exempting ainasa from battery optimisation/auto-stop prevents that.

### 13.4 Phone state

§7.5. A dynamic receiver for `PHONE_STATE` is registered while the service lives.

### 13.5 Volume-key gestures (setting, default on)

Observed through media-volume changes (works with the screen off while ainasa is the active media session):

- volume **down** within 1.5 s after an **up** → `playPause()`
- volume **up** within 1.5 s after a **down** → `next()`
- two changes in the same direction within 0.5 s (key held or pressed repeatedly) cancel the gesture.

The two presses cancel each other out, so the volume ends where it started.

### 13.6 Intents

- Launcher.
- `VIEW http://mp3kong.enasa/…` (and `mp3kong.ainasa`): decode the selector and open the picker "for playlist" with all folders, not persisting state, in the view: Artist → `songs (by artist, album)` if the artist has several albums else `songs (by artist)`; Album → `songs (by album)` if artist empty else `songs (by artist, album)`; Title/Song → `songs (by artist, album)`; Genre → `songs (by genre)`.
- `VIEW` / `SEND` / `SEND_MULTIPLE` with `audio/*`: enasa only displays the received URI (import was never finished). ainasa [NEW]: if the file lies inside a library folder and is in the database → put it into the queue via §9.11; if it lies inside a library folder but is not in the database → run the insert check, then queue it; otherwise ask `"copy to which folder?"` (folder choices, default the folder named `inbox`), copy the file there, insert-check it and queue it.

### 13.7 Text-to-speech (enasa: Speaka) [2019] / [2026-c]

Android `TextToSpeech`, language English (UK). [2026-11-18] No greeting when the playback service starts (enasa: "hello enassa", said by Preserva; the UK voice could not say "ainasa" (ˈeːnaˌzaː) right, so the owner removed it). Each utterance is preceded by 250 ms of silence with queue-flush (so the beginning is not cut off), spoken on the music stream at volume `max(0.2, playerVolume/100)`. If TTS is unavailable, hints are logged only.
Utterances: the four queue hints (§7.8), `"good night"`, `"good morning"`, `"lullaby cancelled"`, `"finished"` (after long operations: restructure, import, export) [2015/2019]. Disabled entirely by the *Audio hints* setting.

### 13.8 Logging

Log levels info / warning / severe. Every entry goes to Logcat (tag `ainasa`) and to a daily text file
`<backup folder>/enasalog/yyyy-MM/yyyy-MM-dd_enasa_log.txt` (folder name kept; if no backup folder is set: app-private files directory [NEW]), lines `HH:mm:ss info: <msg>`, `HH:mm:ss !warning!: <msg>`, `HH:mm:ss !!!!!severe!!!!!: <msg>`.
Warnings and severe errors additionally show a toast and, in state `normal`, the error beep. Info entries may request a toast.
Logged at least: app start (enasa writes a banner of asterisks), every transport command with its source, bedtime state transitions (`"----------------------  state transition: a -> b  ----------------------"`), tracker decisions with the rule applied (`"new playevent: N%"`, `"skip: N%"`, `"skip withdrawn"`, `"set aside: N%"`, `"dropped: N%"`, `"not tracking"`, `"below sonar"`), Bluetooth events, scan results, uncaught exceptions [NEW].
Log files are written through a single background writer (enasa opened the file for every line). Files older than 12 months may be deleted [NEW].

---

## 14. User interface

### 14.1 General style (D-10)

- Light theme as enasa: white background; all text and button labels in medium grey `#848484`, light sans-serif; buttons are flat text or icon buttons with a 1-px border `#DADADA` (2-dp border while pressed), no elevation, no caps; check boxes tinted grey; separators 1 px `#DADADA`. No app bar, no title.
- [NEW] Dark theme following the system: background near-black, text light grey, borders dark grey; folder colours are user data and are shown unchanged (the user picks colours that work for them; very dark colours on dark background must be lightened for legibility by blending with the text colour).
- Icons: reuse enasa's PNG set from `original/enasa latest 2026.zip` → `enasa2/Resources/mipmap-*` (or redraw as vectors with the same meaning): `prev, play, pause, next, rew, fforw, find, edit, share, find_edit_share, genre, artist, title, album, track, year, playlist, bin, x, reset, plus, minus, up, down, updown, dice, arrow_right, trackaon, trackaoff, lullaby, alarm, enasa (app icon), enasa_mono_white (notification icon)`, Bluetooth status icons (`speaker`, `headphones`, `bluetooth transfer`, `home`).
- Long single-line texts that do not fit first **shrink** (down to 85 % of their size) and are then **cut in the middle** with `…`, so that start and end stay visible (`Bohemian Rhap…mastered)`). [2026-11-16, replaces enasa's ping-pong marquee, which was too restless.] The full text is where the item is edited (tag editor) or shown in full (main screen lines 1–4 wrap, §14.3).
- Columns of text in one row always keep a gap (at least 6 dp) between them.
- **Colour coding:** a text that stands for files from one folder is drawn in that folder's colour. A text that stands for files from several folders (an artist with songs in `library` and `inbox`) is drawn with its characters cycling through those folders' colours (random start colour and direction per row).
- Toasts are used for short confirmations (texts given where they occur).
- All lists remember their scroll position where stated.

[2026-11-17] The colours above are the built-in presets `light` and `dark` (§14.1a). The dark theme uses **five greys**: background `#000000` (also the window background at start), text `#B4B4B4`, lines `#3A3A3A`, headers `#1A1A1A`, highlight `#262626` (current row, and the widget and notification background). **Icons are drawn in the text colour** (the PNGs are grey `#848484`/`#757575`; they are tinted); the logo keeps its own look in widget and notification (white); [2026-11-18] in the app it is the **outline version** of the logo (`genre`: only enasa's light outline and details, the body transparent, as enasa looks in dark mode), tinted in the text colour like the other icons. Charts in the statistics derive their faint lines and heat-map shades from the text, line and warning colours (transparency).

### 14.1a Colour settings [2026-11-17, owner]

A page of the preferences (`Colours`). All colours of the GUI, the widget and the notification come from **colour presets**. A preset has a name (unique, not case-sensitive) and six colours, its **roles**: `background`, `text and icons`, `lines and borders`, `headers`, `highlight, widget, notification` (highlighted row; background of widget and notification), `warnings`. Folder colours stay user data of the folders; on a dark background (relative luminance of the background < 0.18) dark folder colours are lightened as in §14.1.

- **Uses** (top of the page): `day` — while the phone is in light mode (default `light`); `night` — while it is in dark mode (default `dark`); `widget` — always (default `dark`); `notification` — always (default: the widget's preset) [2026-11-18: widget and notification are chosen separately]. Tapping one offers the presets. Changes apply at once (app, system bar icons, widget, notification).
- **Presets** (below): each row shows the name, where it is used, and six swatches. Built in: `light`, `dark`, `sepia`, `night red`, `midnight blue`, `forest`, `high contrast`. All of them can be changed, renamed and deleted like the user's own; `add preset` copies the preset in use (asks for a name); `restore built-in presets` (with confirmation) puts the built-in ones back in their original colours and re-adds deleted ones, the user's own presets stay.
- **Preset page** (tap a preset): a small mock-up in the preset's colours (header, texts, a title in a folder colour, highlighted row, a warning), then one row per role (swatch, name, hex); buttons `rename`, `copy`, `delete` (confirmation; the last preset cannot be deleted; uses that pointed at it fall back to their defaults), `close`. Renaming moves the uses along.
- **Colour editor** (tap a role): old and new colour side by side, the hex value (tap to type it, e.g. `#B4B4B4` or `#bbb`), sliders for hue (0–360°), saturation and lightness (0–100 %); `cancel` / `ok`.

### 14.2 Dialog primitives

One generic dialog, anchored at the **bottom** of the screen, 94 % of the screen width, fading in/out, with these optional parts from top to bottom: header (20 sp); progress bar; message (scrollable); list of song rows (§14.5; at most 100 shown; scrollable, 200 dp high when choices are also present and more than one song is listed); choices (one left-aligned button per choice, scrollable); text input (hint `"type here"`) with `"ok"`; a single `"ok"` button.

| Primitive | Behaviour |
|---|---|
| `showMessage(header, message, songs?)` | `"ok"` button; back also closes. |
| `showPolar(header, message, yes="yes", no="no", songs?)` → Boolean | two choice buttons; not cancellable; returns true for the first. |
| `showChoices(header, message, choices, textInputDefault?, allowCancel=true, songs?)` → String? | choice buttons; a choice may carry colours (§14.1) and a lazily computed suffix such as `"(12)"` — the dialog appears immediately, shows an indeterminate progress bar and fills in the suffixes as they are computed. With `textInputDefault` a text field is offered in addition (free entry). Cancel (back/outside) → null. |
| `showTextInput(header, message, default, songs?)` → String? | trimmed text; cancel → null. |
| `showProgress(header, message)` → handle | non-blocking; `setProgress(n, max, message?, song?)` shows a determinate bar with `"n/max"` (or indeterminate when both are 0), can update the message and show the song being processed; updates are throttled to one per 0.3 s unless the message or song changes; `close()`. Not cancellable by back; [NEW] may show a `"cancel"` button when the workflow supports cancellation. |

Other dialogs (picker, mix editor, tag editor, genre chooser, comparer, conflict resolver, play-event editor, stats, import review) are full-screen or 94-%-width dialogs as stated.

### 14.3 Main screen

Top to bottom:

1. `[genre icon] [genres]` — 22 sp; `"<no genre>"` when empty. **Long press → edit genre** (§9.7).
2. `[artist icon] artist` — 22 sp. [2026-c] long press → edit and move.
3. `[title icon] NN.  title` — 22 sp bold, in the folder colour. [2026-c] long press → edit and move.
4. `[album icon] YYYY  album` — 22 sp. [2026-c] long press → edit and move.
   ([2026-c] had the path `folder:/relative/path` below, small; not shown, as in the active [2026] layout — the path is on the queue screen and in the tag editor.)
   [2026-11-16] Lines 1–4 wrap to a second line instead of being cut, so the current song is always shown completely (shrinking first as §14.1).
5. Centred block: three right-aligned lines 17 sp — `ldStr`, `pdStr`, `pcStr` (§3.2) — tapping it opens the **play-event editor** for the current song; next to it the **tracker toggle** (80 dp wide icon button: `trackaon` / `trackaoff`).
6. Row of three equal icon buttons: previous, play/pause (icon reflects state), next.
7. Row: elapsed time `m:ss` left, remaining time `-m:ss` right (18 sp).
8. Seek bar, full width, maximum = duration in seconds; dragging seeks continuously; disabled without a song.
9. Row of icon buttons (48 dp): **find** (§9.12 find), **edit** (§9.12 edit; long press → edit and move), **share** (§9.12 share), centred in the room the next two leave; at the right **genre mix** (below) and [2026-12-15] **album** (album icon; §14.21).
10. Status icon row (each shown only while true): [NEW] bedtime state icon (lullaby/sleeping → `lullaby`, alarm → `alarm`); speaker connected; headphones connected (per `icon` of the connected device, §12.1); (reserved for D-4: at home, remote link).
11. Origin of the current entry (17 sp).
12. `"N songs left, next:"` or `"no song to come"`; below it the next entry as `artist - NN.  title` (single line); at the right the **queue button** (opens §14.6).
13. Bottom bar, five equal text buttons: `"mix"` | `"artists"` | `"albums"` | `"songs"` | `"menu"`.
    - `mix`: tap → mix editor (§14.7); **long press** → choices `"pick a mix"` of saved mixes → progress `"load mix"` showing `"mix: <name>\nsongs: N"` → `newPlaylist(result, "mix: <name>")`, toast `"new playlist with N song(s) created"`; no mixes → message `"no"` / `"no mix found in storage"`.
    - `artists` / `albums` / `songs`: picker (§14.5) "for playlist" in the last used view of that kind, with the persisted folder filter, search and scroll position.
    - `menu`: §14.4.

Without a current song all fields are empty and the buttons that need a song show the message `"error"` / `"currently there is no mp3 playing or loaded!!!"`.
The position display advances by a local 1-s ticker while playing and is re-synchronised on every play-state event.
On start the app plays the info beep [2026] (suppressed with audio hints off). [2026-11-18] Removed by the owner: no beep when the app opens.

**Genre mix button:** opens the picker in genres view restricted to the primary folder, in "selector" mode, not persisting state → nothing chosen: end. Then choices `"ranking"` with the genre-mix names (§10.4) → evaluate a mix with that sorting over the chosen genres → `newPlaylist(result, "<ranking>: [genreA], [genreB]")`, progress dialog `"load genre mix"` showing `"genre mix: … : <ranking>\nsongs: N"`, toast `"new playlist with N song(s) created"`.

### 14.3a Short windows [2026-12-05, owner]

The main screen must work in any reasonable window, down to the Galaxy Z Flip's cover screen (about 360 × 330 dp usable) and split screen, as one page without a special mode. It takes the first of these steps that fits (each keeps the ones before; everything comes back as soon as there is room):

1. the layout above with its fixed gaps;
2. the gaps shrink with the space left;
3. lines 1–4 one line each (shrinking first, then cut in the middle, as §14.1);
4. elapsed and remaining time left and right of the seek bar, in one row;
5. the statistics as **one line** `"loaded <span>, played <span>, Nx E%"` (§3.2 spans without "ago"; `"never played"`) in a full-width bordered box, tap → play-event editor, beside a small tracker button (56 dp wide); the status icons (item 10) move to the left of that box;
6. no origin line (item 11);
7. no next song's title (item 12): `"N\nleft"` (13 sp) and the queue button join the row of find/edit/share/genre mix/album; the buttons share the width (at most 56 dp each), so the row fits 360 dp.

If even step 7 does not fit, it is scaled down uniformly to fit, at most to 70 %; below that it scrolls.

### 14.4 Menu

Choices dialog `"menu"`:

| Entry | Action |
|---|---|
| `"preferences"` | §14.17 |
| `"manage folders"` | §14.8 |
| `"manage mixes"` | §14.9 |
| `"manage bluetooth devices"` | §14.18 |
| `"start/stop bedtime"` [2026-c], with lazy suffix `"(state: <state>)"` | state `normal` → bedtime screen (§14.16); otherwise the abort question (§11.6) |
| `"treat similar songs"` | §9.9 |
| `"stats"` | §14.15 |
| `"sleep statistics"` [NEW, D-7] | §11.9 |
| `"backup and restore"` [2026-12-06] | §15.0 |
| `"show log"` [NEW name] | §14.20 — in enasa this screen hides behind `"manage webserver"`; that entry returns with D-4 |

### 14.5 Picker (enasa: Picka)

Full-screen dialog. Two modes: **for playlist** (confirm button `"play"`; result goes to §9.11) and **selector** (confirm button `"ok"`; returns the folder set and the chosen selectors to the caller — mix editor, genre mix).

Layout top to bottom:

1. Count line, centred: `"N artists"` / `"N albums"` / `"N songs"` / `"N genres"` (singular without s); with a selection: `"N artists, M artists selected"`.
2. The list (sticky section headers where the view has groups).
3. Either the **view row**: button `"show: <view name>"` (inside a drill-down: `"show: <selector text>"`) + search icon button; or the **search row**: text field (hint `"type to search"`) + clear (x) button.
4. Folder row (hidden when only one folder exists): one check box per folder, label and tint in the folder colour, horizontally scrollable, centred.
5. Selection bar (only while something is selected): `"unselect"` | `"select all"` | `"play"`/`"ok"` | find-edit-share icon button. [2026-12-05] Without a selection, the playlist picker's find-edit-share button sits at the right end of the view or search row (it had a row of its own).

**Views**

| Kind | View names | Rows |
|---|---|---|
| genres | `genres` | line 1 genre (or `"<no genre>"`), line 2 `"N song(s)"`; drill-down arrow. [2026-12-06] Two genres to a row, left then right (`a b`, `c d`, …), divided by a hairline: half the scrolling |
| artists | `artists`, `artists with full albums`, `artists with loose mp3s` | line 1 artist, line 2 `"N title(s) in M album(s)"`; drill-down arrow |
| albums | `albums`, `full albums`, `incomplete albums`, [2026-c] `compilations` (only the albums whose artist is empty per the compilation rule of §5.4) | sticky header per artist (bold, header background): artist or `"compilations"`, `"N title(s) in M album(s)"`, drill-down arrow to the artist (not for compilations). Rows: line 1 years + album — `"1999 Album"`, `"1999-2001 Album"` (min–max of the distinct non-zero years), `"<nameless album>"` for an empty name; line 2 `"N title(s)"`; drill-down arrow |
| titles | `songs (by artist, album)`, `songs (by artist)`, `songs (by album)`, `songs`; only via drill-down: `songs (by genre)` | sticky header by grouping: `"artist - album"` (`"<nameless album>"`) / artist / album / genre name, each with `"N title(s)"`; no headers in `songs` and in search results. Rows: song rows (below) without path |

Rows of the first three kinds are 48 dp high: line 1 (19 sp, coloured per §14.1), line 2 (15 sp, right-bottom), at the right the drill-down arrow button or — in selection mode — a check box.

**Song row** (used in many places): left column `"[ genres ]"`, artist, `trackTitle` (bold, folder colour), `yearAlbum`; right column duration, `ldStr`, `pdStr`, `pcStr` (15 sp); optionally below, 11 sp, the path `folder:/relative/path`; optionally a check box. Long texts are cut in the middle (§14.1). [2026-12-05] In short windows (window height below 480 dp, e.g. the cover screen) the picker and the queue show **compact song rows**: artist with the duration at the right, then `trackTitle` (bold, folder colour); genres, album, statistics and path are left out.

**Interaction**

- Tap on a row with nothing selected → select it and confirm immediately (= `"play"`/`"ok"` for that one item). In playlist mode, if the user cancels the "where would you like these songs" question, the selection is cleared again.
- Long press → toggle selection (enters multi-selection; all rows show check boxes; drill-down arrows disappear). While a selection exists, tap toggles.
- Tap / long press on a **section header** toggles all items below it.
- `"select all"` selects everything shown; `"unselect"` clears.
- Drill-down arrow: artist → that artist's albums (view `albums` restricted to the artist); album → its titles (`songs (by album)` for a compilation, else `songs (by artist, album)`); album-view header → the artist's titles (`songs (by artist, album)` if the artist has several albums, else `songs (by artist)`); genre → `songs (by genre)`. **Back** returns one level; at the top level it closes the picker without result.
- `"show: …"` → choices `"show:"` with the view names of the current kind; the choice is persisted per kind; the list then scrolls to the item that best matches (longest common prefix, artist weighted over album over title) the item that was at the top before. Not allowed while items are selected (toast `"not allowed because items are selected"`) or inside a drill-down (toast `"not allowed because inside a <Kind>"`).
- Search icon → search row with keyboard. The text is split at spaces into terms that must all match (§5.4); the list updates on every keystroke; persisted per kind. Clear button → leave search mode. Search and view cannot change while items are selected (the text is reset, same toast).
- Folder check boxes change the folder filter (persisted globally); not while items are selected.
- Scroll position per kind is saved on confirm, on drill-down and on close.
- Find-edit-share button → §9.12 with the files of the selection (or the current song when the selection is empty); the list refreshes afterwards.
- With no folder configured: message `"error"` / `"set up a folder first"`, picker closes.
- When opened with "do not persist state" (related songs, share links, genre mix) nothing is read from or written to the persisted view/search/scroll settings.

### 14.6 Queue screen (enasa: Playlist)

Full screen. List of **all** queue entries including history, with a sticky centred bold header for each run of equal origin labels. Rows are song rows **with** path line; the current entry has the highlight background (`#EEEEEE`). On opening, the list is positioned one row above the current entry.

- Tap → play that entry (§7.2 `play(index)`). Long press → toggle selection (by position); with a selection, tap toggles. A queue change clears the selection.
- **Swipe** a row left or right → remove it from the queue (bin icons appear behind the row at both edges; row collapses within 250 ms). [NEW] A snackbar `"mp3 removed from playlist"` with `"undo"` re-inserts it at its position for 5 s (enasa prepared the popup but never implemented undo).
- Bottom bar, right-aligned icon buttons: **bin** — with a selection: remove the selected entries; without: polar `"yes?"` / `"remove all songs from playlist?"` → clear the queue. **find**, **edit**, **share** — §9.12 on the selected files (or the current song).

### 14.7 Mix editor (enasa: Mixa)

Full-screen dialog; optionally opened with a saved mix loaded.

1. Thin progress bar (visible while computing).
2. Count line: `"add songs with buttons above or load a mix"` (no sources) / `"no songs apply to these filters"` / `"N song"`/`"N songs"` (N = result size ≤ 84).
3. Preview list: the result in ranked order as song rows whose path line shows the ranking text (§10.2).
4. Source buttons, one row: `"+ all"` | `"+ artist"` | `"+ album"` | `"+ song"` | `"+ genre"`.
   - `+ all`: choices `"choose folder"` (folder names in their colour with lazy `"(N)"` file counts) → adds an *All* selector for that folder.
   - the others: picker in selector mode in the last view of that kind → the returned folder set + selectors are added (progress `"adding mp3(s) to selection"`).
5. Horizontally scrolling strip of **source chips**: one small bordered button per selector, labelled with the selector text (§3.5) coloured with the colours of its folder set. Tapping a chip removes that source (progress `"removing mp3(s) from selection"`).
6. Four **range sliders** (two thumbs, 11 steps 0…10 → factors 0.0…1.0), each with a caption row "`<min>` to `<max>`" showing the resulting absolute bounds: load date and play date as relative times (`"2y 3m ago"`), play count as `"Nx"`, esteem as `"N%"`; empty when undefined.
7. Sort buttons, one row: `"load date"` | `"play date"` | `"play count"` | `"esteem"` | `"random"` (two-line labels in enasa: `load\ndate` …). Each tap cycles 0 → +1 → −1 → 0; random cycles 0 → 0.2 → 0.4 → 0. The button shows an up arrow for +1 (random: 0.4), a down arrow for −1 (random: 0.2), nothing for 0.
8. Bottom row: `"load"` | `"save"` | `"play"` (save and play hidden while there are no sources).
   - load: choices `"pick a mix"`; no mixes → message `"no"` / `"no mix found in storage"`.
   - save: if the mix has a name: polar `"overwrite?"` / `"..and replace <name>?"` → save. Otherwise (or on "no"): with no saved mixes text input `"give it a name"`, else choices `"give it a name"` listing existing names plus free text; an existing name asks `"overwrite?"` / `"and replace <name>?"`. Toast `"mix <name> saved"`. Nothing to save → toast `"nothing to save"`.
   - play: empty result → toast `"no songs in the mix"`; else §9.11 with origin `"mix: <name>"` or `"nameless mix"`; the editor closes if the songs were queued.

All recomputation happens off the main thread; the UI stays responsive while sliders move (debounce).

### 14.8 Folder manager

Full screen. Scrollable list of folders, separated by thin lines; per folder:

- name (in its colour), path (13 sp);
- buttons `"rename"` | `"change color"` | `"remove folder"`;
- buttons `"find new files"` | `"sync folder"`; [D-5] `"restructure files"`.

Below the list: `"backup folder:\n<path>"` or, in dark red, `"no backup folder selected"`; then a full-width `"menu"` button.

- rename: text input `"enter a new name for the folder"`; failure → `"error"` / `"new name not applied"`.
- change color: colour picker (§14.9a); failure → `"new color not applied"`.
- remove folder: polar `"really?"` / `"do you want to remove the folder <name> and associated database entries? (playback logs will remain in database)"`, then a second polar `"really really?"` with the same text and the buttons swapped (`"no"` first, `"yes"` second) to prevent a double-tap accident.
- Menu choices:
  - `"select backup folder"` — directory picker (D-1), toast `"please select the folder where your backups should be located"`.
  - `"add a folder"` — directory picker, toast `"please select the folder with songs you want to add"`; name proposed from the last path segment (editable; presets §3.1 pick a matching default colour, otherwise the text colour); validation errors as messages (`"folder <name> not created"` plus the reason).
  - `"find new files in all folders (N)"`, `"sync all folders (N)"` — §9.3.
  - `"export database (N folders)"`, `"import database"` — §15.2.
  - `"backup database file"`, `"restore database file"` — §15.1.

**Directory picker** [NEW, D-1]: a simple full-screen browser starting at the primary storage root: current path on top, list of sub-directories (tap to enter, `..` to go up), a storage-volume switch if an SD card is present, buttons `"select this folder"` and `"cancel"`, and `"new folder"` (text input).

### 14.9 Mix manager

Full screen, same frame as the folder manager (list, backup-folder text, `"menu"`). Per mix a row: name | `"rename"` | `"open"` | `"delete"`.

- rename: text input `"enter a new name for the mix"`; the old name must disappear ([2026] left it behind); an existing target name asks to overwrite.
- open: mix editor with that mix loaded.
- delete: polar `"really?"` / `"do you want to delete the mix <name>?"`.
- Menu: `"select backup folder"`, `"export mixes (N)"`, `"import mixes"` (§15.3), [2026-c] `"wipe mixes"` (polar confirmation).

### 14.9a Colour picker

Full screen: four sliders 0…255 — monochrome (sets red = green = blue), red, green, blue; a text field `"hex color code:"` (rrggbb or aarrggbb, kept in sync with the sliders); `"preview:"` with the sample text `"02. The Color of Spring"` bold in the chosen colour; buttons `"cancel"` | `"ok"`. The result is stored with full alpha.

### 14.10 Tag editor (enasa: TagEdita)

Full-screen dialog for one or several files. On opening (and whenever it comes back to the foreground) it runs `ensureInSync` (§9.6) for the files; if that fails the editor closes.

Rows, each with a leading icon and a trailing **reset** button that restores the original value:

1. genre — a button showing the current genres; opens the genre chooser
2. artist — text field
3. title — text field (full title; split on save)
4. album — text field
5. track (number) and year (number) side by side

Then: the path `folder:/relative/path` (single file only); a message line; buttons `"cancel"` | `"automatag"` | `"ok"`.

- Several files: a field shows the common value, or is empty when the files differ. Only fields the user actually changed are applied, to all files. Typing a field back to the common original value un-changes it. Non-numeric track/year input clears the field (= 0).
- Text fields offer auto-completion from existing artists / albums [NEW: the fields were auto-complete fields in enasa but never fed].
- Live validation after every change:
  - the resulting identity (artist, album, titleUni, titleFix) of any file equals another database file → message `"song already in database (N time(s)).\nin order to save the tag you have to change either artist, album or title"`, `"ok"` disabled;
  - two of the edited files would become identical → message `"can't make them equal"` / `"you edited them to have the same artist, album and title and we can't have that in the database!\nplease start over"`, all edits are reset.
- `ok`: progress `"applying"`; `sync` (§9.5) per file; on a failure polar `"note"` / `"because of the error the title below is left unchanged. continue?"`. Returns the list of files in their final state ([2026] returned the wrong objects).
- `automatag`: hands the file(s) to an external tagging app (enasa: package `com.fillobotto.mp3tagger`, "AutomaTag") via a share intent with a `FileProvider` URI and read+write grant; the files are blocked (§9.1) while the external app has them; on return the block ends and `ensureInSync` detects the changed tags and opens the conflict resolver (lib vs. tag). If the app is not installed the button is hidden [NEW].

### 14.11 Conflict resolver

Modal, not cancellable, 94 % width. Shows two versions of the same file's metadata with their source names (e.g. `"lib"` left, `"tag"` right).

- Message line on top: `"sort this out"` while something is undecided; `"ok now?"` when everything is decided; `"song already in database\nin order to save the tag you have to change either artist, album or title"` when the chosen combination collides with another file.
- For each **differing** field only (genre, artist, track, title, year, album; titleUni and titleFix are decided together as "title"): the field icon, then the left value with a check box and the right value with a check box (right-aligned). The two boxes are mutually exclusive; the chosen value is bold; tapping a value checks it; long values are cut in the middle.
- The path line.
- Buttons: `"select"` (choose all left) | `"ok"` | `"select"` (choose all right). `"ok"` is visible only when every differing field is decided and there is no collision.
- `ok`: build the file from the chosen values and `sync` it (tag and database both become that); on failure polar `"note"` / `"because of the error the mp3 below is left unchanged. retry?"` — no → returns "unresolved".
- [NEW] Because the dialog cannot be cancelled, it gets a `"skip"` button that returns "unresolved" (enasa: "todo: make cancelable").

### 14.12 Comparer (enasa: Mp3Compara)

Full-screen dialog for 2 or more files of the same song; the main player is blocked meanwhile. Runs `ensureInSync` on the files first.

1. Info lines, one per file: `"m:ss  X.XXMb  NNN.NNkbit/s"` (size in MiB, average bit rate = size·8 / duration / 1000).
2. With exactly two files: `"differences: field, field"` (fields per §4.3).
3. The files as song rows; the one being played is highlighted (header background colour).
4. Elapsed time | seek bar | remaining time.
5. Icon buttons: rewind 20 s | edit | forward 20 s. Rewind at ≤ 1 s jumps to 20 s before the end; within the first 20 s to 0; forward within the last 20 s jumps to 0.
6. `"delete audio file"` — the file being played (§9.7 delete).
7. `"keep this and delete other"` (only with exactly two files): delete the other file (with the delete confirmation); then open the conflict resolver between the kept file's tags and the deleted file's tag values (sources: `"from <folder>"` each, or `"0"`/`"1"` when both are in the same folder) so the better metadata survives; then, if the kept file is not in the primary folder, move it there; close with "continue".
8. `"approve"` — mark all listed files as approved duplicates of each other (they are no longer reported by §9.9); close with "continue".

Playback inside the comparer: its own players, the current file loops; tapping another row switches to that file **at the same position** (A/B listening); tapping the playing row restarts it if it had stopped. Audio focus is requested. Edit opens §9.12 "edit" for the current file. If a file is deleted or changed elsewhere while the comparer is open, its row disappears/refreshes. Back/cancel closes with "stop".

### 14.13 Genre chooser (enasa: GenreChoosa / GenreEdita)

Full-screen dialog. Top: the affected file(s) as song rows (half the height at most when several). Middle: list of all genres of the primary folder with `"N song(s)"`, name coloured per §14.1; genres already chosen (and the empty genre) are hidden. Below a separator: the current choice as large text (26 dp) `[ genreA genreB ]`, horizontally scrollable; tapping a genre there removes it. Buttons `"type a genre"` (text input `"enter a genre"`) | `"ok"`.

Tapping a list genre adds it. Initial choice: the common genres of the files, or empty if they differ. Result: the genre set (possibly empty); back → no change. The list's scroll position is persisted.

### 14.14 Play-event editor

[2026-11-16] **Full screen** (was a 94-% dialog), for one file's song (also for a song without files, opened from the stats): the song row; two charts; then the list of play events: date `yyyy-MM-dd HH:mm:ss` | age (`rel`) | `"NN%"` (below the limit in the warning colour) | edit icon | delete icon; bottom buttons.

- **When** (150 dp): x = age on a logarithmic scale, right edge = now, labelled `1h 1d 1w 1m 3m 1y 3y 10y 20y` as far as they fit. The unit of the scale is half the time since the newest event (at least an hour), so the history of a song not heard for years still spreads over the width. One vertical tick per event, height = percentage, ticks below the play-event limit in the warning colour; grid lines at 50 % and 100 %, the limit as a dashed line. Below it, on the same time axis, a step line of the number of plays (events ≥ limit) so far, with the total at the right. (Replaces enasa's scatter chart with an age label per dot, which was unreadable.)
- **Time since the event before** (100 dp): one bar per event from the oldest (left) to the newest, height = time since the previous event on a logarithmic scale (grid `1h 1d 1w 1m …`); bars of events below the limit in the warning colour. Shows whether the song comes back more or less often. Fewer than two events: `"time between plays: needs two events"`.
- edit: text input `"edit playevent"` / `"percentage"` → clamped to 1…100; invalid → message `"error"` / `"not a valid percentage!"`.
- delete: polar `"sure?"` / `"delete playevent NN%, <date>?"`.
- Buttons `"export"`, `"import"`, `"add"`, `"close"` exist in enasa's layout; only close works. ainasa: `"queue"` | `"add event"` | `"close"`. `"queue"` [2026-11-16] puts the song into the queue as in the stats (§14.15, origin `"from play events"`); `"add event"` [NEW] inserts an event (date/time picker default now, percentage default 100); `"export"`/`"import"` are omitted (covered by §15.2).

Every change recomputes the song's play info and refreshes all screens.

### 14.15 Stats

[2026-11-16] Full screen with five tabs (a row of text buttons at the top, the open one bold). A *play* is an event of at least the play-event limit, a *skip* one below it. Every song shown is a row `artist - title` (folder colours, cut in the middle) with a value at the right; tapping it opens its play-event editor (§14.14), a **long press puts it into the queue** (the song's file in the primary folder, else its first file; the usual "where would you like these songs?" choice of §9.11, origin `"from stats"`; `"no file of this song"` when it has none). The overview says so in a small line at the top. The data is read again whenever the library or the play events change.

- **overview:** totals — folders, files, songs, artists, genres, play events, plays, skips, songs ever played, age of the first event. Then the **outstanding songs**, five per category, a category only when it has entries: *most played*; *most played in the last 30 days* (at least 2); *forgotten favourites* (plays ≥ the 90th percentile of all songs and at least 5, not played for 90 days, longest unplayed first); *most often played on one day* (at least 3); *longest loyalty* (first to last play, at least 3 plays); *biggest comebacks* (longest pause before a play, at least half a year); *most skipped*; *skipped most often* (share of skips, 5+ events); *highest* / *lowest esteem* (5+ events, same formula as §3.6). At the end the histogram of percentages (bars 0…100 %); when the 100-% bar is more than twice the highest other bar it is cut and labelled with its count.
- **latest:** the tracker's *open and set-aside listenings* (§8.5): the current song (`"current, N% heard"`), set-aside listenings (`"set aside N%, Mm left"`) and provisional skips (`"skip N%, Mm to undo"`, warning colour), most recent first, refreshed every 5 s; `"none"` (or `"tracking off"`) when empty. Below, the **latest 84 play events** of all songs: time (relative within a week, else the date) | song | percentage (skips in the warning colour).
- **lifelines:** every song ever played is one thin row, ordered by its first play; x = time from the first event to now with year lines; each event a dot in the song's folder colour, skips faint. Zoomed out, thousands of rows share a pixel, so dots are small and translucent and the picture shows density (when songs entered the rotation and when they faded). Pinch to zoom, drag to pan; tapping picks a row: its events are drawn as large dots on a line and the song is named above the chart (`"artist - title · N events ›"`, tap → play-event editor) with a `"queue"` button beside it.
- **calendar:** one block per year (newest first, from the current year back to the first event): 53 weeks × 7 days (Monday at the top), month initials above, the year's total in its title; shade = play events of the day in 4 steps at the quartiles of all days with events, empty days faint; legend `less … more`. Tapping a day lists its events (time | song | percentage) below; tapping the list header closes it.
- **clock:** weekday × hour of day grid (7 × 24) of play events, shaded as the calendar, with the busiest cell named above (`"most: Wed 14–15 h (3110)"`); below, one row of the skip share per hour in the warning colour, scaled between the lowest and the highest hour (both stated under the chart). Tapping a cell names its counts.

### 14.16 Bedtime screen (enasa: Sleepa)

Full screen. Opening it forces bedtime state `normal`. Initial values from the settings. Each numeric value has `−` and `+` icon buttons that auto-repeat while held (first repeat after 500 ms, then every 250 ms).

1. Check box `"lullaby duration"` (bold, default checked) + `− h:mm +` in 5-min steps, minimum 5 min. Unchecked = no lullaby (go straight to sleeping).
2. Check box `"wakeup time"` (default checked) + `− HH:mm +`: the clock time of the alarm, in steps aligned to 10 min; cannot be set earlier than now + lullaby + 10 min. Unchecked = no alarm.
3. `"sleep duration"` + `− h:mm +` in 10-min steps (must stay greater than the lullaby duration). Wake-up time and sleep duration are two views of the same value (`wake = now + sleep`); since "now" moves, the display refreshes every 30 s with the sleep duration held constant.
4. `"bt device"`: a button showing the chosen device name or `"<none>"` → choices `"bluetooth device to connect to"` (configured devices) [NEW: plus `"<none>"`]; next to it `"turn bt on"`.
5. `"fade in duration"` + `− h:mm +` in 1-min steps, minimum 0.
6. [NEW] hint line `"airplane mode is off"` + button to the system settings, when applicable (§11.6).
7. At the bottom a large button with the lullaby icon: start bedtime (§11.2). Disabled when neither lullaby nor alarm is enabled.

Controls belonging to a disabled part are shown at 20 % opacity and do not react.

### 14.17 Preferences

A list of the settings of §6.1: title, and as summary the text with `####` replaced by the current value (durations as `h:mm`). Tapping opens the matching editor: number wheel (range per setting), hours:minutes wheels (minute wheel in the setting's step), text field, or a switch.

### 14.18 Bluetooth device manager

Full screen, same frame as the folder manager. Per configured device:

- name | `"rename"` | `"delete"`; the address (14 sp);
- check box `"autoplay on connect"`;
- [2026-c] check box `"autoconnect on play"`;
- `"on disconnect connect"` + a button showing the target device name or `"none"` → choices of the **other configured devices** plus `"none"` ([2026] offered the not-yet-configured devices and crashed on a wrong cast);
- [NEW] `"icon"` + button cycling none / speaker / headphones (§12.1);
- `"use for esp-home connection"` check box — hidden until D-4.

rename: text input `"enter a new name for the device"`. delete: polar `"really?"` / `"do you want to delete the device <name>?"`.
Menu: `"select backup folder"`, `"add bluetooth device"` (choices `"add a bluetooth device"`: paired devices not yet configured), `"export bluetooth devices (N)"`, `"import bluetooth devices"` (§15.4).

### 14.19 Import review [2026-c] (enasa: FragImportFiles, unfinished)

Dialog listing the newly found files as song rows (all of them, scrollable) with `"cancel"` | `"do it!"`. `do it!` runs the insert check for each file; `cancel` skips the import step. [NEW] Tapping a row toggles a check box (default checked) so single files can be left out.

### 14.20 Log viewer

Full screen: the content of today's log file in small text (9 sp), scrolled to the end, refreshed every 5 s while visible, with a `"refresh"` button. (In enasa this is the remainder of the "manage webserver" screen, which also has an IP-address line, a disabled MQTT switch, a status line and a sessions line — they return with D-4.)

### 14.21 Album screen [2026-12-15, owner] (§10.6)

Full screen, opened by the album button of the main screen (no folder → message `"error"` / `"set up a folder first"`). Top to bottom: the count line (`"N full albums"`; in the ranking with genres chosen `"N full albums with [a] [b]"`; `"reading play events …"` while the play events are read), the list, the controls of the open tab, the folder check boxes, and at the bottom the two tab buttons `"proposals"` | `"ranking"` (52 dp, the open one bold, persisted) [2026-12-15, owner: count on top, tabs at the bottom]. No full album: a line saying so and what counts as a full album.

**Album row** (like a song row, §14.5, with more room above and below for readability: 12 dp, 6 dp in short windows): left `"[ main genres ]"`, artist (`"compilation"` for an empty artist), `"YYYY  album"` (year range as in the albums list; bold, in the folder colours), `"heard N of M songs"` + `", Kx as album"` (or `"M songs"` if never played); right the duration in minutes, `"loaded <rel>"` (`"never played"`), `"played <rel>"`, `"<plays per song>x  <esteem>%"` (one decimal). Below it, 13 sp, the reason of a proposal or the share of the chosen genres (`"80% of its songs [a] [b]"`). In short windows (§14.5) two lines: artist with `"heard/songs  esteem%"`, then year and album.

- **Tap** → play the album: §9.11 with its files in album order (year, album, track, title) and origin `"album: <artist> - <album>"`; the screen closes when the songs were queued. One album at a time: there is no selection.
- **Long press** → choices with the album's title as header, its figures as message (songs and duration, main genres, heard, first/last heard, plays and the typical song's plays, esteem, most played song, album listens) and its songs as song rows: `"play the album"`, `"show its songs"` (picker drilled into the album, §9.10 link view), `"find, edit, share"` (§9.12 on its files).

**proposals:** a hint line (`"tap: play the album · long press: its figures and songs"`), then the groups of §10.6 with a header each (note at the right) and their albums with the reason.

**ranking:** the ranked list, then `"ranking: <preset>"` (choices of the genre-mix rankings, §10.4; `"own"` when the sorting matches none) | `"genre"` / `"genre (N)"`: the genre chooser of "edit genre" (§14.13, without song rows, starting from the chosen genres; ok with none chosen shows all albums again; no further question), then the five sort buttons of the mix editor (§14.7 item 7).

Both tabs: the folder check boxes as in the picker (only with more than one folder), persisted in `AlbumFolders`. Figures and proposals are computed off the main thread and again when the library or the play events change, or the current song changes (proposals).

### 15.0 Full backup [2026-12-06, owner: "a neat complete backup and restore for easy reinstallation"]

Menu entry `"backup and restore"` (before `"show log"`): choices `"back up everything"`, `"restore everything"`, `"select backup folder"`, message `"backup folder:\n<path>"` or `"no backup folder selected"`.

- `"back up everything"` (asks for the backup folder first if none is set): one file `yyyy-MM-dd HHmmss_ainasa_backup.zip` with `info.txt` (`ainasa backup`, `made on <yyyy-MM-dd HH:mm> by ainasa <version>`, the number of folders, songs, files, play events, mixes, Bluetooth devices, nights, settings), `settings.json` (every setting of §6 with its type: `{"format": 1, "settings": {"<key>": {"int|long|boolean|float|double|string|strings": <value>}}}`, so the queue, the track position and the colours too) and `ainasalib.db` (the consistent copy of §15.1). Written as `….part` and renamed when complete; message `"ok"` / `"done\n<path>"`.
- `"restore everything"`: needs file access; without a backup folder (a new installation) it asks for the folder with the backups first. Lists the `*_ainasa_backup.zip` in it, newest first; polar `"restore everything?"` / `"this replaces the library, the play history, mixes, bluetooth devices, the sleep log and all settings, then ainasa starts again.\n\nthe backup: <made on …>\n<counts>"`, buttons `"restore"` | `"cancel"`. Then: stop playback; unless the library is empty, a full backup of the current state `…_before_restore_ainasa_backup.zip`; the database as in §15.1; the settings replaced, except the bedtime state, the backup folder and whether the battery question was asked; message `"restored"` / `"ainasa starts again now. permissions and the home screen widget are not part of a backup: allow and add them again if they are missing."`; on ok ainasa restarts its process, so that queue, tracker, colours and devices are read anew. While it runs the old queue is not saved over the restored one.
- An empty library (no folders, file access granted) shows a banner on the main screen, like the file-access one: `"the library is empty"` / `"tap here to restore a backup of ainasa (menu → backup and restore), or add your music in menu → manage folders."`; tapping it starts `"restore everything"`.
- Not in a backup: the music files (they are in the library folders), permissions, the widget, the log files.

### 15.1 Database file

- `"backup database file"`: write a consistent copy (checkpoint/`VACUUM INTO`) to `yyyy-MM-dd HHmmss_ainasalib.db`; message `"ok"` / `"done"`.
- `"restore database file"`: choose among `*_ainasalib.db` and `*_enasalib.db`; [NEW] confirm `"this replaces the whole library. continue?"`; stop playback, close the database, back up the current one to `…_before_restore_ainasalib.db`, put the chosen file in place (version 1 → upgrade per §5.3), reopen, clear the queue entries that no longer resolve; message `"ok"` / `"done"` with the upgrade report. (enasa copied over the open database.)

### 15.2 Library text export/import (D-9)

File `yyyy-MM-dd_HH.mm_lib.txt`, UTF-8, one record per line, fields separated by `;` (which is why `;` is forbidden in artist and titleUni; [NEW] other fields containing `;` or line breaks are written with the character replaced by `,`/space and a warning is logged).

```
enasa database backup on <dd/MM/yyyy HH:mm:ss>
folder entries: <n>
song entries: <n>
file entries: <n>
playevent entries: <n>
<empty line>
folder:;<name>;<path>;<color as signed 32-bit integer>
…
song:;<artist>;<titleUni>
file:;<album>;<track, 2 digits or empty>;<titleFix>;<year or empty>;<genres joined by two spaces>;<duration seconds>;<foldername>;<filename>
…                                   (all files of the song)
playevent:;<date>;<percentage>
…                                   (all play events of the song)
song:;…
```

- Export: inside a block; progress `"exporting database"` per song; play-event dates are written as `yyyy-MM-dd HH:mm:ss` in **local time** (as [2026]); hint `"finished"`.
- Import must accept:
  - the full header above (5 header lines) **and** the [2026] short header (`enasa database backup on …`, `song entries:`, `playevent entries:`, empty line) — detected by the line prefixes, not by position;
  - play-event dates as `yyyy-MM-dd HH:mm:ss` and as `dd/MM/yyyy HH:mm:ss` ([2019], en-GB);
  - files without `folder:`/`file:` lines.
- Import procedure: choose the file; polar `"remove all playevents?"` / `"Do you want to clear playevents before importing?"` and, on yes, a confirmation with swapped buttons `"really?"` / `"Are you sure you want to clear playevents before importing?"` (`"no"`, `"yes"`); if the file contains file lines, the same pair for files (`"Do you want to clear files before importing?"`); then a summary polar `"please confirm"` — lines `"playevents are CLEARED"`/`"playevents are not cleared"`, `"backup file: <path>"`, `"created on <date>"`, `"songs with playevents are imported"` — with buttons `"cancel"` | `"do it now"`.
  Then, in one transaction with progress `"importing database"`: folders are created if missing (errors: polar `"Error"` … `"continue"`/`"abort"`); songs are created as needed; file lines are inserted when their folder exists (existing identical entries are skipped); play events are inserted per song, [NEW] skipping events that already exist (same song, same date) so that importing twice does not double the statistics.
  A line that cannot be parsed stops the import with `"error, aborting"` / `"line N is not parseable:\n<line>"` and rolls back. Final message `"Finished"`: `"successfully finished\nN songs\nN statistics"`; if the counts differ from the header: `"finished, but..."` / `"supposed to insert N songs, but inserted M"`.

### 15.3 Mixes

Export `yyyy-MM-dd_HH.mm_mixes.txt`: a JSON array of the objects in §10.5. Import (`*mixes*.txt`): for each mix whose name exists, polar `"mix already exists"` / `"do you want to import and overwrite existing mix <name>?"`.

### 15.4 Bluetooth devices

Export `yyyy-MM-dd_HH.mm_bluetooth_devices.txt`: JSON array of `{ "name", "address", "autoconnectOnPlay", "autoPlayOnConnect", "addressToConnectAfterDisconnect", "useForEspHomeConnection" }` (+ `"icon"` [NEW]; missing on import → `none`). Import: an existing address asks `"<name> already exists"` / `"do you want to import <name> and overwrite <existing name>?"`; a device that is not paired asks `"<name> is not a paired device"` / `"do you still want to import <name>?"`.

### 15.5 What cannot be migrated automatically

enasa keeps settings, mixes, Bluetooth devices, approved duplicates and the saved queue in its app-private preferences, which another app cannot read. Migration path for the owner: in enasa run *export mixes*, *export bluetooth devices*, *backup database file* (and optionally *export database*); in ainasa set the same backup folder, *restore database file*, *import mixes*, *import bluetooth devices*; add nothing else by hand except the preferences of §6.1. Approved duplicates must be re-approved (or are skipped once by listening).

---

## 16. Deferred: remote control and smart home (D-4)

Not to be implemented now. The architecture must leave room for it: everything a remote party needs is already available as flows (§7.9) and commands (§7.3), so a later module only adapts them to a protocol.

**Planned direction (owner):** ainasa as a **Sendspin audio source**, controlled directly through the **Home Assistant** and **Music Assistant** APIs; possibly an HTTP control interface and room presence.

**What enasa had — reference for that later work:**

1. *MQTT-style bridge over Bluetooth serial* ([2026], present but never started). RFCOMM/SPP socket (UUID `00001101-0000-1000-8000-00805F9B34FB`) to an ESP32 gateway chosen by the device flag `useForEspHomeConnection`; reconnect every 5 s; intended to run only when Bluetooth is on and the phone is at home (works in airplane mode with Bluetooth on).
   Frame, both directions: 4 bytes preamble `08 80 4D 53` (int32 LE `0x534D8008`), int32 LE topic length, int32 LE payload length, topic (UTF-8), payload; outgoing frames append one byte QoS (1) and one byte retain (0/1); an empty payload is sent as a single space; incoming frames with topic+payload ≥ 1000 bytes are dropped.
   Topics, `<user>` = setting *user name*:
   - in: `enasa/<user>/cmd/playback` = `play | playPause | playIfIdle | pause | next | prev`; `enasa/<user>/cmd/tracka` = `1|0`; `enasa/<user>/cmd/connectBt` and `…/disconnectBt` = `speakers | headphones | <MAC>`
   - out: `enasa/<user>/playing` (`1|0`), `genre`, `artist`, `trackTitle`, `yearAlbum`, `durationStr`, `ldStr`, `pdStr`, `pcStr` (current song; empty strings and `0:00` when none), `artistTrackTitleNext` (or `no song to come`), `tracka`, `speakerConnected`, `headphonesConnected`; [2026-c] `trackPosition` (ms, −1 when unknown).
2. *Direct MQTT* ([2026-c]): same topics over a real MQTT client; last will `enasa/<user>/alive` = `cya!` (retained, QoS 1), on connect `alive` = `OY!`, periodic `lifesign` = `.`; enable switch (setting `MqttEnabled`), status reasons `"no, not home!"`, `"no, mqtt disabled!"`, `"bt disabled!"`.
3. *HTTP remote* ([2019] active, [2026-c]): plain HTTP server on the Wi-Fi address, started when the home Wi-Fi connects, stopped when it disconnects. Port 41984 answers any request with `<Session ipAddress=".." port=".."/>` and opens a per-client session server on the next free port from 41985. Session requests (path = command), answers are XML: `poll` (long poll, 10 s: next queued event, else `<alive/>`, `<closing/>` on shutdown), `prev`, `play`, `pause`, `next`, `refresh` (re-send state), `thisSong`, `click`, `close`, `test` → `<ack_<cmd>/>`. Events: `<Playing>`, `<Tracking>`, `<Mp3Curr>` / `<Mp3Next>` with the song's fields as attributes (`artist, track, titleUni, titleFix, year, album, genre, foldername, folderpath, filename, duration, foldercolor, loadDate, playDate, playCount, esteem`), `<showMessage header message>`, `<picka …>`. The session object implemented the same two interfaces as the phone UI (state callbacks and user interaction), i.e. the remote was meant to become a second full UI. A manager screen showed IP address, port, session ports, a start/stop button and a live request log (last 500 characters).
4. *Home detection* ([2026-c]): "at home" when connected to the home Wi-Fi (SSID was hard-coded); left home when Wi-Fi is lost while airplane mode is off.
5. *Room presence* ([2026-c], "BigBrotha"): BLE scan filtered to fixed ESP32 beacon addresses (one per room), RSSI averaged over the last 3 s per beacon once per second; at least one beacon heard = at home; intended to publish the values and to log them together with the current song.

---

## 17. Not carried over

| Item | Source | Reason |
|---|---|---|
| "Sleep as Android" broadcasts driving bedtime (time-to-bed → `"it's time for bed"`, tracking started → lullaby, alarm start/snooze/dismiss) | [2026-c] | D-3 |
| Refusing the lullaby without airplane mode; keeping Bluetooth on as the only airplane reaction | [2026] | D-6 |
| Accelerometer "still awake" detection with 75-min hard limit | [2016] | D-7 |
| Morning messages (random spoken text on waking) | [desktop] | D-7 |
| Folder/file browser view in the picker, "show songs in folder" | [2014]/[2015] | D-7 |
| Automatic renaming on every move/edit | [2015] | D-5 (restructure command only) |
| Custom notification layouts | [2019], [2026-c] | D-2 (content moved to the widget) |
| Android document-tree (SAF) folder access, "grant/show/revoke permissions" menu entries | [2019] | D-1 |
| Old mix ranking by an ordered command list (`+new, -new, +recently, -recently, +often, -often, +esteem, -esteem, rnd`, trimming to the 84 with the highest minimum factor) | [2019] "Selecta" | superseded by the [2026] mix (§10) |
| Separate skip counter and `+skip/-skip` sorting; played/skipped thresholds 65 %/35 % | [2014], [desktop] | superseded by percentage play events and esteem |
| Soft delete (moving deleted songs to an archive/garbage folder automatically) | [2014] | superseded by "edit and move" to `rejected`/`archive` plus permanent delete |
| Minimum-song-count filters in the picker; configurable mix size | [2014] | not present since 2016; mix size fixed at 84 |
| Device-admin screen lock "prevent your phone from going on in your pocket"; reactions to headset-plug and power-disconnect; "exit enasa" menu entry | [2014] | obsolete platform workarounds |
| Controlling external players (Winamp over HTTP, MortPlayer broadcasts); PC hibernate/power schemes | [desktop], [2014] | obsolete |
| Volume memory keyed by bedtime state and device *name* | [2016] | superseded by per-address memory (§11.7) |
| Bluetooth device priority list ("switch to the higher-priority device when it comes in range") | [2015] | superseded by per-device options (§12.1) |
| Debug-only code: stream self-tests, "test" menu, spoken tracker debug (`"new N"`, `"fix N"`, `"add N"`), keep-screen-on while debugging | [2026-c] | development aids |
| `Locations` table | all | never used |
| Text-symbol labels (🎤 # 🎵 🗓 ⊚ 💿) instead of icons | [2026-c] | icons kept |
| Import of the Java-era backup files (`… enasa db backup.csv`, header "Enasa song and statistics database backup on …") | [2015]/[2016] | all their data is contained in the current database |
| Per-field edit dialogs ("enter new artist" …) and the choice-based duplicate treatment ("rewind 20", "hear other", "replace other entry with this file") | [2019] | superseded by the tag editor and the comparer |

---

## 18. Defects of enasa 2026 that this spec corrects

1. The scheduled alarm never starts the alarm state (the broadcast has no action and falls into the "unknown event" branch). → §11.5
2. The bedtime screen cannot be opened (menu entry and opener commented out). → §14.4, §14.16
3. Text-to-speech is a no-op. → §13.7
4. Sharing files and links does nothing. → §9.12
5. The notification shows "Song Title" / "Artist Name". → §13.2
6. "add a folder" and "select backup folder" are hard-coded paths. → §14.8
7. The text import cannot read the text export of the same version. → §15.2
8. Renaming a mix leaves the old mix in place. → §14.9
9. The tag editor returns the unchanged objects for successfully edited files. → §14.10
10. Share-link parser does not URL-decode. → §3.5
11. Genre search filters by artist. → §5.4
12. SQL built by string concatenation (breaks on quotes in search terms). → §5.4
13. `Files.Filename` unique across folders; wrong foreign key; no indexes; orphaned genre links. → §5.1
14. Play-event dates as local-time ticks. → §5.2
15. Esteem query ignores the play-event-limit setting. → §3.6
16. A song matched by two sources appears twice in a mix. → §10.2
17. Restored bedtime queue loses its origin labels. → §11.6
18. Lullaby aborted for missing airplane mode *after* the state variable was already changed (state stuck in `lullaby`). → §11 (transitions must be atomic: compute, then commit)
19. Snooze lasts 5 seconds. → §11.5
20. Focus regain resumes playback even if the user paused meanwhile. → §7.5
21. Unplayable file leaves the player stuck. → §7.3
22. Hard-coded Bluetooth addresses for the speaker/headphone icons, hard-coded SSID and user name. → §12.1, §16
23. "on disconnect connect" device chooser lists the wrong devices and crashes. → §14.18
24. Database restore overwrites the open database file. → §15.1
25. Swipe-to-remove has an undo popup without function. → §14.6
26. Shared/opened audio files are only displayed, not imported. → §13.6
27. Structural: static singletons, manual locks, worker threads blocked on dialogs (hangs when the activity is recreated), database access on arbitrary threads without transactions, one file open per log line, cursors left open. → §2.3

---

## 19. Quality requirements

- **No data loss:** every multi-step change of tags + database is ordered so that an interruption leaves a state the next sync can repair (tags first, then one database transaction — §9.5). Database changes are transactional. Before destructive bulk operations (restore, import with clearing) an automatic database backup is written.
- **Performance** with the reference library (≈ 7,000 files, 8,000 songs, 130,000 play events, growing): picker lists appear within 300 ms and scroll without stutter (paged/lazy loading; statistics per row from an indexed aggregate, not one query per row as in enasa); a mix over the whole library recomputes within 1 s; app cold start to a usable main screen within 2 s.
- **Robustness:** no ANRs; rotation/process death safe; all workflows cancellable; no crash on missing files, unreadable tags, revoked permissions, disconnected storage.
- **Unit tests (domain layer)** at least for: title splitting (keyword table, last-parenthesis rule); display strings and relative-time formatting; selector kinds, share-link round trip; esteem formula; every row of the tracker example table §8.6 plus: tracking off, 98-% rounding, 60-minute expiry, provisional skip becoming final, restart of the app mid-song; mix filter/sort/ordering/limit incl. never-played files; full-album and compilation heuristics; restructure naming cases a–d and character cleaning; in-sync comparison; ticks → UTC conversion; parsers for both `lib.txt` variants, mixes and Bluetooth exports.
- **Instrumented tests** for: v1 → v2 database upgrade with the reference database (row counts, a sample of play info values equal to enasa's computation); tag round trip for each format (§4.2), especially multi-genre files written by enasa; queue persistence; bedtime state machine with a fake clock (lullaby timeout between songs, prolonging, alarm, snooze, dismiss, airplane trigger).
- **Logging** as §13.8 so that behaviour in the field can be reconstructed.
- **Debug builds** shorten bedtime for testing as enasa does under the debugger: lullaby 30 s, sleep 5 min, alarm fade-in 2 min; tracking starts disabled.

---

## 20. Open points to verify during implementation

1. **Bluetooth control on the target phone** (§12.6): which of adapter enable/disable and A2DP connect/disconnect still work, and the resulting `targetSdk`. This decides how automatic the bedtime Bluetooth handling can be.
2. **Tag library:** read/write support and behaviour for all four formats; Opus writing; preservation of unknown frames and cover art; exact multi-genre representation written by TagLib# 2.3 in the owner's mp3 files (ID3v2.3 vs. 2.4, separator) so that files read back "in sync".
3. **Full-screen intent** for the airplane-mode trigger (§11.6) on the target Android version (may need a one-time user grant); fallback is the tap-to-open notification.
4. **Volume-key gestures with the screen off** (§13.5): depends on receiving media-volume change notifications in the background on the target Android version.
5. **Folder paths in old databases:** databases written by the [2019] generation may contain document-tree URIs instead of paths in `Folders.Folderpath`. If an imported folder path is not an existing directory, the folder manager must mark it and offer `"change path"` (directory picker) [NEW].
6. **Time zone for the tick conversion** (§5.3): the device zone at upgrade time is assumed to be the zone in which the events were recorded.
7. **External tagging app** (§14.10): whether "AutomaTag" is still wanted/installed; otherwise drop the button.
8. Deferred scope D-4 (§16): Sendspin / Home Assistant / Music Assistant integration to be specified separately.

---

## Appendix A — Where things are in the reference sources

Paths inside `original/enasa latest 2026.zip` → `enasa2/`:

| Topic | File(s) |
|---|---|
| Application hub, workflows (§9), file-operation lock | `App.cs` |
| Database, all queries | `logic/Keepa.cs` |
| File model, tag I/O, in-sync comparison | `logic/Mp3.cs`, `logic/FileAbstraction.cs` |
| Selector, share link | `logic/Mp3Kong.cs` |
| Title splitting, formatting helpers, view names | `static_helpers/Utils.cs` |
| Settings, queue/mix/device persistence | `logic/Conf.cs` |
| Player and queue | `logic/Playa.cs` |
| Tracker | `logic/Tracka.cs` |
| Mix | `logic/Mix.cs` |
| Bedtime | `logic/StateManaga.cs`, `ui/Sleepa.cs`, `logic/VolumeFada.cs` |
| Bluetooth | `logic/BluetoothHelpa.cs`, `logic/BluetoothDeviceConfig.cs`, `ui/BluetoothManaga.cs` |
| Receivers, media session | `logic/BroadcastReceiva.cs`, `logic/MediaSessionCallback.cs`, `logic/Observa.cs`, `ui/Preserva.cs` |
| Dialog primitives | `ui/FragDialog.cs`, `ui/IUserInteraction.cs`, `ui/UserInteractionAndroid.cs` |
| Screens | `ui/Enasa.cs` (main), `ui/FragPicka.cs` + `logic/ArrayAdapter*.cs`, `ui/Playlist.cs`, `ui/FragMixa.cs`, `ui/MixManaga.cs`, `ui/FolderManaga.cs`, `ui/ColorPicka.cs`, `ui/FragTagEdita.cs`, `ui/FragConflictResolva.cs`, `ui/FragMp3Compara.cs`, `ui/FragGenreChoosa.cs`, `ui/FragPlayeventsEdita.cs`, `ui/FragStats.cs`, `ui/Preferences.cs`, `ui/WebserverManaga.cs` (log viewer), `ui/FragImportFiles.cs` |
| Layouts, icons, colours | `Resources/layout/*.axml`, `Resources/mipmap-*`, `Resources/values/styles.xml` |
| Deferred (§16) | `logic/MqttClient.cs`, `logic/BigBrotha.cs`, `logic/Webserver.cs`, `ui/WebserverSession.cs` |
| Sample database | `lib/2020-04-06 095224_enasalib.db` (zip root) |

Older sources referred to: restructure/naming — `original/enasas.zip` → `enasa/app/src/main/java/enasa/enasa/Utils.java` (`buildFilename`), `Master.java` (`restructure`, `moveFile`, `checkAndInsert`); widget and custom notification, working TTS, full export, alarm receiver — `original/enasa.zip` → `enasa/enasa/Enasa.cs`, `WidgetProvida.cs`, `Singletons/Speaka.cs`, `Activities/ActivityFolderManaga.cs`, `BroadcastReceiva.cs`; default bedtime mixes — `original/2025-04-21 Enasa.zip` → `Enasa/Enasa.cs`; sleep statistics format — `original/enasas.zip` → `Enasa(linux)/sleepstatistics.txt`.

Working notes of the analysis (per source file, including details not repeated here) are in `analysis-notes/`.
