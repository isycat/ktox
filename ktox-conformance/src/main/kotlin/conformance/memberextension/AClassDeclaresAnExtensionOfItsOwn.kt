package conformance.memberextension.aclassdeclaresanextensionofitsown

class Wrapper(val sign: String) {
    private fun String.wrapped(): String = sign + this + sign

    private val String.doubled: String get() = this + this + sign.length

    fun Int.times(text: String): String = text.repeat(this) + sign

    fun wrap(text: String): String = text.wrapped() + text.doubled + 2.times(text)

    fun each(texts: List<String>): List<String> = texts.map { it.wrapped() }
}

fun probe(): String {
    val wrapper = Wrapper("*")
    val inside = with(wrapper) { 3.times("z") }
    return wrapper.wrap("a") + wrapper.each(listOf("b", "c")) + inside
}
