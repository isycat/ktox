package conformance.languageshapes3.asealedexpressiontreeevaluatesandprints

sealed class Expr

class Num(val v: Int) : Expr()

class Add(val l: Expr, val r: Expr) : Expr()

class Mul(val l: Expr, val r: Expr) : Expr()

class Neg(val e: Expr) : Expr()

fun eval(e: Expr): Int =
    when (e) {
        is Num -> e.v
        is Add -> eval(e.l) + eval(e.r)
        is Mul -> eval(e.l) * eval(e.r)
        is Neg -> -eval(e.e)
    }

fun show(e: Expr): String =
    when (e) {
        is Num -> "" + e.v
        is Add -> "(" + show(e.l) + "+" + show(e.r) + ")"
        is Mul -> show(e.l) + "*" + show(e.r)
        is Neg -> "-" + show(e.e)
    }

fun probe(): String {
    val e = Add(Num(2), Mul(Num(3), Neg(Num(4))))
    return show(e) + "=" + eval(e)
}
