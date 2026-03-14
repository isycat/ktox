package game

import com.isycat.ktox.annotations.NativeName

/**
 * Compiled test dependency interface used to verify that @NativeName annotations
 * on classpath dependencies (not source files) are correctly resolved.
 */
interface CScriptHeroList {
    @NativeName("GetHero")
    fun getHero(nth: Int): CScriptHeroList

    fun getDog(nth: Int): String?

    @get:NativeName("GetPotato")
    val potato: String

    @get:NativeName("GetPotato2")
    @set:NativeName("SetPotato2")
    var potato2: String

    val potato3: String

    var potato4: String
}
