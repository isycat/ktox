package conformance.runtimeownedmember.rangestepslowerforthestdlibandstaycallsforauserinfixofthesam

import kotlin.ranges.downTo
import kotlin.ranges.step
import kotlin.ranges.until

class Ruler(val marks: Int)

infix fun Ruler.step(n: Int): String = "ruler:" + marks + "/" + n

fun probe(): String {
    val up = mutableListOf<Int>()
    for (i in 0 until 9 step 3) up.add(i)
    val down = mutableListOf<Int>()
    for (i in 8 downTo 0 step 4) down.add(i)
    val dotted = mutableListOf<Int>()
    for (i in (1..7).step(2)) dotted.add(i)
    return up.joinToString(",") + " " + down.joinToString(",") + " " + dotted.joinToString(",") + " " + (Ruler(5) step 2)
}
