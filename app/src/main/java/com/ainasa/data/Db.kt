package com.ainasa.data

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Database
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase

// SPEC §5.1 schema version 2. Table and column names as in enasa.

@Entity(
    tableName = "Folders",
    indices = [Index(value = ["Foldername"], unique = true), Index(value = ["Folderpath"], unique = true)],
)
data class FolderE(
    @PrimaryKey(autoGenerate = true) @ColumnInfo(name = "FolderId") val folderId: Long = 0,
    @ColumnInfo(name = "Foldername", collate = ColumnInfo.NOCASE) val name: String,
    @ColumnInfo(name = "Folderpath") val path: String,
    @ColumnInfo(name = "Foldercolor") val color: Int,
)

@Entity(tableName = "Songs", indices = [Index(value = ["Artist", "TitleUni"], unique = true)])
data class SongE(
    @PrimaryKey(autoGenerate = true) @ColumnInfo(name = "SongId") val songId: Long = 0,
    @ColumnInfo(name = "Artist", collate = ColumnInfo.NOCASE) val artist: String,
    @ColumnInfo(name = "TitleUni", collate = ColumnInfo.NOCASE) val titleUni: String,
)

@Entity(
    tableName = "Files",
    foreignKeys = [
        ForeignKey(entity = FolderE::class, parentColumns = ["FolderId"], childColumns = ["FolderId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = SongE::class, parentColumns = ["SongId"], childColumns = ["SongId"]),
    ],
    indices = [
        Index(value = ["FolderId", "Filename"], unique = true),
        Index(value = ["SongId", "TitleFix", "Album"], unique = true),
        Index(value = ["SongId"], name = "idxFilesSong"),
        Index(value = ["Album"], name = "idxFilesAlbum"),
    ],
)
data class FileE(
    @PrimaryKey(autoGenerate = true) @ColumnInfo(name = "FileId") val fileId: Long = 0,
    @ColumnInfo(name = "FolderId") val folderId: Long,
    @ColumnInfo(name = "SongId") val songId: Long,
    @ColumnInfo(name = "Track") val track: Int,
    @ColumnInfo(name = "TitleFix", collate = ColumnInfo.NOCASE) val titleFix: String,
    @ColumnInfo(name = "Year") val year: Int,
    @ColumnInfo(name = "Album", collate = ColumnInfo.NOCASE) val album: String,
    @ColumnInfo(name = "Duration") val duration: Double,
    @ColumnInfo(name = "Filename") val filename: String,
)

@Entity(tableName = "Genres", indices = [Index(value = ["Genre"], unique = true)])
data class GenreE(
    @PrimaryKey(autoGenerate = true) @ColumnInfo(name = "GenreId") val genreId: Long = 0,
    @ColumnInfo(name = "Genre", collate = ColumnInfo.NOCASE) val genre: String,
)

@Entity(
    tableName = "GenresFiles",
    foreignKeys = [
        ForeignKey(entity = GenreE::class, parentColumns = ["GenreId"], childColumns = ["GenreId"]),
        ForeignKey(entity = FileE::class, parentColumns = ["FileId"], childColumns = ["FileId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index(value = ["FileId", "GenreId"], unique = true), Index(value = ["GenreId"], name = "idxGenresFilesGenre")],
)
data class GenresFilesE(
    @PrimaryKey(autoGenerate = true) @ColumnInfo(name = "GenresFilesId") val id: Long = 0,
    @ColumnInfo(name = "GenreId") val genreId: Long,
    @ColumnInfo(name = "FileId") val fileId: Long,
)

@Entity(
    tableName = "Playevents",
    foreignKeys = [ForeignKey(entity = SongE::class, parentColumns = ["SongId"], childColumns = ["SongId"])],
    indices = [Index(value = ["SongId", "Date"], name = "idxPlayeventsSong")],
)
data class PlayeventE(
    @PrimaryKey(autoGenerate = true) @ColumnInfo(name = "PlayeventId") val id: Long = 0,
    @ColumnInfo(name = "SongId") val songId: Long,
    @ColumnInfo(name = "Date") val date: Long,
    @ColumnInfo(name = "Percentage") val percentage: Int,
)

@Entity(tableName = "Mixes", indices = [Index(value = ["Name"], unique = true)])
data class MixE(
    @PrimaryKey(autoGenerate = true) @ColumnInfo(name = "MixId") val id: Long = 0,
    @ColumnInfo(name = "Name") val name: String,
    @ColumnInfo(name = "Json") val json: String,
)

@Entity(tableName = "GenreMixes")
data class GenreMixE(
    @PrimaryKey @ColumnInfo(name = "Name") val name: String,
    @ColumnInfo(name = "Json") val json: String,
)

@Entity(tableName = "BtDevices")
data class BtDeviceE(
    @PrimaryKey @ColumnInfo(name = "Address") val address: String,
    @ColumnInfo(name = "Json") val json: String,
)

@Entity(
    tableName = "ApprovedDuplicates",
    foreignKeys = [ForeignKey(entity = FileE::class, parentColumns = ["FileId"], childColumns = ["FileId"], onDelete = ForeignKey.CASCADE)],
)
data class ApprovedDuplicateE(
    @PrimaryKey @ColumnInfo(name = "FileId") val fileId: Long,
)

@Entity(tableName = "SleepLog")
data class SleepLogE(
    @PrimaryKey(autoGenerate = true) @ColumnInfo(name = "SleepLogId") val id: Long = 0,
    @ColumnInfo(name = "BedtimeStart") val bedtimeStart: Long,
    @ColumnInfo(name = "AsleepAt") val asleepAt: Long? = null,
    @ColumnInfo(name = "AlarmAt") val alarmAt: Long? = null,
    @ColumnInfo(name = "AwakeAt") val awakeAt: Long? = null,
    @ColumnInfo(name = "EndReason") val endReason: String? = null,
)

@Database(
    entities = [
        FolderE::class, SongE::class, FileE::class, GenreE::class, GenresFilesE::class, PlayeventE::class,
        MixE::class, GenreMixE::class, BtDeviceE::class, ApprovedDuplicateE::class, SleepLogE::class,
    ],
    version = 2,
    exportSchema = false,
)
abstract class AinasaDb : RoomDatabase() {
    val sql: SupportSQLiteDatabase get() = openHelper.writableDatabase

    companion object {
        const val NAME = "ainasalib.db"

        fun open(ctx: Context, name: String = NAME): AinasaDb =
            Room.databaseBuilder(ctx, AinasaDb::class.java, name)
                .setJournalMode(JournalMode.TRUNCATE) // a single file: simple backups and restores
                .addCallback(object : Callback() {
                    override fun onOpen(db: SupportSQLiteDatabase) {
                        db.execSQL("PRAGMA foreign_keys=ON")
                    }
                })
                .build()
    }
}
