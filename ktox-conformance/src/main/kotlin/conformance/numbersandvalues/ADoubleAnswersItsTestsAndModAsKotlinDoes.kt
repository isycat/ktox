package conformance.numbersandvalues.adoubleanswersitstestsandmodaskotlindoes

// A Double's NaN and infinity tests, Kotlin's mod of an Int and of a Double (its sign is the divisor's), and a sequence
// walked once.
fun probe(): String {
    val nan = Double.NaN
    return listOf(
        nan.isNaN(),
        1.0.isNaN(),
        (1.0 / 0.0).isInfinite(),
        1.0.isFinite(),
        nan.isFinite(),
        7.mod(3),
        (-7).mod(3),
        7.mod(-3),
        (-7.5).mod(2.0),
        7.5.mod(-2.0),
        // Printed through its own type: a whole-number Double held as Any prints as an Int on a target with one number
        // type at run time (documented).
        6.0.mod(3.0).toString(),
        (-7.5f).mod(2f),
        sequenceOf(1, 2).constrainOnce().toList(),
    ).joinToString("|")
}
