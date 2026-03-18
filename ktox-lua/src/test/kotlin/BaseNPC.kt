import com.isycat.ktox.annotations.NativeName

interface BaseNPC {
    @get:NativeName("GetUnitName")
    val unitName: String

    @get:NativeName("IsAlive")
    val isAlive: Boolean

    @get:NativeName("GetHealth")
    @set:NativeName("SetHealth")
    var health: Int
}
