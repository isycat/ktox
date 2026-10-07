package conformance.lateinitlocals.alocalinitialisedfromthelateinitmemberitisnamedlikeischecked

// `val portrait = portrait` in a member function reads the lateinit MEMBER (the local is not in scope in its own
// initializer): before the first assignment that read throws UninitializedPropertyAccessException, as every read of a
// lateinit property does; after it, the value.
class Holder {
    lateinit var portrait: String

    fun read(): String {
        val portrait = portrait
        return "<$portrait>"
    }

    fun tryRead(): String =
        try {
            read()
        } catch (e: UninitializedPropertyAccessException) {
            "threw"
        }
}

fun probe(): String {
    val holder = Holder()
    val before = holder.tryRead()
    holder.portrait = "p"
    return "$before ${holder.tryRead()}"
}
