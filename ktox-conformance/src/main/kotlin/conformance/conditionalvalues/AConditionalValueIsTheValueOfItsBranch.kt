package conformance.conditionalvalues.aconditionalvalueisthevalueofitsbranch

enum class Status { TOXIC, POISON }

@JvmInline
value class Flag(val on: Boolean)

data class Card(val rank: Int)

fun pick(c: Boolean): Status = if (c) Status.TOXIC else Status.POISON

fun <T> either(c: Boolean, a: T, b: T): T = if (c) a else b

fun maybe(c: Boolean): Card? = if (c) null else Card(1)

fun probe(): String {
    val layers = 2
    val status = if (layers > 1) Status.TOXIC else Status.POISON
    val falsy = if (layers > 1) false else true
    val flag = if (layers > 1) Flag(false) else Flag(true)
    val absent: Card? = if (layers > 1) null else Card(2)
    val generic = either(true, false, true)
    val card = if (layers > 1) Card(3) else Card(4)
    val count = if (layers > 1) 0 else 1
    val name = if (layers > 1) "" else "n"
    val zeroOrNull = if (layers > 1) 0 else null
    val fromCall = if (layers > 1) pick(false) else pick(true)
    val nested = if (layers > 1) (if (layers > 5) Status.POISON else Status.TOXIC) else Status.POISON
    var effects = 0
    val once = if (layers > 1) { effects += 1; Status.TOXIC } else Status.POISON
    return "" + status + falsy + flag.on + absent + generic + card + count + name + zeroOrNull + fromCall +
        nested + once + effects + maybe(true) + maybe(false) + pick(true)
}
