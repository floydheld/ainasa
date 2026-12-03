package com.ainasa.data

import java.io.File
import java.io.IOException

object FileOps {
    /** audio files below [dir], relative paths, sorted */
    fun listAudio(dir: File, cancelled: () -> Boolean = { false }): List<String> {
        val out = ArrayList<String>()
        val base = dir.absolutePath.trimEnd('/') + "/"
        fun walk(d: File) {
            if (cancelled()) return
            val list = d.listFiles() ?: return
            for (f in list) {
                if (f.isDirectory) {
                    if (!f.name.startsWith(".")) walk(f)
                } else if (TagIO.isAudio(f.name)) out.add(f.absolutePath.removePrefix(base))
            }
        }
        walk(dir)
        out.sort()
        return out
    }

    /** moves a file, creating directories; across volumes copy + verify + delete (SPEC §9.7) */
    fun move(from: File, to: File) {
        to.parentFile?.mkdirs()
        if (to.exists()) throw IOException("destination exists: $to")
        if (from.renameTo(to)) return
        from.copyTo(to)
        if (to.length() != from.length()) {
            to.delete()
            throw IOException("copy of $from is incomplete")
        }
        if (!from.delete()) throw IOException("could not delete $from after copying")
    }

    /** rename that also works for case-only changes */
    fun rename(from: File, to: File) {
        if (from.path == to.path) return
        to.parentFile?.mkdirs()
        if (from.path.equals(to.path, ignoreCase = true)) {
            val tmp = File(from.parentFile, from.name + ".ainasa-rename")
            if (!from.renameTo(tmp)) throw IOException("cannot rename $from")
            if (!tmp.renameTo(to)) {
                tmp.renameTo(from)
                throw IOException("cannot rename $from to $to")
            }
            return
        }
        if (to.exists()) throw IOException("destination exists: $to")
        move(from, to)
    }

    /** "file.mp3" -> "file+.mp3" */
    fun plusName(path: String): String {
        val slash = path.lastIndexOf('/')
        val dot = path.lastIndexOf('.')
        return if (dot > slash) path.substring(0, dot) + "+" + path.substring(dot) else "$path+"
    }

    /** recursively removes empty directories below (not including) [dir]; returns how many */
    fun deleteEmptyDirs(dir: File): Int {
        var n = 0
        fun walk(d: File): Boolean {
            val list = d.listFiles() ?: return false
            var empty = true
            for (f in list) {
                if (f.isDirectory) {
                    if (walk(f)) {
                        if (f.delete()) n++ else empty = false
                    } else empty = false
                } else empty = false
            }
            return empty
        }
        walk(dir)
        return n
    }
}
