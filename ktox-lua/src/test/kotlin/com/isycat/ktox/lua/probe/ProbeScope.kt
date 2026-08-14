package com.isycat.ktox.lua.probe

class Conf {
    var a: Int = 0
    var b: String = ""

    fun describe(): String = "$a/$b"
}

var built: Int = 0

fun newConf(): Conf {
    built += 1
    return Conf()
}

fun buildConf(block: Conf.() -> Unit): Conf {
    val c = Conf()
    c.block()
    return c
}

fun <T> twiceWith(
    t: T,
    block: T.() -> String,
): String = t.block() + t.block()

fun caseApply(): String = Conf().apply { a = 1; b = "x" }.describe()

fun caseApplyChain(): String = Conf().apply { a = 1 }.apply { a += 1 }.apply { a *= 5 }.describe()

fun caseAlso(): String {
    var seen = ""
    val c = Conf().also { seen = it.describe() }
    c.a = 4
    return seen + "|" + c.describe()
}

fun caseAlsoEvaluatesReceiverOnce(): String {
    built = 0
    newConf().also { it.a = 1 }
    return built.toString()
}

fun caseWith(): String =
    with(Conf()) {
        a = 2
        b = "y"
        describe()
    }

fun caseRun(): String =
    Conf().run {
        a = 3
        describe()
    }

fun caseRunBlock(): String =
    run {
        val x = 5
        x * 2
    }.toString()

fun caseLet(): String = 7.let { it * 3 }.toString()

fun caseLetNamedParam(): String = 7.let { v -> (v + 1).toString() }

fun caseTakeIf(): String = "${5.takeIf { it > 3 }}/${5.takeIf { it > 9 }}"

fun caseTakeUnless(): String = "${5.takeUnless { it > 3 }}/${5.takeUnless { it > 9 }}"

fun caseTakeIfChained(): String = (5.takeIf { it > 3 }?.let { it * 2 } ?: -1).toString()

fun caseNestedReceivers(): String =
    Conf().apply { a = 1 }.run {
        b = "z"
        "$a$b"
    }

fun caseCustomReceiverLambda(): String = buildConf { a = 9; b = "w" }.describe()

fun caseReceiverCapturesOuter(): String {
    val outer = "O"
    return Conf().run {
        b = outer
        describe()
    }
}

fun caseGenericReceiverLambda(): String = twiceWith("ab") { this + "!" }

fun caseApplyReturnsReceiver(): String {
    val c = Conf()
    val r = c.apply { a = 5 }
    r.b = "q"
    return c.describe()
}

fun caseLetNullSafe(): String {
    val s: String? = null
    return (s?.let { it + "!" } ?: "nil")
}

fun caseWithNestedApply(): String =
    with(Conf()) {
        a = 1
        apply { a += 10 }
        describe()
    }

fun caseScopeInsideLambda(): String =
    listOf(1, 2, 3).map { n -> Conf().apply { a = n }.describe() }.joinToString(",")

