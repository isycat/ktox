package conformance.stringsurface.acharspredicatesandconversions

fun probe(): String {
    return "" + '7'.isDigit() + "|" + 'x'.isLetter() + "|" + ' '.isWhitespace() + "|" + 'A'.isUpperCase() + "|" + 'a'.isLowerCase() + "|" + '7'.digitToInt() + "|" + 'q'.uppercaseChar() + "|" + 'Q'.lowercaseChar() + "|" + 'x'.digitToIntOrNull()
}
