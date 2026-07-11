@file:KtoxLibrarySource(language = Lua::class)

package game

import com.isycat.ktox.annotations.KtoxLibrarySource
import com.isycat.ktox.lua.Lua

/**
 * Classpath fixtures for GENERIC event-API binding (pocket2 KTOX-ISSUES #44, jar parity):
 * compiled like a Maven-distributed typings jar, so the callee's generic signature
 * (`CompiledEventKey<T>` / `(T) -> Unit`) is only visible through reflection. The
 * `@KtoxLibrarySource` marker is what admits the file's extensions into call-site routing.
 */
class CompiledEventKey<T>(
    val name: String,
)

class CompiledKilledEvent(
    val entindex_killed: CompiledEntityIndex,
)

val COMPILED_KILLED: CompiledEventKey<CompiledKilledEvent> = CompiledEventKey("compiled_killed")

fun <T> onCompiledEvent(
    key: CompiledEventKey<T>,
    handler: (event: T) -> Unit,
    context: Any?,
): Int = key.name.length + handler.hashCode() + (context?.hashCode() ?: 0)

/** Base payload for the raw-string overload — mirrors listenToGameEvent's GameEvent form. */
open class CompiledBaseEvent

/**
 * Raw-string OVERLOAD, mirroring the real dota API: JVM method order is unspecified, so
 * overload selection must discriminate by argument types, not first-match.
 */
fun onCompiledEvent(
    key: String,
    handler: (event: CompiledBaseEvent) -> Unit,
    context: Any?,
): Int = key.length + handler.hashCode() + (context?.hashCode() ?: 0)

/** Jar class with a GENERIC collection return — the element type lives only in metadata. */
class CompiledBattle {
    fun unitIndices(): List<CompiledEntityIndex> = listOf()
}

/** Jar-declared primitive-receiver extension — call sites must route like source ones. */
fun String.compiledShout(): String = this + "!"
