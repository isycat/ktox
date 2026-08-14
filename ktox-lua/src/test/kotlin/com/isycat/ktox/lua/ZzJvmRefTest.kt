package com.isycat.ktox.lua

import kotlin.reflect.KProperty
import kotlin.test.Test

private class Doubler {
    operator fun getValue(
        thisRef: Any?,
        property: KProperty<*>,
    ): Int = 21 * 2
}

private class HDoubler {
    val v: Int by Doubler()
}

private class HMap(map: Map<String, Any?>) {
    val name: String by map
}

private class Fixed(private val n: Int) {
    operator fun getValue(
        thisRef: Any?,
        property: KProperty<*>,
    ): Int = n
}

private val shared = Fixed(42)

private class HShared {
    val v: Int by shared
}

private var log = ""

private class Store {
    private var n: Int = 0

    operator fun getValue(
        thisRef: Any?,
        property: KProperty<*>,
    ): Int = n

    operator fun setValue(
        thisRef: Any?,
        property: KProperty<*>,
        value: Int,
    ) {
        log += "SET:" + value
        n = value
    }
}

private class HVar {
    var v: Int by Store()
}

private object D {
    operator fun getValue(
        thisRef: Any?,
        property: KProperty<*>,
    ): Int = 42
}

private val topLevelV: Int by D

private var obsLog = ""

private class HObs {
    var v: Int by kotlin.properties.Delegates.observable(0) { _, old, new -> obsLog += "$old->$new" }
}

class ZzJvmRefTest {
    @Test
    fun `jvm reference answers`() {
        println("JVM top-level-delegate: [$topLevelV]")
        val localV: Int by D
        println("JVM local-delegate: [$localV]")
        val ho = HObs()
        ho.v = 5
        println("JVM observable: [$obsLog/${ho.v}]")
        println("JVM custom-getValue: [${HDoubler().v}]")
        println("JVM map-delegate: [${HMap(mapOf("name" to "bob")).name}]")
        println("JVM shared-top-level: [${HShared().v}]")
        val h = HVar()
        h.v = 9
        println("JVM var-setValue: [$log/${h.v}]")
    }
}
