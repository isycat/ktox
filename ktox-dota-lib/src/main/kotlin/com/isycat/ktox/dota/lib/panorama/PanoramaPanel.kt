@file:KtoxLibrarySource(language = Js::class)

package com.isycat.ktox.dota.lib.panorama

import com.isycat.dota.panorama.DollarStatic
import com.isycat.dota.panorama.Panel
import com.isycat.ktox.annotations.KtoxLibrarySource
import com.isycat.ktox.annotations.NativeName
import com.isycat.ktox.js.Js

/**
 * Panorama panel access operators for the ktox Dota library.
 *
 * Provides two syntactic sugar operators for traversing the Panorama UI panel
 * hierarchy from Kotlin code that is transpiled to Dota 2 Panorama JavaScript:
 *
 * ## `["id"]` — direct child by ID
 * Finds the child panel with the given panel ID.  On [DollarStatic] (`panorama`)
 * this searches the entire UI context; on [Panel] it looks for a direct child.
 *
 * ```kotlin
 * val players: Panel = panorama["Scoreboard"]["Players"]
 * ```
 *
 * The `@NativeName` annotation ensures the `[]` operator transpiles directly to
 * the appropriate Panorama method call (`FindChildInContext` / `FindChild`) when
 * used in consumer Kotlin code that is also processed by the ktox JS transpiler.
 *
 * ## `("selector")` — CSS-like selector traversal
 * Traverses the panel subtree and returns all matching descendant panels.
 *
 * Supported selector forms:
 * - `.ClassName` — all descendants with the given CSS class.
 * - `.Class1.Class2` — all descendants with **all** of the listed CSS classes
 *   (AND semantics, chained with `.`).
 * - `#id` — list containing the first descendant with the given panel ID.
 *
 * ```kotlin
 * val names: List<Panel> = panel(".PlayerName")
 * val bold:  List<Panel> = panel(".PlayerName.BoldLabel")
 * val byId:  List<Panel> = panel("#SpecificLabel")
 * ```
 *
 * Multi-step traversal is achieved by chaining operators:
 * ```kotlin
 * val names: List<Panel> = panorama["Scoreboard"]["Players"](".PlayerName")
 * val first: Panel?      = panorama["Scoreboard"]["Players"](".PlayerName").firstOrNull()
 * val all:   List<Panel> = panorama["Scoreboard"]["Players"].children()
 * ```
 */

/**
 * Returns the panel whose ID equals [id] within the Panorama UI context.
 *
 * Transpiles to: `panorama.FindChildInContext(id)`
 *
 * The return type is declared non-null for convenient chaining; the actual JS
 * runtime value may be `null`/`undefined` if no panel with the given ID exists.
 *
 * @param id The panel ID to search for in the current UI context.
 * @return The panel found (non-null contract; may be `null` at JS runtime).
 */
@NativeName("FindChildInContext")
operator fun DollarStatic.get(id: String): Panel = this.findChildInContext(id)

/**
 * Returns the direct child panel whose panel ID equals [id].
 *
 * Transpiles to: `panel.FindChild(id)`
 *
 * The return type is declared non-null for convenient chaining; the actual JS
 * runtime value may be `null`/`undefined` if no direct child with that ID exists.
 *
 * @param id The panel ID to look up among direct children.
 * @return The matching child panel (non-null contract; may be `null` at JS runtime).
 */
@NativeName("FindChild")
operator fun Panel.get(id: String): Panel = this.findChild(id)!!

/**
 * Traverses the panel's subtree and returns all descendant panels matching [selector].
 *
 * The `invoke` free function is bundled in the library's `PanoramaPanel.js`
 * output and is available as a global in the Panorama V8 context.  Consumer
 * code can call it as `invoke(panel, ".selector")` after the library is loaded.
 *
 * Supported selector syntax:
 * - `.ClassName` — all descendants with the given CSS class
 * - `.Class1.Class2` — all descendants having **all** of the listed CSS classes
 * - `#id` — single-element list with the descendant whose panel ID equals `id`
 *
 * @param selector CSS-like selector string beginning with `.` (class) or `#` (ID).
 * @return List of matching descendant panels, empty if none match.
 */
operator fun Panel.invoke(selector: String): List<Panel> {
    if (selector.startsWith("#")) {
        val id = selector.substring(1)
        val found = this.findChildTraverse(id)
        return listOfNotNull(found)
    }
    val parts = selector.split(".")
    // selector ".ClassName"       → parts = ["", "ClassName"]
    // selector ".Class1.Class2"   → parts = ["", "Class1", "Class2"]
    if (parts.size < 2 || parts[1].isEmpty()) return this.children()
    var result = this.findChildrenWithClassTraverse(parts[1])
    for (i in 2 until parts.size) {
        val cls = parts[i]
        result = result.filter { it.hasClass(cls) }
    }
    return result
}

