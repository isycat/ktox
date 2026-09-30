package conformance.callablereferences.anobjectmemberreferenceistheobjectscall

object Reg {
    var seen = 0

    fun twice(n: Int): Int {
        seen += 1
        return n * 2
    }
}

object Lookups {
    private val inEffect: MutableMap<Int, String> = mutableMapOf()

    fun inEffect(
        key: Int,
        find: () -> String,
    ): String = inEffect[key] ?: find().also { inEffect[key] = it }

    val held: Int
        get() = inEffect.size
}

fun applyTwice(
    f: (Int) -> Int,
    n: Int,
): Int = f(f(n))

fun probe(): String {
    val t: (Int) -> Int = Reg::twice
    val viaObject: (Int, () -> String) -> String = Lookups::inEffect
    return "" + t(4) + applyTwice(Reg::twice, 3) + Reg.seen + viaObject(3) { "three" } + viaObject(3) { "tres" } + Lookups.held
}
