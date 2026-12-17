package com.deepak.videolibrary.server

import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CodingErrorAction

// A password as characters and as UTF-8 bytes without a String on the way: a String can't be wiped, these arrays can.

/** [chars] as UTF-8 in an array of its own; nothing else keeps a copy. [chars] stays as it is. */
internal fun utf8Bytes(chars: CharArray): ByteArray {
    val encoder = Charsets.UTF_8.newEncoder()
        .onMalformedInput(CodingErrorAction.REPLACE).onUnmappableCharacter(CodingErrorAction.REPLACE)
    val room = ByteArray((chars.size * encoder.maxBytesPerChar()).toInt())
    try {
        val out = ByteBuffer.wrap(room)
        encoder.encode(CharBuffer.wrap(chars), out, true)
        encoder.flush(out)
        return room.copyOf(out.position())
    } finally {
        room.fill(0)
    }
}

/** UTF-8 [bytes] as characters in an array of their own; nothing else keeps a copy. [bytes] stay as they are. */
internal fun utf8Chars(bytes: ByteArray): CharArray {
    val decoder = Charsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPLACE).onUnmappableCharacter(CodingErrorAction.REPLACE)
    val room = CharArray((bytes.size * decoder.maxCharsPerByte()).toInt())
    try {
        val out = CharBuffer.wrap(room)
        decoder.decode(ByteBuffer.wrap(bytes), out, true)
        decoder.flush(out)
        return room.copyOf(out.position())
    } finally {
        room.fill('\u0000')
    }
}
