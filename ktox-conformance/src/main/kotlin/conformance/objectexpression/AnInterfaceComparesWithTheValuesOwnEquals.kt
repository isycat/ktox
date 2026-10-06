package conformance.objectexpression.aninterfacecompareswiththevaluesownequals

// `==` between two values typed by an interface or an open class is the VALUE's equals: a data class implementing a
// sealed interface is equal by its properties and to no value of another class, an open class's subclass by its
// override, and a class with neither by identity - in a comparison, a list's contains and indexOf, a set and a map's keys.
sealed interface Event

data class Click(
    val x: Int,
) : Event

data class Move(
    val x: Int,
) : Event

class Press(
    val key: String,
) : Event

class Clack(
    val x: Int,
) : Event

abstract class Shape {
    abstract val size: Int
}

data class Square(
    override val size: Int,
) : Shape()

class Blob(
    override val size: Int,
) : Shape()

fun keyed(
    p: Event,
    q: Event,
): String {
    val names: MutableMap<Event, String> = mutableMapOf()
    names[p] = "p"
    names[Click(1)] = "c"
    names[Click(1)] = "c2"
    return "${names[q]} ${names[p]} ${names[Click(1)]} ${names.size} ${names.containsKey(q)} ${names.remove(Click(1))} ${names.size}"
}

fun probe(): String {
    val a: Event = Click(1)
    val b: Event = Click(1)
    val m: Event = Move(1)
    val p: Event = Press("k")
    val q: Event = Press("k")
    val events: List<Event> = listOf(Click(1), Press("k"))
    val heldClack: Any = Clack(1)
    val heldClick: Any = Click(1)
    val s: Shape = Square(2)
    val t: Shape = Square(2)
    val u: Shape = Blob(2)
    val v: Shape = Blob(2)
    return listOf(
        a == b,
        a != b,
        p == q,
        p == p,
        events.contains(Click(1)),
        events.indexOf(Click(1)),
        events.contains(q),
        setOf(a, b).size,
        setOf(p, q).size,
        mapOf(a to "a")[b],
        s == t,
        u == v,
        listOf(s).contains(t),
        setOf(s, t, u, v).size,
        a.equals(b),
        a == m,
        setOf(a, m, b).size,
        events.contains(Move(1)),
        keyed(p, q),
        (Clack(1) as Event) == a,
        a == (Clack(1) as Event),
        heldClack == heldClick,
        heldClick == heldClack,
        setOf(p, q, p, a, b).size,
        listOf(p, q, p, a, b).distinct().size,
        listOf(p, q, p, a, b).distinctBy { it }.size,
        mapOf(p to 1, p to 2, a to 3, b to 4, q to 5).let { "${it.size} ${it[p]} ${it[Click(1)]} ${it[q]}" },
    ).toString()
}
