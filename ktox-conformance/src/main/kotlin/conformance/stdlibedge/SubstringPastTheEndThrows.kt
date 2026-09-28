package conformance.stdlibedge.substringpasttheendthrows

fun probe(): String {
    val past = try { "abc".substring(0, 5) } catch (e: IndexOutOfBoundsException) { "ioobe" }
    val start = try { "abc".substring(4) } catch (e: IndexOutOfBoundsException) { "ioobe" }
    val reversed = try { "abc".substring(2, 1) } catch (e: IndexOutOfBoundsException) { "ioobe" }
    val message = try { "abc".substring(0, 5) } catch (e: IndexOutOfBoundsException) { val m = e.message ?: "-"; if (m.contains("length 3")) "names the length" else m }
    val inside = "abc".substring(1, 2) + "/" + "abc".substring(1) + "/" + "abc".substring(3) + "/" + "abc".substring(0, 0)
    return "${past}|${start}|${reversed}|${message}|${inside}"
}
