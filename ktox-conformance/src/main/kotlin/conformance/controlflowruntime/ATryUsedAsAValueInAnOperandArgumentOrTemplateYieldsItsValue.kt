package conformance.controlflowruntime.atryusedasavalueinanoperandargumentortemplateyieldsitsvalue

class Trail {
    var text: String = ""
}

fun risky(k: Int): Int {
    if (k < 0) throw IllegalStateException("neg")
    return k
}

fun sum(a: Int, b: Int): Int =
    1 + try { risky(a) } catch (e: IllegalStateException) { 0 } + try { risky(b) } catch (e: IllegalStateException) { 10 }

fun first(k: Int): Int = listOf(try { risky(k) } catch (e: IllegalStateException) { 0 }).first()

fun traced(k: Int, trail: Trail): Int =
    maxOf(-5, try { risky(k) } catch (e: IllegalStateException) { -1 } finally { trail.text += "f" })

fun label(k: Int): String = "v=" + try { risky(k).toString() } catch (e: IllegalStateException) { "x" }

fun probe(): String {
    val trail = Trail()
    val a = "${sum(1, -1)}${sum(0, 0) + 1}"
    val b = "${first(-3)}"
    val c = "${traced(7, trail)}:${traced(-7, trail)}"
    val d = trail.text
    val e = label(-1)
    return "$a|$b|$c|$d|$e"
}
