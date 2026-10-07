package conformance.pairtypes.apairholdsthetypeskotlingaveit

// A Pair and a Triple hold the types Kotlin gave them: a String literal is a String, with a length and the String
// functions, and a null is the nullable value it stands for.
fun probe(): String {
    val p = Pair(1, "ab")
    val q = "cd" to 2
    val t = Triple("xyz", null, 'c')
    return "${p.second.length},${q.first.uppercase()},${t.first.length},${t.second == null},${t.third},$p,$q,$t"
}
