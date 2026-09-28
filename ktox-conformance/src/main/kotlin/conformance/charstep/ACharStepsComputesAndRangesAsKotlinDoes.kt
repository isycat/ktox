package conformance.charstep.acharstepscomputesandrangesaskotlindoes

fun probe(): String {
    var c = 'a'
    c++
    val d = c + 1
    val e = 'z' - 'a'
    val range = ('a'..'e').joinToString("")
    var f = 'm'
    val old = f++
    val new = --f
    var g = 'q'
    g--
    val code = c.code
    var walked = ""
    for (k in 'a'..'c') walked += k
    return "$c|$d|$e|$range|$old|$f|$new|$g|$code|$walked|${c == 'b'}"
}
