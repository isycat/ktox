package conformance.runtimeglobalshadow.alocalnamederrornexttoathrow

fun thrownThrough(): String {
    val error = "e"
    val pcall = 7
    return try {
        throw IllegalStateException("boom")
    } catch (e: IllegalStateException) {
        "${e.message},$error,$pcall"
    }
}

fun probe(): String = thrownThrough()
