## FragPicka (library browser/picker; full-screen dialog; two modes: "for playlist" (ok button text "play") and "for Mp3Kongs" (returns FoldersMp3Kongs selection to caller e.g. Mixa/genre mix))
Layout top->bottom: count line ("12 artists" / "12 artists, 3 artists selected"), sticky-header list, [show: <view name> button | search(find) button] OR [search edit text "type to search" | clear (x) button], folder checkboxes row (one per folder, text+tint in folder color; hidden when only 1 folder), selection bar (only when something selected): unselect | select all | ok/play | find-edit-share button.
Show modes (Showmode: description, kind, groupedByArtist, groupedByAlbum, groupedByGenre, fullAlbums, incompleteAlbums):
 genres: "genres"
 artists: "artists" (all), "artists with full albums", "artists with loose mp3s"
 albums: "albums", "full albums", "incomplete albums"
 titles: "songs (by artist, album)", "songs (by artist)", "songs (by album)", "songs"
 ("songs (by genre)" only as drill-down from genre)
"show:" button -> choice dialog of modes with same kind; persists per kind (Conf ShowArtist/ShowAlbum/ShowTitle/ShowGenre); keeps the item near top (scroll to same Mp3Kong). Not allowed while items selected ("not allowed because items are selected") or inside a drill-down ("not allowed because inside a <Kind>").
Folder filter: checked foldernames persisted in Conf.FolderNames (';' joined) (global across views); changing not allowed during selection.
Search: tapping find shows search box + keyboard; text split by spaces into terms (AND); live update on each change; persisted per kind (SearchString*); clear button exits search mode. When opened with explicit search param uses that. Search and saved scroll pos only apply at top-level (no mp3Kong).
Scroll position persisted per kind (ScrollPos*) at ok/back/level-down.
Interaction: click on row when nothing selected = select it AND immediately "ok" (=> for playlist: App.mp3sForPlaylist(mp3s of selection, origin "picked by <Kind>") -> dialog new/insert/append if songs remain; if user cancels the selection is cleared); long-click = toggle selection (enter multi-select mode); in multi-select mode click toggles. Checkboxes shown on all rows in select mode. Level-down arrow button on a row (not in select mode) drills: artist -> that artist's albums view ("albums"); album-view row: artist kong -> titles by artist(,album); album kong -> titles by album (compilation) or by artist,album; genre -> "songs (by genre)". Back key pops one level; at top closes (returns empty result).
find-edit-share button: App.thisSong(user, mp3s of selection) (or current playing mp3 if selection empty).
dontSaveState => nothing persisted (used for related-songs / share-link / genre mix pickers).
Error if no folder configured: "set up a folder first".
### Picka list rows per view
- Artists: row line1 = artist (colored by folder color(s)), line2 = "{n} title(s) in {m} album(s)", level-down -> artist. No headers.
- Albums: sticky header per artist (bold; background ColorPickaHeaderBackground #f4f4f4): line1 = artist or "compilations" (artist ''), line2 "{n} title(s) in {m} album(s)"; header click selects all its albums; header level-down -> artist (not for compilations). Row: line1 = combineYearsAlbum ("1999 Album", "1999-2001 Album", "<nameless album>"), line2 "{n} title(s)", level-down -> album kong (artist may be '').
- Titles: sticky header depending on grouping: by artist+album: "artist - album|<nameless album>" / "{n} title(s)"; by artist: artist; by album: album or "<nameless album>"; by genre (drill-down): genre name; plain "songs" & search: no headers. Header click/long-click selects all titles under it. Row = row_song without path (genre, artist, "NN.  title" colored, "YYYY  album", duration, loaded/played/count-esteem).
- Genres: row line1 genre or "<no genre>", line2 "{n} song(s)", level-down -> songs by genre.
- When switching view mode the list scrolls to the best prefix match of the previously top-visible item (Utils.compare = common-prefix length, weighted artist>album>title).
