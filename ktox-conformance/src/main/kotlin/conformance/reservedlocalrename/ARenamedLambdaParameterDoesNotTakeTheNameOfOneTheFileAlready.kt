package conformance.reservedlocalrename.arenamedlambdaparameterdoesnottakethenameofonethefilealready

fun lambdaShadowed(): Int {
    val then_ = 5
    val g = { then: Int -> then_ * 10 + then }
    return g(7)
}

fun probe(): String = "" + lambdaShadowed()
