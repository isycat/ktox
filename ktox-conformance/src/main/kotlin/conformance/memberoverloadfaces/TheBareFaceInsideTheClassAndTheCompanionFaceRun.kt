package conformance.memberoverloadfaces.thebarefaceinsidetheclassandthecompanionfacerun

class Timers {
    fun createTimer(delay: Float): Int = 1

    fun createTimer(delay: Float, repeats: Int): Int = 2

    fun both(): Int = createTimer(1f) * 10 + createTimer(1f, 2)

    fun viaCompanion(): String = make(2) + " " + make("y")

    companion object {
        fun make(kind: Int): String = "int:" + kind

        fun make(kind: String): String = "str:" + kind

        fun pair(): String = make(1) + " " + make("x")
    }
}

fun probe(): String =
    "" + Timers().both() + " " + Timers.pair() + " " + Timers().viaCompanion() + " " +
        Timers.make(3) + " " + Timers.make("z")
