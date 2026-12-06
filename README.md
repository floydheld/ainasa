# ainasa

An Android music player for a local library of audio files, built around listening history. It is the Kotlin rewrite of *enasa*, a player kept since 2006 (Java, then Xamarin/C#); [SPEC.md](SPEC.md) describes it in full.

- Library of folders on the phone (MP3, FLAC, Ogg Vorbis, Opus, M4A), tags read and written, genres as free mood tags
- Every play is recorded: when, and how much of the song was heard; songs are picked by play count, last play, load date and esteem
- Mixes: saved selections of folders, genres and sort rules that fill the queue
- Statistics: totals, latest plays, lifelines per song, calendar and clock views
- Bedtime: a lullaby that fades out, a sleep log, and an alarm that fades music in, optionally on a Bluetooth speaker
- Home screen widget and a notification in the widget's layout that works on the lock screen; headset, Bluetooth, car and watch controls
- A full backup in one file (library, play history, mixes, devices, sleep log, settings and queue) that a new installation restores in one tap
- Imports enasa's database, play history and backups

Needs Android 12 or newer and access to all files (to read and tag the library).

## Install

With [Obtainium](https://obtainium.imranr.dev): add `https://github.com/floydheld/ainasa`. It installs the APK from the [releases](https://github.com/floydheld/ainasa/releases) and keeps it up to date.

The APKs are signed with the app's own key, SHA-256 fingerprint:
`B9:2D:D0:98:54:BD:6D:A6:2A:BA:6C:A9:6B:1D:82:E5:54:B0:DE:31:35:DE:3B:E4:81:00:4C:5C:87:9B:3E:CB`

## Build

`./gradlew assembleRelease` builds an unsigned APK, `./gradlew assembleDebug` one signed with your debug key. `./gradlew test` runs the unit tests.

Releases: `./release.sh` (tags the version, checks the APK's version and key, makes the GitHub release).

## Licence

[GPL-3.0](LICENSE).
