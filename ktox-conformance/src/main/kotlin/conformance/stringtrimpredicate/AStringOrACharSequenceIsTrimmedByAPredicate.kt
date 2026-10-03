package conformance.stringtrimpredicate.astringoracharsequenceistrimmedbyapredicate

// A predicate trims a String and any CharSequence alike: the characters it takes, from either end or both.
fun trimmedDigits(text: CharSequence): String = text.trim { it.isDigit() }.toString() + "/" +
    text.trimStart { it.isDigit() } + "/" + text.trimEnd { it.isDigit() }

fun probe(): String {
    val padded = "12ab34"
    val held: CharSequence = "9x9"
    return listOf(
        padded.trim { it.isDigit() },
        padded.trimStart { it == '1' },
        padded.trimEnd { it > '3' },
        "".trim { true },
        "aaa".trim { it == 'a' },
        trimmedDigits(padded),
        trimmedDigits(held),
        trimmedDigits("777"),
    ).joinToString("|")
}
