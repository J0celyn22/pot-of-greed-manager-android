package io.github.j0celyn22.potofgreedmanager.wanted

/** Pass codes are compared as decimal strings without leading zeros. */
object Passcodes {
    fun normalize(passcode: String): String {
        val trimmed = passcode.trim().trimStart('0')
        if (trimmed.isEmpty() && passcode.isNotBlank()) {
            return "0"
        }
        return trimmed
    }
}
