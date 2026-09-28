package conformance.funinterfaceshapes.probe

fun interface Op {
    fun apply(x: Int): Int
}

fun interface Greeter {
    fun greet(name: String): String

    fun twice(name: String): String = greet(name) + "&" + greet(name)
}

class Registry {
    val ops = mutableListOf<Op>()

    fun add(op: Op): Registry {
        ops.add(op)
        return this
    }

    fun run(x: Int): Int {
        var v = x
        for (op in ops) v = op.apply(v)
        return v
    }
}

class Holder(val op: Op)

infix fun Int.through(op: Op): Int = op.apply(this)

fun triple(x: Int): Int = x * 3

fun probe(): String {
    val registry = Registry().add { it + 1 }.add(Op { x -> x * 10 }).add(::triple)
    val holder = Holder(op = { x: Int -> x - 1 })
    val f: (Int) -> Int = { x -> x * x }
    val fromValue = Op(f)
    val greeter = Greeter { name -> "hi " + name }
    val converted: Any = Op { it }
    return "" + registry.run(1) + "," + holder.op.apply(5) + "," + (4 through { it + 100 }) + "," +
        fromValue.apply(7) + "," + greeter.twice("bo") + "," + (converted is Op) + "," + (converted is Greeter)
}
