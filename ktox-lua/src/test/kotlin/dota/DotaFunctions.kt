package dota

import com.isycat.ktox.annotations.NativeName
import com.isycat.ktox.annotations.externalSource

@NativeName("CreateUnitByName")
fun createUnitByName(
    unitName: String,
    origin: Any,
    findClearSpace: Boolean,
    npcOwner: Any?,
    entityOwner: Any?,
    team: Int,
): Unit = externalSource()
