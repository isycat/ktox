package conformance.dataclassstringform.everydataclassprintsitself

data class Point(val x: Int, val y: Int)

data class Named(val name: String, val at: Point)

data class Tagged(val tag: String) {
    override fun toString(): String = "#$tag"
}

class Plain(val n: Int) {
    override fun toString(): String = "plain:$n"
}

data class Wrapper(val inner: Named, val tagged: Tagged, val plain: Plain)

enum class Suit { HEARTS, SPADES }

data class Card(val suit: Suit, val rank: Int)

data class Hand(val first: Card, val trump: Suit)

fun probe(): String {
    val p = Point(1, 2)
    val n = Named("n", p)
    val t = Tagged("t")
    val w = Wrapper(n, t, Plain(7))
    val card = Card(Suit.HEARTS, 9)
    val hand = Hand(card, Suit.SPADES)
    return "" + p + "|" + n + "|" + t + "|" + w + "|" + listOf(p, Point(3, 4)) + "|" + mapOf("k" to n) + "|" + Named("m", Point(5, 6)).toString() +
        "|" + card + "|" + hand + "|" + listOf(hand, Hand(Card(Suit.SPADES, 1), Suit.HEARTS))
}
