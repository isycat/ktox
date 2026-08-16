@file:KtoxLibrarySource(language = Js::class)

package game

import com.isycat.ktox.annotations.KtoxLibrarySource
import com.isycat.ktox.annotations.NativeName
import com.isycat.ktox.js.Js

/**
 * Classpath fixture for a NATIVE CALLABLE typed through an interface's `operator fun invoke` —
 * dota-panorama-types' `DollarStatic` behind `@NativeName("$") val panorama`. The native the val
 * names IS a function, so a call through it must emit the plain call form: the member form was
 * `$.invoke is not a function` in game, from a clean transpile.
 */
interface CompiledDollar {
    operator fun invoke(selector: String): String
}

@NativeName("probeDollar")
val compiledDollar: CompiledDollar get() = error("typings only — the native carries the value")
