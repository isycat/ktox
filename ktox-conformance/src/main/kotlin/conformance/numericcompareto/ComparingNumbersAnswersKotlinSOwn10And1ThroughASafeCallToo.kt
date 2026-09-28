package conformance.numericcompareto.comparingnumbersanswerskotlinsown10and1throughasafecalltoo

fun probe(): String {
    val small = 1
    val big = 3
    val absent: Int? = null
    val present: Int? = 4
    return "" + small.compareTo(big) + "," + big.compareTo(small) + "," + small.compareTo(1) +
        "," + 2.5.compareTo(2.5) + "," + 2.5.compareTo(1.5) + "," + 7L.compareTo(9L) +
        "," + small.compareTo(1.5) + "," + absent?.compareTo(big) + "," + present?.compareTo(big)
}
