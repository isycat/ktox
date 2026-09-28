package conformance.lambdaparameter.astdlibcallslambdafollowsitstypetoo

fun apply1(x: Int, f: (Int) -> Int): Int = f(x)

fun probe(): String {
    val m = mutableMapOf<String, Int>()
    return "" + m.getOrPut("k") { apply1(2) { it * 10 } }
}
