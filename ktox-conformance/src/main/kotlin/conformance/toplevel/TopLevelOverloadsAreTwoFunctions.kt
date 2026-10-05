package conformance.toplevel.topleveloverloadsaretwofunctions

// Top-level functions of one name and different parameters are different functions, each called by the arguments it
// takes - by count, by type, a function value or a value, a vararg or one - and each answers what its body answers.
fun area(side: Int): Int = side * side

fun area(width: Int, height: Int): Int = width * height

fun area(label: String): Int = label.length

fun pick(supplier: () -> Int): Int = supplier() + 100

fun pick(value: Int): Int = value

fun total(vararg values: Int): Int = values.sum()

fun total(value: Int): Int = -value

fun probe(): String {
    val squares = listOf(1, 2).map { area(it) }
    return listOf(area(3), area(2, 5), area("abcd"), pick { 7 }, pick(7), total(1, 2, 3), total(4), total()).joinToString(",") +
        " " + squares
}
