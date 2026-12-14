package io.github.j0celyn22.potofgreedmanager.wanted

class WantedListException(message: String) : Exception(message)

/**
 * Minimal JSON reader (RFC 8259 subset, no external library so that the module stays pure Kotlin and portable).
 * Result types: Map<String, Any?> (object), List<Any?> (array), String, Long (integer number), Double (other number),
 * Boolean, null. Anything after the first value, except whitespace, is an error.
 */
object MiniJson {
    private const val MAXIMUM_DEPTH = 32

    fun parse(text: String): Any? {
        val reader = Reader(text.removePrefix("\uFEFF"))
        reader.skipWhitespace()
        val value = reader.readValue(0)
        reader.skipWhitespace()
        if (!reader.atEnd()) {
            throw reader.error("unexpected content after the end of the JSON value")
        }
        return value
    }

    private class Reader(private val text: String) {
        private var position = 0

        fun atEnd(): Boolean {
            return position >= text.length
        }

        fun error(message: String): WantedListException {
            return WantedListException("invalid JSON at character $position: $message")
        }

        fun skipWhitespace() {
            while (position < text.length && text[position] in " \t\r\n") {
                position++
            }
        }

        fun readValue(depth: Int): Any? {
            if (depth > MAXIMUM_DEPTH) {
                throw error("nesting too deep")
            }
            if (atEnd()) {
                throw error("unexpected end of text")
            }
            return when (val character = text[position]) {
                '{' -> readObject(depth)
                '[' -> readArray(depth)
                '"' -> readString()
                't' -> readLiteral("true", true)
                'f' -> readLiteral("false", false)
                'n' -> readLiteral("null", null)
                else -> {
                    if (character == '-' || character in '0'..'9') {
                        readNumber()
                    } else {
                        throw error("unexpected character '$character'")
                    }
                }
            }
        }

        private fun readLiteral(word: String, value: Any?): Any? {
            if (!text.startsWith(word, position)) {
                throw error("unexpected token")
            }
            position += word.length
            return value
        }

        private fun readObject(depth: Int): Map<String, Any?> {
            val result = LinkedHashMap<String, Any?>()
            position++
            skipWhitespace()
            if (peek() == '}') {
                position++
                return result
            }
            while (true) {
                skipWhitespace()
                if (peek() != '"') {
                    throw error("object key expected")
                }
                val key = readString()
                skipWhitespace()
                if (peek() != ':') {
                    throw error("':' expected")
                }
                position++
                skipWhitespace()
                result[key] = readValue(depth + 1)
                skipWhitespace()
                val separator = peek()
                position++
                if (separator == '}') {
                    return result
                }
                if (separator != ',') {
                    throw error("',' or '}' expected")
                }
            }
        }

        private fun readArray(depth: Int): List<Any?> {
            val result = ArrayList<Any?>()
            position++
            skipWhitespace()
            if (peek() == ']') {
                position++
                return result
            }
            while (true) {
                skipWhitespace()
                result.add(readValue(depth + 1))
                skipWhitespace()
                val separator = peek()
                position++
                if (separator == ']') {
                    return result
                }
                if (separator != ',') {
                    throw error("',' or ']' expected")
                }
            }
        }

        private fun peek(): Char {
            if (atEnd()) {
                throw error("unexpected end of text")
            }
            return text[position]
        }

        private fun readString(): String {
            val builder = StringBuilder()
            position++
            while (true) {
                if (atEnd()) {
                    throw error("unterminated string")
                }
                val character = text[position++]
                if (character == '"') {
                    return builder.toString()
                }
                if (character < ' ') {
                    throw error("control character in string")
                }
                if (character != '\\') {
                    builder.append(character)
                    continue
                }
                if (atEnd()) {
                    throw error("unterminated escape")
                }
                when (val escaped = text[position++]) {
                    '"' -> builder.append('"')
                    '\\' -> builder.append('\\')
                    '/' -> builder.append('/')
                    'b' -> builder.append('\b')
                    'f' -> builder.append('\u000C')
                    'n' -> builder.append('\n')
                    'r' -> builder.append('\r')
                    't' -> builder.append('\t')
                    'u' -> {
                        if (position + 4 > text.length) {
                            throw error("incomplete \\u escape")
                        }
                        val code = text.substring(position, position + 4).toIntOrNull(16) ?: throw error("bad \\u escape")
                        builder.append(code.toChar())
                        position += 4
                    }
                    else -> throw error("unknown escape '\\$escaped'")
                }
            }
        }

        private fun readNumber(): Any {
            val start = position
            if (text[position] == '-') {
                position++
            }
            while (position < text.length && text[position] in '0'..'9') {
                position++
            }
            var isInteger = true
            if (position < text.length && text[position] == '.') {
                isInteger = false
                position++
                while (position < text.length && text[position] in '0'..'9') {
                    position++
                }
            }
            if (position < text.length && (text[position] == 'e' || text[position] == 'E')) {
                isInteger = false
                position++
                if (position < text.length && (text[position] == '+' || text[position] == '-')) {
                    position++
                }
                while (position < text.length && text[position] in '0'..'9') {
                    position++
                }
            }
            val token = text.substring(start, position)
            if (isInteger) {
                return token.toLongOrNull() ?: throw error("bad number '$token'")
            }
            return token.toDoubleOrNull() ?: throw error("bad number '$token'")
        }
    }
}
