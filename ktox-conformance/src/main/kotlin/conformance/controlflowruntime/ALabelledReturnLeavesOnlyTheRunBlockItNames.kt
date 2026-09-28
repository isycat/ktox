package conformance.controlflowruntime.alabelledreturnleavesonlytherunblockitnames

fun probe(): String {
    var s = "a"
    run {
        if (s == "a") return@run
        s = "never"
    }
    s += "b"
    var picked = ""
    for (i in 0..4) {
        run {
            if (i % 2 == 1) return@run
            picked += "$i"
        }
    }
    run named@{
        if (picked.isNotEmpty()) return@named
        s = "never"
    }
    val labelled = run block@{
        if (s == "ab") return@block "early"
        "late"
    }
    return "$s|$picked|$labelled"
}
