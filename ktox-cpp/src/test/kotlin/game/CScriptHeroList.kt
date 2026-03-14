package game

import com.isycat.ktox.annotations.NativeName

/**
 * Compiled test dependency interface used to verify that @NativeName annotations
 * on classpath dependencies (not source files) are correctly resolved.
 */
interface CScriptHeroList {
    @NativeName("GetHero")
    fun getHero(nth: Int): String?
}
