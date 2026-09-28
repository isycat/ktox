package conformance.stringsurface.s012npcxremoveprefixnpc

// "npc_x".removePrefix("npc_")
fun probe(): String =
    try {
        ("npc_x".removePrefix("npc_")).toString()
    } catch (e: Exception) {
        "threw"
    }
