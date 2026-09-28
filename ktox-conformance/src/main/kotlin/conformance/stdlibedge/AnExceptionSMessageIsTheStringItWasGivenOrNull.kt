package conformance.stdlibedge.anexceptionsmessageisthestringitwasgivenornull

fun probe(): String {
    val given = try { throw IllegalStateException("boom") } catch (e: Exception) { e.message ?: "-" }
    val none = try { throw IllegalStateException() } catch (e: Exception) { e.message ?: "-" }
    val length = try { throw IllegalArgumentException("four") } catch (e: Exception) { e.message?.length ?: -1 }
    val isNull = try { throw RuntimeException() } catch (e: Exception) { e.message == null }
    return "${given}|${none}|${length}|${isNull}"
}
