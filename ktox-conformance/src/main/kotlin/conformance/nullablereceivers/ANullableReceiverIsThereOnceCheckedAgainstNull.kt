package conformance.nullablereceivers.anullablereceiveristhereoncecheckedagainstnull

// A nullable receiver checked against null is there: `this` read after the check is the value, and so is the
// receiver of a member called on it, `this` written or left implicit.
fun String?.orBlank(): String = if (this == null) "" else this

fun String?.lengthOrMinus(): Int = if (this != null) this.length else -1

fun String?.implicitLength(): Int = if (this != null) length else -1

fun String?.isYes(): Boolean = this != null && this.lowercase() == "yes"

fun String?.firstOr(fallback: Char): Char {
    if (this == null || isEmpty()) return fallback
    return this[0]
}

fun Int?.doubled(): Int {
    if (this == null) return 0
    return this * 2
}

class Box(val label: String)

fun Box?.describe(): String = if (this == null) "none" else "box " + label

fun probe(): String {
    val none: String? = null
    val some: String? = "Yes"
    val noBox: Box? = null
    val noInt: Int? = null
    return listOf(
        none.orBlank(),
        some.orBlank(),
        none.lengthOrMinus(),
        some.lengthOrMinus(),
        none.implicitLength(),
        some.implicitLength(),
        none.isYes(),
        some.isYes(),
        none.firstOr('-'),
        some.firstOr('-'),
        "".firstOr('-'),
        noInt.doubled(),
        21.doubled(),
        noBox.describe(),
        Box("b").describe(),
    ).joinToString("|")
}
