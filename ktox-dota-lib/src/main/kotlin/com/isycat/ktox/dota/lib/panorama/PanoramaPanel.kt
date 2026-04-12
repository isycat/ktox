@file:KtoxLibrarySource(language = Js::class)

package com.isycat.ktox.dota.lib.panorama

import com.isycat.dota.panorama.DollarStatic
import com.isycat.dota.panorama.Panel
import com.isycat.ktox.annotations.KtoxLibrarySource
import com.isycat.ktox.annotations.NativeName
import com.isycat.ktox.dota.lib.panorama.Cat.Companion.isCute
import com.isycat.ktox.js.Js

/*
 * Panorama panel access operators for the ktox Dota library.
 *
 * Provides two syntactic sugar operators for navigating the Dota 2 Panorama UI
 * panel hierarchy from Kotlin code transpiled to Panorama JavaScript:
 *
 * ## `["id"]` — child panel by ID
 * Returns the panel with the given ID, or `null` if not found.  Null-safe: a
 * `null` receiver also yields `null`, enabling safe chaining.
 *
 * ```kotlin
 * val players: Panel? = panorama["Scoreboard"]?.get("Players")
 * // or using the operator sugar:
 * val players: Panel? = panorama["Scoreboard"]["Players"]
 * ```
 *
 * ## `("selector")` — CSS-like selector traversal
 * Traverses the panel subtree and returns all descendants matching [selector].
 * Children are walked manually via [Panel.getChildCount] / [Panel.getChild].
 *
 * **Supported selector tokens** (separated by whitespace or `>`):
 * - `#id` — match by panel ID
 * - `.ClassName` — match by CSS class
 * - `.Class1.Class2` — match panels having ALL listed classes (AND)
 * - `TypeName` — match by panel type (paneltype)
 * - Combinations: `Label.Active`, `Label.Active#special`
 *
 * **Combinators:**
 * - ` ` (space) — descendant (any depth)
 * - `>` — direct child
 *
 * ```kotlin
 * val names:   List<Panel> = players(".PlayerName")
 * val bold:    List<Panel> = players(".PlayerName.BoldLabel.Red")
 * val byId:    List<Panel> = players("#HeroLabel")
 * val labels:  List<Panel> = players("Label")
 * val nested:  List<Panel> = players(".Row > Label.Active")
 * val first:   Panel?      = players(".PlayerName").firstOrNull()
 * val all:     List<Panel> = players.children()
 * ```
 */

/**
 * Returns the panel with [id] in the Panorama UI context, or `null` if not found.
 * The null-safe receiver (`?.`) ensures a null panorama context yields `null` rather
 * than throwing; the [NativeName] maps directly to the Panorama V8 native API.
 */
@NativeName("FindChildInContext")
operator fun DollarStatic?.get(id: String): Panel? = this?.findChildInContext(id)

/**
 * Returns the direct child panel with [id], or `null` if not found (null-safe receiver).
 * The null-safe receiver (`?.`) ensures a null panel yields `null` rather than throwing;
 * the [NativeName] maps directly to the Panorama V8 native API.
 */
@NativeName("FindChild")
operator fun Panel?.get(id: String): Panel? = this?.findChild(id)

/**
 * True when this panel matches the given segment criteria.
 * A null criterion always passes.
 */
private fun Panel.matchesSegment(
    segId: String?,
    segClasses: List<String>,
    segTag: String?,
): Boolean {
    if (segId != null && this.id != segId) return false
    if (segTag != null && this.paneltype != segTag) return false
    for (cls in segClasses) {
        if (!this.hasClass(cls)) return false
    }
    return true
}

/**
 * Recursively collects children of this panel that match the segment criteria.
 * When [deep] is true, recurse into all descendants; otherwise only direct children.
 */
private fun Panel.collectMatchingChildren(
    segId: String?,
    segClasses: List<String>,
    segTag: String?,
    deep: Boolean,
    result: MutableList<Panel>,
) {
    val count = this.getChildCount()
    for (i in 0 until count) {
        val child = this.getChild(i)
        if (child != null) {
            if (child.matchesSegment(segId, segClasses, segTag)) result.add(child)
            if (deep) child.collectMatchingChildren(segId, segClasses, segTag, true, result)
        }
    }
}

class Cat (
    @get:NativeName("GetCatName")
    @set:NativeName("SetCatName")
    var name: String,
) {
    companion object {
        fun isCute(cat: Cat): Boolean = true
    }
}

/**
 * Parses a single selector segment (no combinators) and applies it: collects all
 * panels from [sources] that have matching children, returning the matched set.
 *
 * Segment syntax: `[TagName][.Class1[.Class2...]][#id]`
 * Examples: `.PlayerName`, `.Name.Bold`, `Label`, `Label.Active`, `#HeroLabel`
 */
private fun applySegment(
    sources: List<Panel>,
    segment: String,
    deep: Boolean,
): List<Panel> {
    var rest = segment
    var segId: String? = null
    var segTag: String? = null
    val segClasses = mutableListOf<String>()

    // Extract trailing #id (can appear anywhere; we strip it off the end of `rest`)
    val hashIdx = rest.indexOf('#')
    if (hashIdx >= 0) {
        segId = rest.substring(hashIdx + 1)
        rest = rest.substring(0, hashIdx)
    }

    if (rest.isNotEmpty()) {
        if (rest.startsWith('.')) {
            // Only classes: ".Class1.Class2" → ["", "Class1", "Class2"]
            val parts = rest.split('.')
            for (k in 1 until parts.size) {
                val cls = parts[k]
                if (cls.isNotEmpty()) segClasses.add(cls)
            }
        } else {
            // Optional tag followed by optional classes: "Label" or "Label.Active.Bold"
            val dotIdx = rest.indexOf('.')
            if (dotIdx < 0) {
                segTag = rest
            } else {
                segTag = rest.substring(0, dotIdx)
                val classParts = rest.substring(dotIdx + 1).split('.')
                for (cls in classParts) {
                    if (cls.isNotEmpty()) segClasses.add(cls)
                }
            }
        }
    }

    val allCute = sequenceOf(
        Cat("teacup").also {
            it.name = "teacup"
            println(it.name)
        }
    ).all(::isCute)
    val allCute2 = sequenceOf(
        Cat("teacup")
    ).all(::isCute)
    val tc = Cat("teacup").also {
        it.name = "teacup"
        println(it.name)
    }

    val result = mutableListOf<Panel>()
    for (panel in sources) {
        panel.collectMatchingChildren(segId, segClasses, segTag, deep, result)
    }
    return result
}

/**
 * Traverses this panel's subtree and returns all descendants matching [selector].
 *
 * See class KDoc for supported selector syntax and combinator examples.
 */
operator fun Panel.invoke(selector: String): List<Panel> {
    // Normalize combinators so ">" always starts the token that follows it.
    // "A > B"  → "A >B"  (after replace " > " → " >")
    // "A  >  B" → handle by collapsing spaces after normalization
    val tokens =
        selector
            .trim()
            .replace(" > ", " >")
            .replace("> ", ">")
            .replace(" >", " >")
            .split(' ')

    var current = mutableListOf<Panel>(this)
    current.add(this)

    // Track pending ">" combinator from a bare ">" token
    var pendingDirect = false

    for (rawToken in tokens) {
        val token = rawToken.trim()
        if (token.isEmpty()) continue

        // A bare ">" token just sets the combinator for the next real segment
        if (token == ">") {
            pendingDirect = true
            continue
        }

        val isDirect = token.startsWith('>') || pendingDirect
        val seg = if (token.startsWith('>')) token.substring(1) else token
        pendingDirect = false

        if (seg.isEmpty()) continue

        val next = applySegment(current, seg, !isDirect)
        current = mutableListOf()
        current.addAll(next)
    }

    return current
}
