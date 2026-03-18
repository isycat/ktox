package game

import com.isycat.ktox.annotations.NativeName
import com.isycat.ktox.annotations.externalSource

/**
 * Compiled test dependency interface used to verify that @NativeName annotations
 * on classpath dependencies (not source files) are correctly resolved.
 */
class MetaAsFuck {
    val parent: MetaAsFuck = externalSource()
    val potato: String = externalSource()

    fun getPotatoM(): String = externalSource()

    fun getParentM(): MetaAsFuck = externalSource()

    @get:NativeName("GIVEMEParntNativeOKAY")
    val parentN: MetaAsFuck = externalSource()
}
