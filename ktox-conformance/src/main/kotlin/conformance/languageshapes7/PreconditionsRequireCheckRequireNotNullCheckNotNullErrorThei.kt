package conformance.languageshapes7.preconditionsrequirecheckrequirenotnullchecknotnullerrorthei

fun validate(n: Int): String {
    require(n >= 0) { "negative: " + n }
    check(n != 13) { "unlucky" }
    val label = requireNotNull(if (n > 100) null else "n" + n) { "too big" }
    return label
}

fun probe(): String {
    val results = mutableListOf<String>()
    for (n in listOf(5, -1, 13, 200)) {
        results.add(
            try {
                validate(n)
            } catch (e: IllegalArgumentException) {
                "IAE:" + e.message
            } catch (e: IllegalStateException) {
                "ISE:" + e.message
            },
        )
    }
    val nullable: String? = null
    val checked =
        try {
            checkNotNull(nullable) { "missing" }
        } catch (e: IllegalStateException) {
            e.message
        }
    val errored =
        try {
            error("boom")
        } catch (e: IllegalStateException) {
            e.message
        }
    val parsed = "x".toIntOrNull() ?: "12".toIntOrNull() ?: 0
    val safe =
        try {
            "abc".toInt()
        } catch (e: NumberFormatException) {
            -1
        }
    val bare =
        try {
            require(false)
            "no"
        } catch (e: IllegalArgumentException) {
            e.message
        }
    return results.joinToString(";") + "|" + checked + errored + "|" + parsed + safe + "|" + bare
}
