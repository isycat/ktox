package conformance.extensionfunctionname.extensionsonaclasstheiroverloadsanimplicitreceivercallandapr

class Box(var n: Int)
fun Box.bump() { n = n + 1 }
fun Box.add(k: Int) { n = n + k }
fun Box.add(s: String) { n = n + s.length }
fun Box.bumpTwice() {
    bump()
    bump()
}
fun Int.twice(): Int = this * 2
fun probe(): String {
    val b = Box(0)
    b.bump()
    b.add(10)
    b.add("abc")
    b.bumpTwice()
    return "" + b.n + "," + 21.twice()
}
