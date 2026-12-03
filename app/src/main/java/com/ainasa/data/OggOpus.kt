package com.ainasa.data

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Reads and writes the comment header (OpusTags) of Ogg Opus files; jaudiotagger has no Opus support. */
object OggOpus {
    class Page(
        val headerType: Int, val granule: Long, val serial: Int, var seq: Int,
        val segments: IntArray, val data: ByteArray, val offset: Long, val size: Int,
    )

    class Tags(val vendor: String, val comments: List<Pair<String, String>>, val trailing: ByteArray, val duration: Double)

    private fun readPage(f: RandomAccessFile, pos: Long): Page? {
        if (pos + 27 > f.length()) return null
        f.seek(pos)
        val h = ByteArray(27)
        f.readFully(h)
        if (h[0] != 'O'.code.toByte() || h[1] != 'g'.code.toByte() || h[2] != 'g'.code.toByte() || h[3] != 'S'.code.toByte()) return null
        val bb = ByteBuffer.wrap(h).order(ByteOrder.LITTLE_ENDIAN)
        val type = h[5].toInt() and 0xff
        val granule = bb.getLong(6)
        val serial = bb.getInt(14)
        val seq = bb.getInt(18)
        val n = h[26].toInt() and 0xff
        val segs = ByteArray(n)
        f.readFully(segs)
        val seg = IntArray(n) { segs[it].toInt() and 0xff }
        val len = seg.sum()
        val data = ByteArray(len)
        f.readFully(data)
        return Page(type, granule, serial, seq, seg, data, pos, 27 + n + len)
    }

    /** reads pages until [count] packets are complete; returns the packets and the offset after their last page */
    private fun readPackets(f: RandomAccessFile, count: Int): Pair<List<ByteArray>, Pair<Long, Int>> {
        val packets = ArrayList<ByteArray>()
        var cur = ByteArrayOutputStream()
        var pos = 0L
        var lastSeq = 0
        while (packets.size < count) {
            val p = readPage(f, pos) ?: throw IllegalStateException("not an ogg file / truncated header")
            var o = 0
            for (s in p.segments) {
                cur.write(p.data, o, s)
                o += s
                if (s < 255) {
                    packets.add(cur.toByteArray()); cur = ByteArrayOutputStream()
                }
            }
            pos += p.size
            lastSeq = p.seq
        }
        if (packets.size != count) throw IllegalStateException("comment header does not end on a page boundary")
        return packets to (pos to lastSeq)
    }

    private fun lastGranule(f: RandomAccessFile): Long {
        val len = f.length()
        val chunk = minOf(len, 65_536L + 27)
        val buf = ByteArray(chunk.toInt())
        f.seek(len - chunk)
        f.readFully(buf)
        for (i in buf.size - 27 downTo 0) {
            if (buf[i] == 'O'.code.toByte() && buf[i + 1] == 'g'.code.toByte() && buf[i + 2] == 'g'.code.toByte() && buf[i + 3] == 'S'.code.toByte()) {
                return ByteBuffer.wrap(buf, i + 6, 8).order(ByteOrder.LITTLE_ENDIAN).long
            }
        }
        return 0
    }

    fun read(file: File): Tags = RandomAccessFile(file, "r").use { f ->
        val (packets, _) = readPackets(f, 2)
        val head = packets[0]
        if (String(head, 0, 8, Charsets.US_ASCII) != "OpusHead") throw IllegalStateException("not an opus file")
        val preSkip = ByteBuffer.wrap(head, 10, 2).order(ByteOrder.LITTLE_ENDIAN).short.toInt() and 0xffff
        val t = packets[1]
        if (String(t, 0, 8, Charsets.US_ASCII) != "OpusTags") throw IllegalStateException("no OpusTags")
        val bb = ByteBuffer.wrap(t).order(ByteOrder.LITTLE_ENDIAN)
        bb.position(8)
        val vl = bb.int
        val vendor = String(t, bb.position(), vl, Charsets.UTF_8)
        bb.position(bb.position() + vl)
        val n = bb.int
        val comments = ArrayList<Pair<String, String>>()
        repeat(n) {
            val l = bb.int
            val s = String(t, bb.position(), l, Charsets.UTF_8)
            bb.position(bb.position() + l)
            val i = s.indexOf('=')
            if (i > 0) comments.add(s.substring(0, i) to s.substring(i + 1))
        }
        val trailing = t.copyOfRange(bb.position(), t.size)
        val g = lastGranule(f)
        Tags(vendor, comments, trailing, maxOf(0.0, (g - preSkip) / 48000.0))
    }

    private fun buildTags(vendor: String, comments: List<Pair<String, String>>, trailing: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        fun int(v: Int) = out.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v).array())
        out.write("OpusTags".toByteArray(Charsets.US_ASCII))
        val vb = vendor.toByteArray(Charsets.UTF_8)
        int(vb.size); out.write(vb)
        int(comments.size)
        for ((k, v) in comments) {
            val b = "$k=$v".toByteArray(Charsets.UTF_8)
            int(b.size); out.write(b)
        }
        out.write(trailing)
        return out.toByteArray()
    }

    private val crcTable = IntArray(256).also { t ->
        for (i in 0 until 256) {
            var r = i shl 24
            repeat(8) { r = if (r and 0x80000000.toInt() != 0) (r shl 1) xor 0x04c11db7 else r shl 1 }
            t[i] = r
        }
    }

    private fun crc(b: ByteArray): Int {
        var c = 0
        for (x in b) c = (c shl 8) xor crcTable[((c ushr 24) xor (x.toInt() and 0xff)) and 0xff]
        return c
    }

    private fun pageBytes(headerType: Int, granule: Long, serial: Int, seq: Int, segs: IntArray, data: ByteArray): ByteArray {
        val b = ByteBuffer.allocate(27 + segs.size + data.size).order(ByteOrder.LITTLE_ENDIAN)
        b.put("OggS".toByteArray(Charsets.US_ASCII)); b.put(0); b.put(headerType.toByte()); b.putLong(granule)
        b.putInt(serial); b.putInt(seq); b.putInt(0); b.put(segs.size.toByte())
        for (s in segs) b.put(s.toByte())
        b.put(data)
        val a = b.array()
        val c = crc(a)
        ByteBuffer.wrap(a).order(ByteOrder.LITTLE_ENDIAN).putInt(22, c)
        return a
    }

    /** replaces the comments; everything else (vendor, binary trailing data, audio) is kept */
    fun write(file: File, comments: List<Pair<String, String>>) {
        val tmp = File(file.parentFile, file.name + ".ainasa.tmp")
        RandomAccessFile(file, "r").use { f ->
            val first = readPage(f, 0) ?: throw IllegalStateException("not an ogg file")
            val (packets, end) = readPackets(f, 2)
            val (afterHeader, lastHeaderSeq) = end
            val t0 = read(file)
            val tags = buildTags(t0.vendor, comments, t0.trailing)
            // lacing of the new packet
            val lacing = ArrayList<Int>()
            var rest = tags.size
            while (rest >= 255) {
                lacing.add(255); rest -= 255
            }
            lacing.add(rest)
            tmp.outputStream().buffered().use { out ->
                // page 0 (OpusHead) unchanged
                f.seek(0)
                val p0 = ByteArray(first.size)
                f.readFully(p0)
                out.write(p0)
                var seq = first.seq + 1
                var off = 0
                var li = 0
                var cont = false
                while (li < lacing.size) {
                    val n = minOf(255, lacing.size - li)
                    val segs = IntArray(n) { lacing[li + it] }
                    val len = segs.sum()
                    out.write(pageBytes(if (cont) 1 else 0, 0, first.serial, seq, segs, tags.copyOfRange(off, off + len)))
                    cont = segs.last() == 255
                    off += len; li += n; seq++
                }
                val delta = (seq - 1) - lastHeaderSeq
                var pos = afterHeader
                if (delta == 0) {
                    f.seek(pos)
                    val buf = ByteArray(1 shl 16)
                    while (true) {
                        val r = f.read(buf)
                        if (r <= 0) break
                        out.write(buf, 0, r)
                    }
                } else {
                    while (true) {
                        val p = readPage(f, pos) ?: break
                        out.write(pageBytes(p.headerType, p.granule, p.serial, if (p.serial == first.serial) p.seq + delta else p.seq, p.segments, p.data))
                        pos += p.size
                    }
                }
                check(packets.size == 2)
            }
        }
        if (!tmp.renameTo(file)) {
            tmp.copyTo(file, overwrite = true)
            tmp.delete()
        }
    }
}
