import com.isycat.ktox.annotations.NativeName

interface BaseNPC {
    @get:NativeName("GetUnitName")
    val unitName: String

    @get:NativeName("IsAlive")
    val isAlive: Boolean

    @get:NativeName("GetHealth")
    @set:NativeName("SetHealth")
    var health: Int

    @get:NativeName("IsNull")
    val isNull: Boolean

    @NativeName("RemoveSelf")
    fun removeSelf()
}

interface ModifierFixture {
    @get:NativeName("GetParent")
    val parent: BaseNPC
}

@NativeName("CFixtureNPC")
interface RenamedNPC {
    @get:NativeName("GetUnitName")
    val unitName: String

    @NativeName("RemoveSelf")
    fun removeSelf()
}
