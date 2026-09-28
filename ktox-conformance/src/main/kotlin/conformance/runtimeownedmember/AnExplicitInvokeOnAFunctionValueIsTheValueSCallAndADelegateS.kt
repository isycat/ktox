package conformance.runtimeownedmember.anexplicitinvokeonafunctionvalueisthevaluescallandadelegates

import kotlin.reflect.KFunction1
import kotlin.reflect.KProperty

class Doubler {
    operator fun invoke(x: Int): String = "twice:" + (x * 2)
}

class Named {
    operator fun getValue(thisRef: Any?, property: KProperty<*>): String = "named:" + property.name
}

class Holder {
    val label: String by Named()
}

fun greet(n: Int): String = "hi:" + n

fun probe(): String {
    val plain: (Int) -> String = { "arg:" + it }
    val typed: Function1<Int, String> = { "fn:" + it }
    val ref: KFunction1<Int, String> = ::greet
    val d = Doubler()
    return plain.invoke(1) + " " + typed.invoke(2) + " " + ref.invoke(3) + " " + d.invoke(4) + " " + Holder().label
}
