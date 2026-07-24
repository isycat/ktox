@file:KtoxLibrarySource(language = Js::class)

package game

import com.isycat.ktox.annotations.KtoxLibrarySource
import com.isycat.ktox.js.Js

/**
 * Classpath fixture (compiled like a Maven-distributed ktox library): call sites for
 * jar-declared extensions must route to the bundled scoped function (KTOX-ISSUES #16).
 * The `@KtoxLibrarySource` marker is what admits the file's extensions into routing.
 */
fun String.compiledShout(): String = this + "!"
