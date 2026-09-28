package conformance.reservedlocalname.areservedwordcaughtexception

fun caught(): String =
    try {
        throw IllegalStateException("boom")
    } catch (default: IllegalStateException) {
        "caught " + default.message
    }

fun probe(): String = caught()
