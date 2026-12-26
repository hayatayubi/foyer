package com.hayatayubi.foyer

import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.InputStream

/** Just enough Protocol Buffers for Google's push connection, instead of a whole library. */
class Proto private constructor(private val fields: Map<Int, List<Any>>) {
    fun long(field: Int) = fields[field]?.last() as? Long
    fun bytes(field: Int) = fields[field]?.last() as? ByteArray
    fun text(field: Int) = bytes(field)?.let { String(it) }
    fun messages(field: Int) = fields[field].orEmpty().filterIsInstance<ByteArray>().map(::read)

    class Writer {
        private val out = ByteArrayOutputStream()

        fun int(field: Int, value: Long) { varint(out, field.toLong() shl 3); varint(out, value) }
        fun int(field: Int, value: Int) = int(field, value.toLong())
        fun bool(field: Int, value: Boolean) = int(field, if (value) 1 else 0)
        fun fixed64(field: Int, value: Long) {
            varint(out, (field.toLong() shl 3) or 1)
            for (i in 0..7) out.write((value ushr (8 * i)).toInt())
        }
        fun bytes(field: Int, value: ByteArray) {
            varint(out, (field.toLong() shl 3) or 2)
            varint(out, value.size.toLong())
            out.write(value, 0, value.size)
        }
        fun text(field: Int, value: String) = bytes(field, value.toByteArray())
        fun message(field: Int, block: Writer.() -> Unit) = bytes(field, write(block))
        fun done(): ByteArray = out.toByteArray()
    }

    companion object {
        fun write(block: Writer.() -> Unit) = Writer().apply(block).done()

        /** One message as it goes over the push connection: its type, its size, then itself. */
        fun frame(tag: Int, body: ByteArray): ByteArray = ByteArrayOutputStream().apply {
            write(tag)
            varint(this, body.size.toLong())
            write(body, 0, body.size)
        }.toByteArray()

        fun read(data: ByteArray): Proto {
            val fields = mutableMapOf<Int, MutableList<Any>>()
            val input = data.inputStream()
            while (input.available() > 0) {
                val key = varint(input)
                val value: Any? = when ((key and 7).toInt()) {
                    0 -> varint(input)
                    1 -> exactly(input, 8).foldIndexed(0L) { i, sum, b -> sum or ((b.toLong() and 0xff) shl (8 * i)) }
                    2 -> exactly(input, varint(input).toInt())
                    5 -> { exactly(input, 4); null }
                    else -> throw EOFException("Not a message")
                }
                if (value != null) fields.getOrPut((key ushr 3).toInt()) { mutableListOf() } += value
            }
            return Proto(fields)
        }

        fun varint(input: InputStream): Long {
            var value = 0L
            for (shift in 0..63 step 7) {
                val b = input.read()
                if (b < 0) throw EOFException()
                value = value or ((b.toLong() and 0x7f) shl shift)
                if (b and 0x80 == 0) return value
            }
            throw EOFException("Not a number")
        }

        fun exactly(input: InputStream, size: Int): ByteArray {
            if (size !in 0..1_000_000) throw EOFException("Too big: $size")
            val data = ByteArray(size)
            var done = 0
            while (done < size) {
                val n = input.read(data, done, size - done)
                if (n < 0) throw EOFException()
                done += n
            }
            return data
        }

        private fun varint(out: ByteArrayOutputStream, value: Long) {
            var rest = value
            while (rest and 0x7f.inv() != 0L) {
                out.write((rest.toInt() and 0x7f) or 0x80)
                rest = rest ushr 7
            }
            out.write(rest.toInt())
        }
    }
}
