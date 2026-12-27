package hag1987haaa.pebble.iron.util.fit

/**
 * Minimal reader for Garmin FIT activity files (as written by Bryton, Garmin, Wahoo,
 * iGPSPORT, Magene and most other bike computers and watches).
 *
 * It decodes the record structure only: definition messages, data messages, compressed
 * timestamp headers and developer fields (skipped). Field meaning is left to
 * [FitActivityReader]. Arrays keep their first element, which is all an activity import
 * needs. Invalid (unset) values are dropped, so a missing field simply is not in the map.
 */
object FitDecoder {

    /** Seconds between the Unix epoch and the FIT epoch (1989-12-31T00:00:00Z). */
    const val FIT_EPOCH_OFFSET_SECONDS = 631_065_600L

    const val FIELD_TIMESTAMP = 253

    class FitFormatException(message: String) : Exception(message)

    class Message(val globalNumber: Int, val fields: Map<Int, Any>) {
        fun long(field: Int): Long? = fields[field] as? Long
        fun int(field: Int): Int? = long(field)?.toInt()
        fun double(field: Int): Double? = when (val v = fields[field]) {
            is Long -> v.toDouble()
            is Double -> v
            else -> null
        }
        fun string(field: Int): String? = fields[field] as? String
        /** FIT timestamp (seconds since the FIT epoch) as Unix seconds. */
        fun unixSeconds(field: Int = FIELD_TIMESTAMP): Long? = long(field)?.let { it + FIT_EPOCH_OFFSET_SECONDS }
    }

    private class FieldDef(val number: Int, val size: Int, val baseType: Int)

    private class Definition(
        val globalNumber: Int,
        val bigEndian: Boolean,
        val fields: List<FieldDef>,
        val developerBytes: Int,
    ) {
        val size: Int = fields.sumOf { it.size } + developerBytes
    }

    /** True when [bytes] starts with a FIT file header. */
    fun isFit(bytes: ByteArray): Boolean {
        if (bytes.size < 12) return false
        val headerSize = bytes[0].toInt() and 0xFF
        if (headerSize != 12 && headerSize != 14) return false
        return bytes[8] == '.'.code.toByte() && bytes[9] == 'F'.code.toByte() &&
            bytes[10] == 'I'.code.toByte() && bytes[11] == 'T'.code.toByte()
    }

    /**
     * Decodes every message in the file, in file order. A truncated file (for example one
     * copied while still being written) yields the messages that were complete.
     */
    fun decode(bytes: ByteArray): List<Message> {
        if (!isFit(bytes)) throw FitFormatException("Not a FIT file")
        val headerSize = bytes[0].toInt() and 0xFF
        val dataSize = u32le(bytes, 4)
        val dataEnd = if (dataSize <= 0L) {
            bytes.size - 2
        } else {
            (headerSize + dataSize).coerceAtMost(bytes.size.toLong()).toInt()
        }

        val definitions = arrayOfNulls<Definition>(16)
        val out = ArrayList<Message>()
        var pos = headerSize
        var lastTimestamp: Long? = null

        while (pos < dataEnd) {
            val header = bytes[pos].toInt() and 0xFF
            pos++
            if (header and 0x80 != 0) {
                // Compressed timestamp header: local type in bits 5-6, time offset in bits 0-4.
                val def = definitions[(header shr 5) and 0x03] ?: break
                if (pos + def.size > dataEnd) break
                val fields = readFields(bytes, pos, def)
                pos += def.size
                val last = lastTimestamp
                if (last != null) {
                    val offset = (header and 0x1F).toLong()
                    var ts = (last and 0x1FL.inv()) + offset
                    if (offset < (last and 0x1FL)) ts += 0x20
                    lastTimestamp = ts
                    fields[FIELD_TIMESTAMP] = ts
                }
                out.add(Message(def.globalNumber, fields))
            } else if (header and 0x40 != 0) {
                val hasDeveloperData = header and 0x20 != 0
                val local = header and 0x0F
                if (pos + 5 > dataEnd) break
                pos++ // reserved
                val bigEndian = (bytes[pos].toInt() and 0xFF) == 1
                pos++
                val global = if (bigEndian) {
                    ((bytes[pos].toInt() and 0xFF) shl 8) or (bytes[pos + 1].toInt() and 0xFF)
                } else {
                    (bytes[pos].toInt() and 0xFF) or ((bytes[pos + 1].toInt() and 0xFF) shl 8)
                }
                pos += 2
                val count = bytes[pos].toInt() and 0xFF
                pos++
                if (pos + count * 3 > dataEnd) break
                val fields = (0 until count).map { i ->
                    val p = pos + i * 3
                    FieldDef(bytes[p].toInt() and 0xFF, bytes[p + 1].toInt() and 0xFF, bytes[p + 2].toInt() and 0xFF)
                }
                pos += count * 3
                var developerBytes = 0
                if (hasDeveloperData) {
                    if (pos >= dataEnd) break
                    val devCount = bytes[pos].toInt() and 0xFF
                    pos++
                    if (pos + devCount * 3 > dataEnd) break
                    for (i in 0 until devCount) developerBytes += bytes[pos + i * 3 + 1].toInt() and 0xFF
                    pos += devCount * 3
                }
                definitions[local] = Definition(global, bigEndian, fields, developerBytes)
            } else {
                val def = definitions[header and 0x0F] ?: throw FitFormatException("Data message before its definition")
                if (pos + def.size > dataEnd) break
                val fields = readFields(bytes, pos, def)
                pos += def.size
                (fields[FIELD_TIMESTAMP] as? Long)?.let { lastTimestamp = it }
                out.add(Message(def.globalNumber, fields))
            }
        }
        return out
    }

    private fun readFields(bytes: ByteArray, start: Int, def: Definition): MutableMap<Int, Any> {
        val map = HashMap<Int, Any>(def.fields.size * 2)
        var p = start
        for (f in def.fields) {
            readValue(bytes, p, f.size, f.baseType, def.bigEndian)?.let { map[f.number] = it }
            p += f.size
        }
        return map
    }

    private fun readValue(bytes: ByteArray, pos: Int, size: Int, baseType: Int, bigEndian: Boolean): Any? {
        val type = baseType and 0x1F
        if (type == 7) { // string, NUL terminated
            var end = pos
            while (end < pos + size && bytes[end] != 0.toByte()) end++
            return if (end == pos) null else bytes.decodeToString(pos, end)
        }
        val width = when (type) {
            0, 1, 2, 10, 13 -> 1
            3, 4, 11 -> 2
            5, 6, 8, 12 -> 4
            9, 14, 15, 16 -> 8
            else -> return null
        }
        if (size < width) return null
        var raw = 0L
        for (i in 0 until width) {
            val b = bytes[if (bigEndian) pos + i else pos + width - 1 - i].toLong() and 0xFF
            raw = (raw shl 8) or b
        }
        return when (type) {
            0, 2, 13 -> raw.takeIf { it != 0xFFL }
            1 -> raw.takeIf { it != 0x7FL }?.let { it.toByte().toLong() }
            3 -> raw.takeIf { it != 0x7FFFL }?.let { it.toShort().toLong() }
            4 -> raw.takeIf { it != 0xFFFFL }
            5 -> raw.takeIf { it != 0x7FFF_FFFFL }?.let { it.toInt().toLong() }
            6 -> raw.takeIf { it != 0xFFFF_FFFFL }
            10, 11, 12, 16 -> raw.takeIf { it != 0L }
            14 -> raw.takeIf { it != Long.MAX_VALUE }
            15 -> raw.takeIf { it != -1L }
            8 -> Float.fromBits(raw.toInt()).takeIf { !it.isNaN() }?.toDouble()
            9 -> Double.fromBits(raw).takeIf { !it.isNaN() }
            else -> null
        }
    }

    private fun u32le(bytes: ByteArray, pos: Int): Long =
        (bytes[pos].toLong() and 0xFF) or
            ((bytes[pos + 1].toLong() and 0xFF) shl 8) or
            ((bytes[pos + 2].toLong() and 0xFF) shl 16) or
            ((bytes[pos + 3].toLong() and 0xFF) shl 24)
}
