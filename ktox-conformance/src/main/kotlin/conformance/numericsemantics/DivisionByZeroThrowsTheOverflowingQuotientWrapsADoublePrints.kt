package conformance.numericsemantics.divisionbyzerothrowstheoverflowingquotientwrapsadoubleprints

fun probe(): String {
    val zero = 0
    val zeroL = 0L
    val min = Int.MIN_VALUE
    var acc = 9
    var accL = 9L
    val div = try { (7 / zero).toString() } catch (e: ArithmeticException) { "arith" }
    val rem = try { (7 % zero).toString() } catch (e: ArithmeticException) { "arith" }
    val divL = try { (7L / zeroL).toString() } catch (e: ArithmeticException) { "arith" }
    val remL = try { (7L % zeroL).toString() } catch (e: ArithmeticException) { "arith" }
    val divAssign = try { acc /= zero; "no" } catch (e: ArithmeticException) { "arith" }
    val remAssign = try { accL %= zeroL; "no" } catch (e: ArithmeticException) { "arith" }
    val over = min / -1
    val overRem = min % -1
    val quotient = -7L / 2L
    val remainder = -7L % 3L
    val big = 1e21
    val small = 0.00001
    val hundredM = 100000000.0
    val plus = "+5".toInt()
    val spaced = " 5".toIntOrNull()
    return "${div}|${rem}|${divL}|${remL}|${divAssign}|${remAssign}|${acc}|${accL}|${over}|${overRem}|${quotient}|${remainder}|${big}|${small}|${hundredM}|${123456789.0}|${plus}|${spaced}"
}
