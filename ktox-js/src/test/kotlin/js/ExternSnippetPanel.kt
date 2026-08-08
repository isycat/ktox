package js

import com.isycat.ktox.annotations.NativeName
import kotlin.reflect.KClass

/**
 * pocket2 KTOX-ISSUES #231 fixture: an extern member with a String/KClass `@NativeName` overload
 * PAIR under one native name — the panorama `Panel.loadLayoutSnippet` shape. The KClass overload
 * must emit EXACTLY what the string overload emits: the native API takes the registered snippet
 * NAME, and the only name a `::class` argument can mean is the class's simple name (the same name
 * the snippet auto-injection registers).
 */
open class ExternSnippetPanel {
    @NativeName("BLoadLayoutSnippet")
    fun loadLayoutSnippet(snippetName: String): Boolean = false

    @NativeName("BLoadLayoutSnippet")
    fun loadLayoutSnippet(snippetView: KClass<*>): Boolean = false
}
