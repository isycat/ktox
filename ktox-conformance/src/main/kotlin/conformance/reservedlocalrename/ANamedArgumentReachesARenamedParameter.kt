package conformance.reservedlocalrename.anamedargumentreachesarenamedparameter

fun f(end: Int, then: Int = 2): Int = end * 10 + then

fun probe(): String = "" + f(then = 3, end = 1) + "," + f(end = 4)
