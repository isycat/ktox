package com.isycat.ktox.lua.fixtures

import com.isycat.ktox.annotations.NativeName

/**
 * An engine enum two of whose entries are ONE value, with nothing to choose between them: neither name marks a range,
 * so a value of it does not say which entry it came from. Every identity read on such a value is refused rather than
 * answered with a guess — unlike [EngineTeam], whose duplicate is the range marker FIRST and whose values therefore
 * mean GOODGUYS.
 *
 * The engine has these: a flag enum whose 64-bit values truncate to the same 32-bit number in the vscript VM.
 */
@NativeName("EngineAmbiguous_t")
enum class EngineAmbiguous(
    val value: Int,
) {
    @NativeName("ENGINE_AMBIGUOUS_ONE")
    ONE(0),

    @NativeName("ENGINE_AMBIGUOUS_OTHER")
    OTHER(0),
}
