package com.example.features

/**
 * Demonstrates newly supported C++ transpilation features:
 *   - Scope functions: let, also, apply, run, takeIf, takeUnless
 *   - Destructuring declarations → C++17 structured bindings
 *   - `typealias` → C++ `using` declaration
 *   - Function types → std::function
 *   - String interpolation via ktox::toString (works for any streamable type)
 *   - `super.method()` → Base::method()
 *   - Multiple interface inheritance → multiple public bases in C++
 *   - `operator invoke` → operator()
 *   - `sortedWith { comparator }` → ktox::sortedWith
 *   - `lastOrNull { predicate }` → std::find_if on reverse iterators
 *   - `.reversed()` on any type → ktox::reversed
 *   - `[[noreturn]]` attribute for Nothing-returning functions
 */

// typealias examples
typealias Score = Int
typealias NamedScore = Pair<String, Int>
typealias Transformer = (Int) -> Int

// Higher-order function using function types
fun transform(
    x: Int,
    op: Transformer,
): Int = op(x)

fun applyTwice(
    x: Int,
    op: Transformer,
): Int = op(op(x))

fun demoNewLet(): Int {
    val x = 5
    return x.let { it * 2 }
}

fun demoNewAlso(): String {
    var log = ""
    // var (not val) here because ktox::also takes T& (non-const ref) — const auto would fail
    var x = 42
    val result = x.also { log = "value=$it" }
    return "$result:$log"
}

fun demoNewRun(): String {
    val greeting =
        run {
            val prefix = "Hello"
            val world = "World"
            "$prefix, $world!"
        }
    return greeting
}

fun demoNewTakeIf(): Int {
    val n = 7
    val result = n.takeIf { it > 5 } ?: -1
    return result
}

fun demoNewTakeUnless(): Int {
    val n = 7
    val result = n.takeUnless { it > 100 } ?: -1
    return result
}

fun demoDestructuring(): String {
    val pair = Pair(10, "hello")
    val (num, str) = pair
    return "$str:$num"
}

fun demoTypealias(): Int {
    val score: Score = 100
    return transform(score, { n: Int -> n + 50 })
}

fun demoFunctionType(): Int {
    val doubled: Transformer = { x: Int -> x * 2 }
    return applyTwice(3, doubled)
}

fun demoStringInterpolation(): String {
    val name = "World"
    val count = 42
    return "Hello, $name! Count: $count"
}

// ---- lastOrNull with predicate ----

fun demoLastOrNull(): String {
    val nums = listOf(1, 2, 3, 4, 5, 6)
    val lastEven = nums.lastOrNull { it % 2 == 0 }
    return "lastEven=${lastEven ?: -1}"
}

// ---- reversed works on any type ----

fun demoReversed(): String {
    val s = "hello"
    val nums = listOf(1, 2, 3)
    val rev = nums.reversed()
    return "${s.reversed()}:${rev.size}"
}

// ---- sortedWith with custom comparator ----

fun demoSortedWith(): String {
    val nums = mutableListOf(3, 1, 4, 1, 5, 9, 2, 6)
    val desc = nums.sortedWith { a, b -> b - a }
    return "first=${desc.first()}"
}

// ---- Multiple interface implementation ----

interface Printable {
    fun print(): String
}

interface Serializable {
    fun serialize(): String
}

class Document(
    val content: String,
) : Printable,
    Serializable {
    override fun print(): String = content

    override fun serialize(): String = "doc:$content"
}

fun demoMultiInterface(): String {
    // var (not val) to avoid const auto — Document's methods are not const in C++
    var d = Document("hello")
    return "${d.print()},${d.serialize()}"
}

// ---- super.method() ----

open class Vehicle(
    val brand: String,
) {
    open fun describe(): String = "Vehicle:$brand"
}

class Car(
    brand: String,
    val model: String,
) : Vehicle(brand) {
    override fun describe(): String = super.describe() + ":$model"
}

fun demoCar(): String {
    // var (not val) to avoid const auto — Car's methods are not const in C++
    var c = Car("Toyota", "Corolla")
    return c.describe()
}

// ---- operator invoke ----

class Multiplier(
    val factor: Int,
) {
    operator fun invoke(x: Int): Int = x * factor
}

fun demoInvoke(): Int {
    // var (not val) to avoid const auto — operator() is not const in C++
    var triple = Multiplier(3)
    return triple(5)
}

// ---- [[noreturn]] for Nothing-returning functions ----

fun panic(msg: String): Nothing = throw RuntimeException(msg)
