package conformance.notnullassertion.afailednonnullassertionisanullpointerexception

class Box(val n: Int)

fun find(k: Int): Box? = if (k > 0) Box(k) else null

fun label(s: String?): String =
    try {
        s!!.length.toString()
    } catch (e: NullPointerException) {
        "npe"
    } catch (e: Exception) {
        "other"
    }

fun count(k: Int): String =
    try {
        find(k)!!.n.toString()
    } catch (e: NullPointerException) {
        "npe"
    }

fun probe(): String = label(null) + "," + label("abc") + "," + count(0) + "," + count(4)
