package conformance.reservedlocalrename.arenamedlocaldoesnottakethenameofonethefilealreadyhas

fun shadowed(): Int {
    val end_ = 1
    var r = 0
    run {
        val end = 2
        r = end_ * 10 + end
    }
    return r
}

fun probe(): String = "" + shadowed()
