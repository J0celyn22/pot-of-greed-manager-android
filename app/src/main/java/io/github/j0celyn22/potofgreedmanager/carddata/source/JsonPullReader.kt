package io.github.j0celyn22.potofgreedmanager.carddata.source

import java.io.Reader

class JsonFormatException(message: String) : Exception(message)

enum class JsonToken { BEGIN_OBJECT, END_OBJECT, BEGIN_ARRAY, END_ARRAY, NAME, STRING, NUMBER, BOOLEAN, NULL, END_DOCUMENT }

/**
 * A pull parser for JSON that never builds the document in memory (cardinfo.json is about 20 MB; the tree reader
 * `MiniJson` is for small files). Pure Kotlin, no `android.*`. Strict: a truncated file, a trailing comma or text after the
 * document throws JsonFormatException, so a damaged download is never taken for a complete file.
 */
class JsonPullReader(private val reader: Reader) {
    private enum class Context { ARRAY_EMPTY, ARRAY_NONEMPTY, OBJECT_EMPTY, OBJECT_NAME_NEXT, OBJECT_VALUE_NEXT, OBJECT_NONEMPTY, DOCUMENT_EMPTY, DOCUMENT_DONE }

    private val stack = ArrayList<Context>()
    private var pushedBack = NONE
    private var peeked: JsonToken? = null
    private var pendingName: String? = null
    private var started = false

    init {
        stack.add(Context.DOCUMENT_EMPTY)
    }

    fun peek(): JsonToken {
        val already = peeked
        if (already != null) {
            return already
        }
        val token = computePeek()
        peeked = token
        return token
    }

    fun hasNext(): Boolean {
        val token = peek()
        return token != JsonToken.END_OBJECT && token != JsonToken.END_ARRAY && token != JsonToken.END_DOCUMENT
    }

    fun beginObject() {
        expect(JsonToken.BEGIN_OBJECT)
        read()
        stack.add(Context.OBJECT_EMPTY)
    }

    fun endObject() {
        expect(JsonToken.END_OBJECT)
    }

    fun beginArray() {
        expect(JsonToken.BEGIN_ARRAY)
        read()
        stack.add(Context.ARRAY_EMPTY)
    }

    fun endArray() {
        expect(JsonToken.END_ARRAY)
    }

    fun nextName(): String {
        expect(JsonToken.NAME)
        return pendingName ?: throw JsonFormatException("name missing")
    }

    /** The text of a string or of a number. */
    fun nextString(): String {
        val token = peek()
        if (token == JsonToken.STRING) {
            peeked = null
            read()
            return readStringBody()
        }
        if (token == JsonToken.NUMBER) {
            peeked = null
            return readNumberText()
        }
        throw JsonFormatException("a string was expected but found $token")
    }

    fun nextLong(): Long {
        expect(JsonToken.NUMBER, keepPeeked = true)
        peeked = null
        val text = readNumberText()
        val direct = text.toLongOrNull()
        if (direct != null) {
            return direct
        }
        val decimal = text.toDoubleOrNull() ?: throw JsonFormatException("number not readable: $text")
        if (decimal != Math.floor(decimal) || Math.abs(decimal) > MAXIMUM_EXACT_DOUBLE) {
            throw JsonFormatException("not an integer: $text")
        }
        return decimal.toLong()
    }

    fun nextBoolean(): Boolean {
        expect(JsonToken.BOOLEAN, keepPeeked = true)
        peeked = null
        val first = read()
        return if (first == 't'.code) {
            readLiteralRest("rue")
            true
        } else {
            readLiteralRest("alse")
            false
        }
    }

    fun nextNull() {
        expect(JsonToken.NULL, keepPeeked = true)
        peeked = null
        read()
        readLiteralRest("ull")
    }

    /** Skips the next value, with everything inside it. */
    fun skipValue() {
        var depth = 0
        do {
            when (peek()) {
                JsonToken.BEGIN_OBJECT -> {
                    beginObject()
                    depth++
                }
                JsonToken.BEGIN_ARRAY -> {
                    beginArray()
                    depth++
                }
                JsonToken.END_OBJECT -> {
                    endObject()
                    depth--
                }
                JsonToken.END_ARRAY -> {
                    endArray()
                    depth--
                }
                JsonToken.NAME -> nextName()
                JsonToken.STRING -> nextString()
                JsonToken.NUMBER -> nextString()
                JsonToken.BOOLEAN -> nextBoolean()
                JsonToken.NULL -> nextNull()
                JsonToken.END_DOCUMENT -> throw JsonFormatException("unexpected end of the file")
            }
        } while (depth > 0)
    }

    /** Throws unless only whitespace is left: call it after the last value to be sure the file is complete. */
    fun requireEndOfDocument() {
        if (peek() != JsonToken.END_DOCUMENT) {
            throw JsonFormatException("text after the end of the document")
        }
    }

    // ── Scanning ────────────────────────────────────────────────────────────

    private fun computePeek(): JsonToken {
        if (!started) {
            started = true
            val first = read()
            if (first != BYTE_ORDER_MARK) {
                pushedBack = first
            }
        }
        val context = stack[stack.size - 1]
        when (context) {
            Context.DOCUMENT_EMPTY -> {
                val next = nextSignificant()
                if (next == END) {
                    throw JsonFormatException("the file is empty")
                }
                stack[stack.size - 1] = Context.DOCUMENT_DONE
                return valueToken(next)
            }
            Context.DOCUMENT_DONE -> {
                val next = nextSignificant()
                if (next != END) {
                    throw JsonFormatException("text after the end of the document")
                }
                return JsonToken.END_DOCUMENT
            }
            Context.ARRAY_EMPTY -> {
                val next = nextSignificant()
                if (next == ']'.code) {
                    stack.removeAt(stack.size - 1)
                    return JsonToken.END_ARRAY
                }
                stack[stack.size - 1] = Context.ARRAY_NONEMPTY
                return valueToken(next)
            }
            Context.ARRAY_NONEMPTY -> {
                val next = nextSignificant()
                if (next == ']'.code) {
                    stack.removeAt(stack.size - 1)
                    return JsonToken.END_ARRAY
                }
                if (next != ','.code) {
                    throw JsonFormatException("a comma or ] was expected")
                }
                val value = nextSignificant()
                if (value == ']'.code) {
                    throw JsonFormatException("a value was expected after the comma")
                }
                return valueToken(value)
            }
            Context.OBJECT_EMPTY -> {
                val next = nextSignificant()
                if (next == '}'.code) {
                    stack.removeAt(stack.size - 1)
                    return JsonToken.END_OBJECT
                }
                return nameToken(next)
            }
            Context.OBJECT_NONEMPTY -> {
                val next = nextSignificant()
                if (next == '}'.code) {
                    stack.removeAt(stack.size - 1)
                    return JsonToken.END_OBJECT
                }
                if (next != ','.code) {
                    throw JsonFormatException("a comma or } was expected")
                }
                return nameToken(nextSignificant())
            }
            Context.OBJECT_NAME_NEXT, Context.OBJECT_VALUE_NEXT -> {
                val colon = nextSignificant()
                if (colon != ':'.code) {
                    throw JsonFormatException("a colon was expected after the name")
                }
                stack[stack.size - 1] = Context.OBJECT_NONEMPTY
                return valueToken(nextSignificant())
            }
        }
    }

    private fun nameToken(first: Int): JsonToken {
        if (first != '"'.code) {
            throw JsonFormatException("a name in double quotes was expected")
        }
        pendingName = readStringBody()
        stack[stack.size - 1] = Context.OBJECT_VALUE_NEXT
        return JsonToken.NAME
    }

    private fun valueToken(first: Int): JsonToken {
        pushedBack = first
        return when (first) {
            '{'.code -> JsonToken.BEGIN_OBJECT
            '['.code -> JsonToken.BEGIN_ARRAY
            '"'.code -> JsonToken.STRING
            't'.code, 'f'.code -> JsonToken.BOOLEAN
            'n'.code -> JsonToken.NULL
            '-'.code, in '0'.code..'9'.code -> JsonToken.NUMBER
            END -> throw JsonFormatException("unexpected end of the file")
            else -> throw JsonFormatException("unexpected character '${first.toChar()}'")
        }
    }

    private fun expect(token: JsonToken, keepPeeked: Boolean = false) {
        val actual = peek()
        if (actual != token) {
            throw JsonFormatException("$token was expected but found $actual")
        }
        if (!keepPeeked) {
            peeked = null
        }
    }

    private fun read(): Int {
        if (pushedBack != NONE) {
            val value = pushedBack
            pushedBack = NONE
            return value
        }
        return reader.read()
    }

    private fun nextSignificant(): Int {
        while (true) {
            val value = read()
            if (value != ' '.code && value != '\n'.code && value != '\r'.code && value != '\t'.code) {
                return value
            }
        }
    }

    private fun readLiteralRest(rest: String) {
        for (expected in rest) {
            if (read() != expected.code) {
                throw JsonFormatException("unknown value in the file")
            }
        }
    }

    private fun readNumberText(): String {
        val builder = StringBuilder()
        while (true) {
            val value = read()
            val isNumberCharacter = value in '0'.code..'9'.code || value == '-'.code || value == '+'.code || value == '.'.code || value == 'e'.code || value == 'E'.code
            if (!isNumberCharacter) {
                pushedBack = value
                break
            }
            builder.append(value.toChar())
        }
        if (builder.isEmpty()) {
            throw JsonFormatException("number expected")
        }
        return builder.toString()
    }

    /** Reads up to the closing quote (the opening quote is already consumed). */
    private fun readStringBody(): String {
        val builder = StringBuilder()
        while (true) {
            val value = read()
            if (value == END) {
                throw JsonFormatException("the file ends inside a string")
            }
            if (value == '"'.code) {
                return builder.toString()
            }
            if (value < ' '.code) {
                throw JsonFormatException("control character inside a string")
            }
            if (value != '\\'.code) {
                builder.append(value.toChar())
                continue
            }
            when (val escaped = read()) {
                '"'.code, '\\'.code, '/'.code -> builder.append(escaped.toChar())
                'b'.code -> builder.append('\b')
                'f'.code -> builder.append('\u000C')
                'n'.code -> builder.append('\n')
                'r'.code -> builder.append('\r')
                't'.code -> builder.append('\t')
                'u'.code -> {
                    var code = 0
                    for (digit in 0 until 4) {
                        val hex = Character.digit(read(), 16)
                        if (hex < 0) {
                            throw JsonFormatException("bad \\u escape")
                        }
                        code = code * 16 + hex
                    }
                    builder.append(code.toChar())
                }
                else -> throw JsonFormatException("bad escape in a string")
            }
        }
    }

    private companion object {
        const val NONE = -2
        const val END = -1
        const val BYTE_ORDER_MARK = 0xFEFF
        const val MAXIMUM_EXACT_DOUBLE = 9.007199254740992E15
    }
}
