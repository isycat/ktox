package game

import com.isycat.ktox.annotations.NativeName
import com.isycat.ktox.annotations.externalSource

/**
 * #180 fixture: an extern that is IMPORTED but is NOT the receiver's type. Its `@NativeName` member
 * shares its source name with the call under test, so a by-name scan over the file's imports would
 * happily lend `Vanish` to a receiver of a completely unrelated (or unknown) type. Nothing may.
 */
class ImportBaitNPC {
    @NativeName("Vanish")
    fun vanish(): Unit = externalSource()
}
