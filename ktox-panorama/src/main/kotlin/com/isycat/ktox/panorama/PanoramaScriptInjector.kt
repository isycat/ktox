package com.isycat.ktox.panorama

import java.io.File

/**
 * Shared logic for auto-registering the Panorama `<scripts>` block in layout XML.
 *
 * Used by BOTH the one-shot [InjectPanoramaScriptsTask] (full build) and the `dev` watch task
 * (incremental hot reload), so the two code paths can never diverge: every layout — however it was
 * produced (compiled `.dota.xml.kts`, copied plain `.xml`, or mirrored on watch) — ends up with the
 * same generated `<scripts>` block listing every transpiled JS file. Layout authors hand-list nothing.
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
     * Builds the `<scripts>` block listing every `.js` under [scriptsRoot]. Stable, deterministic
     * order: the runtime + library helpers first (purely conventional — nothing runs at include
     * time), then the rest sorted. Returns `""` when there are no scripts.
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

        val priority = listOf("ktox_panorama.js", "PanoramaPanel.js")
        val ordered =
            rel.sortedWith(
                compareBy(
                    { f -> priority.indexOf(f.substringAfterLast('/')).let { if (it == -1) priority.size else it } },
                    { f -> f },
                ),
            )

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
            return xml.replaceRange(existing.range, scriptsBlock.trimStart())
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
