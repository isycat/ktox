package conformance.objectsupertype.anextensiononanobjectreachesitsmemberswithoutshiftingtheirar

object Clock {
    fun at(
        hour: Int,
        minute: Int,
    ): String = "$hour:$minute"
}

fun Clock.noon(): String = at(12, 0)

fun probe(): String = Clock.noon()
