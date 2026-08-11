@file:KtoxLibrarySource(language = Js::class)

package game

import com.isycat.ktox.annotations.KtoxLibrarySource
import com.isycat.ktox.annotations.NativeName
import com.isycat.ktox.js.Js

/**
 * Classpath fixture for an ENGINE type: a member whose only real name is its [NativeName], resolved
 * from the classpath rather than from the transpiled sources. pocket2's panorama `Panel` is this —
 * `@NativeName("Children") fun children()` — and a same-named extension written beside it silently
 * cost the member its native name.
 */
class CompiledNode {
    @NativeName("Children")
    fun children(): List<CompiledNode> = emptyList()
}
