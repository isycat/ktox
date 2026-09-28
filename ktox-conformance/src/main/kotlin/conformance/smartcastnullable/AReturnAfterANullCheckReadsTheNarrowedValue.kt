package conformance.smartcastnullable.areturnafteranullcheckreadsthenarrowedvalue

fun orDash(x: String?): String {
    if (x == null) return "-"
    return x
}

fun probe(): String = orDash(null) + "|" + orDash("v")
