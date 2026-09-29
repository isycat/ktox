package conformance.mapmembership.akeyisaskedofamapwhateveritskeysare

@JvmInline
value class PlayerId(val value: Int)

object AutoReady {
    private val countdowns = mutableMapOf<Int, Float>()
    private val confirmed = mutableSetOf<Int>()

    fun count(id: Int, at: Float) {
        countdowns[id] = at
    }

    fun confirm(id: Int) {
        confirmed.add(id)
    }

    fun counting(id: Int): Boolean = id in countdowns

    fun idle(playerId: PlayerId): Boolean = playerId.value !in countdowns

    fun skipped(id: Int): Boolean = id in confirmed || id in countdowns

    fun stop(playerId: PlayerId): Boolean = countdowns.remove(playerId.value) != null
}

fun probe(): String {
    // The keys 1..7 first, as players join, and 0 after them: the keys a lua table counts as a list's.
    for (id in 1..7) AutoReady.count(id, id * 1.5f)
    val before = "" + AutoReady.counting(0) + AutoReady.counting(3) + AutoReady.counting(8) + AutoReady.idle(PlayerId(0))
    AutoReady.count(0, 9.5f)
    AutoReady.confirm(9)
    val moves = mutableMapOf<Int, Int>()
    moves[1] = 10
    moves[2] = 20
    val read: Map<Int, Int> = moves
    return before + AutoReady.counting(0) + AutoReady.idle(PlayerId(0)) + AutoReady.skipped(0) + AutoReady.skipped(9) +
        AutoReady.skipped(8) + AutoReady.stop(PlayerId(3)) + AutoReady.counting(3) + AutoReady.counting(4) +
        (10 in moves) + (1 in moves) + (2 !in moves) + (20 !in moves) + moves.contains(2) + moves.contains(20) +
        (1 in read) + (20 in read) + moves.containsKey(1) + moves.containsValue(10)
}
