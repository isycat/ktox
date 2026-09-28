package conformance.controlflowruntime.breakandcontinueinsideatrybodyreachtheirloop

var trail = ""

fun scan(xs: List<Int>): Int {
    var n = 0
    for (x in xs) {
        try {
            if (x < 0) break
            if (x == 0) continue
            n += x
        } finally {
            trail += "f$x;"
        }
    }
    return n
}

fun nested(): String {
    var out = ""
    outer@ for (a in listOf(1, 2, 3)) {
        for (b in listOf(1, 2, 3)) {
            try {
                try {
                    if (b == 2) continue@outer
                    if (a == 3) break@outer
                    out += "$a$b,"
                } catch (e: IllegalStateException) {
                    out += "never"
                }
            } finally {
                out += "."
            }
        }
    }
    return out
}

fun early(xs: List<Int>): Int {
    for (x in xs) {
        try {
            if (x > 1) return x * 10
        } catch (e: Exception) {
            return -1
        }
    }
    return 0
}

fun probe(): String {
    val s = scan(listOf(1, 0, 2, -1, 5))
    val t = trail
    val n = nested()
    val e = early(listOf(1, 2))
    return "$s|$t|$n|$e"
}
