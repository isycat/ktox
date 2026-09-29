package conformance.enumbody.anenumdeclaresamemberextension

enum class Mark(val sign: String) {
    STAR("*"),
    HASH("#"),
    ;

    private fun String.wrapped(): String = sign + this + sign

    fun wrap(text: String): String = text.wrapped()
}

fun probe(): String = Mark.STAR.wrap("a") + Mark.HASH.wrap("b")
