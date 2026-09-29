package conformance.innerclass.innerclassesreacheveryouterinstance

val n = 99

class Outer(val n: Int) {
    var log = ""

    fun note(s: String): String {
        log += s
        return log
    }

    inner class Mid(val m: Int) {
        fun sum(): Int = n + m

        inner class In(val i: Int) {
            fun get(): Int = n * 100 + m * 10 + i

            fun outerOf(): Outer = this@Outer

            fun mid(): Mid = this@Mid

            fun sibling(): Mid = Mid(i + 1)

            fun noted(): String = note("i" + i)
        }

        fun make(): In = In(3)
    }
}

fun probe(): String {
    val outer = Outer(7)
    val mid = outer.Mid(2)
    val inner = mid.make()
    val other = mid.In(4)
    return "" + inner.get() + "," + other.get() + "," + inner.outerOf().n + "," + inner.mid().m + "," +
        inner.sibling().sum() + "," + inner.noted() + "," + other.noted() + "," + outer.log
}
