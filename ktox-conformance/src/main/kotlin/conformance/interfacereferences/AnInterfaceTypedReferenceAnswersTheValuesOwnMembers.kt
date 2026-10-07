package conformance.interfacereferences.aninterfacetypedreferenceanswersthevaluesownmembers

// A value read through an interface-typed reference, or through Any, answers its own toString, equals and hashCode: a
// data class's structural ones, a class's overrides, and identity where a class declares none.
sealed interface Shape {
    fun area(): Int
}

data class Square(
    val side: Int,
) : Shape {
    override fun area(): Int = side * side
}

class Named(
    val name: String,
) : Shape {
    override fun area(): Int = 0

    override fun toString(): String = "Named($name)"

    override fun equals(other: Any?): Boolean = other is Named && other.name == name

    override fun hashCode(): Int = name.hashCode()
}

class Plain(
    val n: Int,
) : Shape {
    override fun area(): Int = n
}

fun describe(shape: Shape): String = "$shape ${shape.area()}"

fun probe(): String {
    val a: Shape = Square(2)
    val b: Shape = Square(2)
    val c: Shape = Named("x")
    val d: Shape = Named("x")
    val e: Shape = Plain(1)
    val f: Shape = Plain(1)
    val held: Any = b
    val heldNamed: Any = d
    val shapes: List<Shape> = listOf(a, c, e)
    return listOf(
        describe(a),
        describe(c),
        "$a|$c",
        a == b,
        c == d,
        e == f,
        e == e,
        a.hashCode() == b.hashCode(),
        c.hashCode() == d.hashCode(),
        held is Shape,
        held is Square,
        heldNamed is Named,
        held == a,
        heldNamed == c,
        held.toString(),
        shapes.indexOf(Square(2)),
        shapes.contains(Named("x")),
        shapes.contains(Plain(1)),
        setOf(a, b, c, d, e, f).size,
        mapOf(a to 1, c to 2)[Square(2)],
        (held as Shape).area(),
    ).joinToString("\n")
}
