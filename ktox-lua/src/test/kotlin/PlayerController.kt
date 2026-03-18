import com.isycat.ktox.annotations.NativeName

interface PlayerController {
    @get:NativeName("IsPlayer")
    val isPlayer: Boolean

    @get:NativeName("IsAlive")
    val isAlive: Boolean

    @get:NativeName("GetAssignedHero")
    val assignedHero: BaseNPC

    @get:NativeName("GetTeam")
    val team: Int
}
