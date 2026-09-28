package conformance.languageshapes8.extensionpropertiesandgenericextensionsastringpropertyagener

import kotlin.math.sqrt

val String.vowels: Int get() = count { it in "aeiou" }

val <T> List<T>.second: T get() = this[1]

fun <T> List<T>.swapped(): List<T> = if (size < 2) this else listOf(this[1], this[0]) + drop(2)

fun Int.isPrime(): Boolean = this > 1 && (2..sqrt(this.toDouble()).toInt()).none { this % it == 0 }

val Int.squared: Int get() = this * this

fun String?.orDash(): String = this ?: "-"

fun probe(): String {
    val a = "education".vowels
    val b = listOf(1, 2, 3).second + listOf("x", "yy").second.length
    val c = listOf(1, 2, 3).swapped()
    val d = (1..20).filter { it.isPrime() }
    val e = 7.squared
    val nothing: String? = null
    val f = nothing.orDash() + "x".orDash()
    return "" + a + b + c + d + e + f
}
