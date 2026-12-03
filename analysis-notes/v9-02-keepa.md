## Keepa.cs (SQLite "enasalib.db", version 1, no upgrade path; reset() drops & recreates)
Tables:
- Folders(FolderId pk, Foldername text unique nocase, Folderpath text unique, Foldercolor int ARGB)
- Songs(SongId pk, Artist text nocase, TitleUni text nocase, UNIQUE(Artist, TitleUni))
- Files(FileId pk, FolderId fk, SongId fk, Track int, TitleFix text nocase, Year int, Album text nocase, Duration real (sec), Filename text unique [relative path below folder path, incl. subdirs], UNIQUE(SongId, TitleFix, Album))
- Genres(GenreId pk, Genre text unique nocase); GenresFiles(GenresFilesId pk, GenreId, FileId)  (n:m; note typo FK "File")
- Playevents(PlayeventId pk, SongId fk, Date int [.NET DateTime.Ticks local time!], Percentage int 0..100)
- Locations(LocationId pk, Date, Longitude real, Latitude real, Altitude int, Bearing int)  (unused in keepa code so far - check Tracka)
- VIEW Mp3s: Artist, Track, TitleUni, TitleFix, Year, Album, GROUP_CONCAT(Genre,'  ') AS Genre (multi-genre joined by TWO SPACES), Duration, Foldername, Folderpath, Filename, Foldercolor, FolderId, FileId.
Constants: playEventLimit_=84. Primary folder name: "library" (getPrimaryFoldername hardcoded).
Play info per SONG (shared by all files of song): loadDate=min(Date), playDate=max(Date), playCount=count, **Esteem = round((avg(Percentage) + 100*count(Percentage>84)/count)/2)** (0 if none).
Orderings: "Artist UNICODE, Year, Album UNICODE, Track, TitleUni UNICODE, TitleFix UNICODE" ; album variant w/o artist.
Folders: insertFolder(name, path(ensured trailing '/'), color): name non-empty, no '/', unique; paths must not nest (neither prefix of other). updateFolderByName(name, newName?, newColor if alpha>0). deleteRowFolder deletes Files rows of folder then folder (songs/playevents remain!). splitFolderPathFilename(fullPath) -> folder whose path is prefix + relative filename.
Songs: getSongIdOrInsert; deleteRowSong; getSongsWithMiltiplefiles (songs having >1 file).
Files: insertFile(...) -> song get/insert, file row, setGenres(fileId, genre string split by "  " (two spaces)) (delete+insert GenresFiles; Genres auto-inserted, never garbage-collected). deleteRowFile; updateDuration; updateFolderAndFilename (move).
updateMp3(mp3, songAffected): genres; Track/TitleFix/Year/Album; if songAffected: if target song exists: file->new song, ALL playevents of old song -> new song, ALL other files of old song -> new song, delete old song (merge); else rename the old Songs row (artist/titleUni) (so all files of that song follow).
Playevents: bulk insert; getPlayevents(song); getLastPlayevent; updatePlayevent(identified by date+percentage+song); deletePlayevent; deleteAll; removeFuturePlayevents (hack: deletes future-dated events only for one hard-coded song; else no-op); getEsteemHistogram(): count per Percentage 0..100 (int[101]).
Queries (all filtered by list of foldernames = "views restricted to selected folders"; null => all):
- getMp3s / getMp3sWithPlayInfo(foldernames, Mp3Kongs): groups kongs by Kind and chunks (999 params, 333 for Genre); Kinds: Artist (Artist IN), Album ("Artist - Album" nocase IN, or Album IN when artist empty = compilation/any artist), Title ("Artist - Album - TitleUni TitleFix"), Song ("Artist - TitleUni"), All, Genre (files having that genre). Ordered Artist,Year,Album,Track,Title (Album kind: Year,Album,Track,Title).
- getArtistsCursor(folders, fullAlbums, incompleteAlbums): columns Artist, AlbumCount(distinct Album), Mp3Count, Foldercolor (GROUP_CONCAT DISTINCT colors as comma string). "Full album" heuristic: per (Artist, Album): **2*Mp3Count > max(Track) AND Mp3Count > 4**. fullAlbums only => artists having >=1 full album; incompleteAlbums only => artists having none; both => all.
- getArtistsCursor(folders, searchStrings): Artist LIKE %term% AND...
- getAlbumsCursor(folders, artist, full, incomplete): by artist: Artist, Year(GROUP_CONCAT distinct), Album, Mp3Count, colors ordered Year, Album. Else all albums: compilation detection: group per (Artist,Album); groups with Mp3Count<4 merged by Album name only (=> various artists => Artist ''), else by "Artist Album"; full: 2*Mp3Count>TrackMax && Mp3Count>4; incomplete: complement. Order Artist, Year, Album.
- getAlbumsCursor(folders, search): ((Artist LIKE term AND Album != '') OR Album LIKE term) AND..., grouped by Album; Artist '' if >1 artists.
- hasAlbums(artist): count(distinct Album) > 1. isAlbumCompilation(album): count(distinct Artist) with that album > 1. getAlbum(artist, album)/getAlbum(album)/getArtist(artist): return stored spelling (nocase match) or null.
- getTitlesCursor(folders, groupedByArtist, groupedByAlbum, mp3Kong): columns Artist, Track, TitleUni, TitleFix, Year, Album, Genre, Duration, Foldername, Folderpath, Filename, Foldercolor, LoadDate, PlayDate, PlayCount, Esteem. With kong (Artist/Album/Title/Genre/Song) filter; without kong order by: both => Artist,Year,Album,Track,Title; byArtist or byAlbum only => Album,Track,Artist,Title; neither => TitleUni,TitleFix.
- getTitlesCursor(folders, search): each term: Artist|Album|TitleUni|TitleFix LIKE %term% (AND across terms), order Artist, Album, Track, Title. (String concat SQL => injection/quote bugs in artist/album/genre search: terms not escaped except titles.)
- getTitlesCount(folders, kong|search, out colors[]) -> count + distinct folder colors.
- getGenresCursor(folders): Genre, Mp3Count, colors; search variant filters by Artist LIKE (bug? searches artist not genre).
- getGenres(): all genre names ordered.
Counts: getFileCount, getSongCount, getArtistsCount, getPlayeventCount, getFolderCount, getMp3CountBy{Artist, ArtistAlbum, ArtistTitleUni, Album}.
Mp3 ctor from row: (genre, artist, track, titleUni, titleFix, year, album, duration, foldername, folderpath, filename, foldercolor, loadDate, playDate, playCount, esteem).
Rewrite notes: no transactions, no indices, string-built SQL, cursors leaked, all on caller thread; DB location = app private db dir.
