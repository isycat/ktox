package com.isycat.ktox.lua.probe

fun twice(x: Int): Int = x * 2

fun addTwo(a: Int, b: Int): Int = a + b

fun Int.doubledExt(): Int = this * 2

class Greeter(val name: String) {
    fun greet(): String = "hi $name"

    fun greetTo(other: String): String = "hi $other from $name"

    val label: String get() = "L:$name"

    companion object {
        fun make(n: String): Greeter = Greeter(n)
    }
}

class Wrapped(val n: Int)

fun applyFn(f: (Int) -> Int, v: Int): Int = f(v)

fun caseTopLevelRefPassed(): String = applyFn(::twice, 21).toString()

fun caseTopLevelRefInMap(): String = listOf(1, 2, 3).map(::twice).joinToString(",")

fun caseTopLevelRefStoredInVal(): String {
    val f = ::twice
    return f(9).toString()
}

fun caseTwoArgRef(): String {
    val f: (Int, Int) -> Int = ::addTwo
    return f(3, 4).toString()
}

fun caseUnboundMemberRef(): String =
    listOf(Greeter("a"), Greeter("b")).map(Greeter::greet).joinToString(",")

fun caseUnboundPropRef(): String =
    listOf(Greeter("a"), Greeter("b")).map(Greeter::name).joinToString(",")

fun caseUnboundGetterPropRef(): String =
    listOf(Greeter("a"), Greeter("b")).map(Greeter::label).joinToString(",")

fun caseBoundRefNoArgs(): String {
    val g = Greeter("z")
    val f = g::greet
    return f()
}

fun caseBoundRefWithArg(): String {
    val g = Greeter("z")
    val f = g::greetTo
    return f("q")
}

fun caseBoundPropRef(): String {
    val g = Greeter("z")
    val f = g::name
    return f()
}

fun caseCtorRef(): String = listOf(1, 2).map(::Wrapped).joinToString(",") { it.n.toString() }

fun caseCompanionRef(): String =
    listOf("a", "b").map(Greeter.Companion::make).joinToString(",") { it.name }

fun caseStdlibMemberRef(): String = listOf("a", "bb", "ccc").map(String::length).joinToString(",")

fun caseExtensionRef(): String = listOf(1, 2, 3).map(Int::doubledExt).joinToString(",")

fun caseRefAsFilterPredicate(): String = listOf(1, 2, 3, 4).filter(::isEven).joinToString(",")

fun isEven(x: Int): Boolean = x % 2 == 0

fun caseRefSortedBy(): String =
    listOf(Greeter("c"), Greeter("a"), Greeter("b")).sortedBy(Greeter::name).joinToString(",") { it.name }

