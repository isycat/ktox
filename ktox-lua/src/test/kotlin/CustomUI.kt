import com.isycat.ktox.annotations.NativeName

object CustomUI {
    @NativeName("DynamicHudCreate")
    fun dynamicHudCreate(
        playerId: PlayerID,
        panelType: String,
        panelId: String,
        layoutFile: String,
    ) {
    }
}
