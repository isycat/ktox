import com.isycat.ktox.annotations.NativeName

/** Test fixture: a classpath supertype with a @NativeName member method (mirrors dota's AbilityLua). */
interface AbilityFixture {
    @NativeName("GetSpecialValueFor")
    fun getSpecialValueFor(name: String): Float
}
