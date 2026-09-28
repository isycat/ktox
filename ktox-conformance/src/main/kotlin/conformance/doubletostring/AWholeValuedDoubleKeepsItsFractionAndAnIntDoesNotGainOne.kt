package conformance.doubletostring.awholevalueddoublekeepsitsfractionandanintdoesnotgainone

fun probe(): String {
    val whole = 1.0
    val third = 2.5
    val counted = 4
    val averaged = 10.0 / 5
    return "" + whole + "," + third + "," + counted + "," + averaged + "," + whole.toString()
}
