package conformance.runtimeglobalshadow.alocalnamederrordoesnotrenamekotlinsownerrorcall

fun stdlibCallBesideLocal(): String {
    val error = "e"
    val require = 1
    return try {
        error("boom")
    } catch (e: IllegalStateException) {
        "${e.message},$error,$require"
    }
}

fun probe(): String = stdlibCallBesideLocal()
