package conformance.languageshapes9.sealedclassesdataclassesandanobjectunderasealedclassexhausti

sealed class Expr {
    data class Num(val v: Int) : Expr()

    data class Add(val l: Expr, val r: Expr) : Expr()

    data class Mul(val l: Expr, val r: Expr) : Expr()

    object Zero : Expr()
}

fun eval(e: Expr): Int =
    when (e) {
        is Expr.Num -> e.v
        is Expr.Add -> eval(e.l) + eval(e.r)
        is Expr.Mul -> eval(e.l) * eval(e.r)
        Expr.Zero -> 0
    }

fun show(e: Expr): String =
    when (e) {
        is Expr.Num -> "" + e.v
        is Expr.Add -> "(" + show(e.l) + "+" + show(e.r) + ")"
        is Expr.Mul -> show(e.l) + "*" + show(e.r)
        Expr.Zero -> "0"
    }

fun probe(): String {
    val e = Expr.Add(Expr.Num(2), Expr.Mul(Expr.Num(3), Expr.Num(4)))
    val copy = e.copy(r = Expr.Zero)
    val (left, right) = e
    val set = setOf(Expr.Num(1), Expr.Num(1), Expr.Num(2)).size
    return "" + eval(e) + show(e) + "|" + eval(copy) + show(copy) + "|" + left + (right is Expr.Mul) + set + (Expr.Num(5) == Expr.Num(5))
}
