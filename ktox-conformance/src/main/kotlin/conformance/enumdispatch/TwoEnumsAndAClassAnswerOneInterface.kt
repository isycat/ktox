package conformance.enumdispatch.twoenumsandaclassansweroneinterface

interface Scored {
    val score: Int

    var bonus: Int

    fun total(): Int = score + bonus

    fun describe(prefix: String = ">"): String = prefix + total()
}

enum class Rank(override val score: Int) : Scored {
    LOW(1),
    HIGH(9),
    ;

    override var bonus: Int = 0
}

enum class Medal : Scored {
    GOLD,
    SILVER,
    ;

    override val score: Int get() = 10 - ordinal

    override var bonus: Int = 1

    override fun total(): Int = score * 2 + bonus
}

class Player(override val score: Int) : Scored {
    override var bonus: Int = 0
        set(value) {
            field = value * 2
        }
}

fun raise(scored: Scored, by: Int): String {
    scored.bonus = by
    scored.bonus += 1
    return scored.describe() + scored.describe("#") + (scored is Rank) + (scored is Medal) + (scored is Scored)
}

fun probe(): String {
    val all: List<Scored> = listOf(Rank.HIGH, Medal.SILVER, Player(5), Rank.LOW, Medal.GOLD)
    val found = all.filterIsInstance<Medal>().map { it.name } + all.filterIsInstance<Rank>().map { it.name }
    return all.joinToString(",") { raise(it, 2) } + "|" + found + "|" + (all.first() as? Rank)?.name + (all.first() as? Medal)?.name
}
