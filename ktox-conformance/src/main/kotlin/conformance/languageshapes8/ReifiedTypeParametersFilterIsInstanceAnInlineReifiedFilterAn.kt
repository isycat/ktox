package conformance.languageshapes8.reifiedtypeparametersfilterisinstanceaninlinereifiedfilteran

inline fun <reified T> List<Any>.only(): List<T> = filterIsInstance<T>()

inline fun <reified T> isA(x: Any): String = if (x is T) "yes" else "no"

fun probe(): String {
    val mixed: List<Any> = listOf(1, "a", 2.5, "b", 3, true)
    val ints = mixed.filterIsInstance<Int>()
    val strs = mixed.only<String>()
    val y = isA<String>("s") + isA<Int>("s")
    val firstStr = mixed.firstOrNull { it is String } as? String
    val casted = (mixed[1] as? Int) ?: -1
    val bools = mixed.filterIsInstance<Boolean>().size
    return "" + ints + strs + "|" + y + "|" + firstStr + casted + bools
}
