package conformance.calls.afunctionvaluenamedlikeaclassiscallednotconstructed

class block(val n: Int)

class Runner(val block: () -> Int) {
    fun run(): Int = block() + 1

    fun again(block: (Int) -> Int): Int = block(10)
}

fun guarded(block: () -> String): String = block() + "!"

fun probe(): String {
    val made = block(3)
    return guarded { "v" + made.n } + "," + Runner { 2 }.run() + "," + Runner { 0 }.again { it * 2 }
}
