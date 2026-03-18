import com.isycat.ktox.annotations.NativeName

object PlayerResource {
    @get:NativeName("GetPlayerCount")
    val playerCount: Int = 0

    @NativeName("IsValidPlayer")
    fun isValidPlayer(playerId: Int): Boolean = false

    @NativeName("GetPlayer")
    fun getPlayer(playerId: PlayerID): PlayerController? = null
}
