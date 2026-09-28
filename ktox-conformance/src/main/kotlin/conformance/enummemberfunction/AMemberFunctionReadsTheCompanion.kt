package conformance.enummemberfunction.amemberfunctionreadsthecompanion

enum class Level(val base: Int) {
    ONE(1),
    TWO(2),
    ;

    fun boosted(): Int = base + BONUS + bonusFor(this)

    companion object {
        const val BONUS = 10

        fun bonusFor(level: Level): Int = level.ordinal * 100
    }
}

fun probe(): String = "" + Level.ONE.boosted() + "," + Level.TWO.boosted()
