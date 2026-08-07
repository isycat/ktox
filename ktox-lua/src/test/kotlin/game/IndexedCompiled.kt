package game

import com.isycat.ktox.annotations.NativeName

/**
 * Classpath fixture for value-class PROPERTY typing (pocket2 KTOX-ISSUES #44): compiled like a
 * dependency jar, so `entityIndex`'s getter is name-mangled (`getEntityIndex-<hash>`) and its
 * JVM signature reports the ERASED primitive — only kotlin-reflect metadata sees the value class.
 */
@JvmInline
value class CompiledEntityIndex(
    val value: Int,
)

class IndexedCompiled {
    val entityIndex: CompiledEntityIndex = CompiledEntityIndex(0)

    fun nextIndex(): CompiledEntityIndex = CompiledEntityIndex(1)
}

/** Base for the source-interface-extends-jar-type shape (`interface PocketUnit : BaseNPCCreature`). */
interface CompiledIndexedBase {
    val entityIndex: CompiledEntityIndex
        get() = CompiledEntityIndex(0)
}

/** Compiled SUBTYPE of the base, for the two-hop receiver chain (`PocketUnit :
 * BaseNPCCreature(jar)`, extension declared on a jar type deeper up). */
@NativeName("CCompiledBeast")
interface CompiledIndexedBeast

/** Compiled SUBTYPE of the native, for the two-hop receiver chain. */
interface CompiledIndexedCreature : CompiledIndexedBeast, CompiledIndexedBase
