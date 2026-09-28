package conformance.languageshapes9.rangesandprogressionsdowntowithstepuntilwithstepreversedadou

fun probe(): String {
    val down = (10 downTo 1 step 3).toList()
    val up = (0 until 10 step 4).toList()
    val rev = (1..4).reversed().toList()
    val inD = 1.5 in 1.0..2.0
    val outD = 2.5 in 1.0..2.0
    val inC = 'q' in 'a'..'z'
    val sum = (1..100).sum()
    val prog = 1..10 step 4
    val firstLast = "" + prog.first + prog.last
    val empty = (5..1).isEmpty()
    val count = (1..20).count { it % 3 == 0 }
    val longIn = 5_000_000_000L in 1L..10_000_000_000L
    val charList = ('a'..'e' step 2).joinToString("")
    return "" + down + up + rev + "|" + inD + outD + inC + "|" + sum + firstLast + empty + count + longIn + charList
}
