package com.isycat.ktox.panorama

import java.io.File

/**
 * Shared logic for auto-registering the Panorama `<scripts>` block in layout XML.
 *
 * Used by every path that stages a layout, so none of them can diverge: the layout PRODUCERS
 * themselves — a producer stages a FINISHED layout, never a scriptless one (KTOX-ISSUES #239) — the
 * one-shot [InjectPanoramaScriptsTask] that sweeps the whole tree, and the `dev` watch task
 * (incremental hot reload). Every layout, however it was produced (compiled `.dota.xml.kts`, copied
 * plain `.xml`, or mirrored on watch), ends up with the same generated `<scripts>` block listing every
 * transpiled JS file. Layout authors hand-list nothing.
 *
 * Panorama has no module system, so each layout must `<include src=…>` the script files it needs, and
 * each `CustomUIElement` layout is an isolated JS context — so the full script set is included in
 * every layout. Nothing runs merely by being included (entry points run from a panel `onload`), so
 * including the full set is safe; only the layout's own `onload` executes in its JS context.
 */
object PanoramaScriptInjector {
    private val SCRIPTS_BLOCK = Regex("""[ \t]*<scripts>.*?</scripts>""", RegexOption.DOT_MATCHES_ALL)
    private val ROOT_OPEN = Regex("""<root\b[^>]*>""")

    /**
     * Rewrites the `<scripts>` block of every layout `.xml` under [layoutRoot] to include every
     * transpiled JS file under [scriptsRoot]. Idempotent: an existing `<scripts>…</scripts>` is
     * replaced, so it always reflects the current transpiler output. No-op when either directory is
     * absent or there are no scripts yet.
     */
    fun injectAll(
        layoutRoot: File,
        scriptsRoot: File,
    ) {
        if (!layoutRoot.exists()) return
        val block = scriptsBlock(scriptsRoot)
        if (block.isEmpty()) return
        layoutRoot
            .walkTopDown()
            .filter { it.isFile && it.extension == "xml" }
            .forEach { xml ->
                val original = xml.readText()
                val rewritten = injectInto(original, block)
                if (rewritten != original) xml.writeText(rewritten)
            }
    }

    /**
     * Builds the `<scripts>` block listing every `.js` under [scriptsRoot]. Include-time
     * ordering is REAL: emitted `class X extends Y` runs at include, so a base class sorting
     * after its subclass is a ReferenceError (KTOX-ISSUES #28). Scripts order by the
     * extends-DEPENDENCY graph (a file's base-class files include first); everything
     * unconstrained keeps the deterministic runtime-helpers-first + name order. Returns `""`
     * when there are no scripts.
     */
    fun scriptsBlock(scriptsRoot: File): String {
        if (!scriptsRoot.exists()) return ""
        val rel =
            scriptsRoot
                .walkTopDown()
                .filter { it.isFile && it.extension == "js" }
                .map { it.relativeTo(scriptsRoot).invariantSeparatorsPath }
                .toList()
        if (rel.isEmpty()) return ""

        // ktox_lib.js first: it is the runtime ktox_panorama.js and every emitted file call into. The runtime library
        // written in Kotlin next, which it calls into as well and a program's top-level code may call as it loads.
        val priority = listOf("ktox_lib.js", "ktox_panorama.js", "PanoramaPanel.js")
        val runtimeLibrary = com.isycat.ktox.core.KtoxKotlinRuntime.LIBRARY_PACKAGE.replace('.', '/') + "/"
        fun rank(f: String): Int {
            val name = priority.indexOf(f.substringAfterLast('/')).let { if (it == -1) priority.size else it }
            return when {
                name == 0 -> 0
                f.startsWith(runtimeLibrary) -> 1
                else -> name + 1
            }
        }
        val seedOrder = rel.sortedWith(compareBy({ f -> rank(f) }, { f -> f }))

        // extends-graph: which file DECLARES each class, and which classes each file extends.
        val classRegex = Regex("""\bclass\s+([A-Za-z_$][\w$]*)""")
        val extendsRegex = Regex("""\bclass\s+[A-Za-z_$][\w$]*\s+extends\s+([A-Za-z_$][\w$]*)""")
        val declaredIn = HashMap<String, String>()
        val extendedClasses = HashMap<String, Set<String>>()
        for (path in seedOrder) {
            val text = File(scriptsRoot, path).readText()
            classRegex.findAll(text).forEach { declaredIn.putIfAbsent(it.groupValues[1], path) }
            extendedClasses[path] = extendsRegex.findAll(text).map { it.groupValues[1] }.toSet()
        }
        val seedIndex = seedOrder.withIndex().associate { (i, f) -> f to i }
        val dependsOn =
            seedOrder.associateWith { file ->
                extendedClasses[file]
                    .orEmpty()
                    .mapNotNull { declaredIn[it] }
                    .filter { it != file }
                    .sortedBy { seedIndex[it] }
            }

        // Depth-first in seed order, dependencies first: bases always precede their subclasses,
        // unconstrained files keep the seed order, and a (pathological) cycle degrades to the
        // seed order instead of hanging.
        val ordered = ArrayList<String>(seedOrder.size)
        val placed = HashSet<String>()
        fun place(
            file: String,
            visiting: MutableSet<String>,
        ) {
            if (file in placed || !visiting.add(file)) return
            dependsOn[file]?.forEach { place(it, visiting) }
            visiting.remove(file)
            placed.add(file)
            ordered.add(file)
        }
        for (file in seedOrder) place(file, mutableSetOf())

        return buildString {
            append("    <scripts>\n")
            for (path in ordered) {
                append("        <include src=\"file://{resources}/scripts/custom_game/")
                append(path)
                append("\" />\n")
            }
            append("    </scripts>")
        }
    }

    /**
     * Replaces an existing `<scripts>…</scripts>` block, or inserts a fresh one immediately after
     * the opening `<root>` tag. Returns [xml] unchanged when there is nothing to inject or no
     * `<root>` element is present.
     */
    fun injectInto(
        xml: String,
        scriptsBlock: String,
    ): String {
        if (scriptsBlock.isEmpty()) return xml

        val existing = SCRIPTS_BLOCK.find(xml)
        if (existing != null) {
            // The match consumes the block's leading indentation, so the replacement must carry
            // its own — trimming here would deindent the block on every re-injection.
            return xml.replaceRange(existing.range, scriptsBlock)
        }

        val rootOpen = ROOT_OPEN.find(xml) ?: return xml
        val insertAt = rootOpen.range.last + 1
        return buildString {
            append(xml, 0, insertAt)
            append('\n')
            append(scriptsBlock)
            append(xml, insertAt, xml.length)
        }
    }
}
