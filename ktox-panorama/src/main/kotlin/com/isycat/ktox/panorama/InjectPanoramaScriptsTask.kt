package com.isycat.ktox.panorama

import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.tasks.InputDirectory
import org.gradle.work.DisableCachingByDefault
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

/**
 * Auto-registers Panorama scripts: rewrites the `<scripts>` block of every layout `.xml` in
 * [layoutDir] to include **every** transpiled JS file under [scriptsDir].
 *
 * Why this exists: Panorama has no module system, so each layout must list the script files it
 * needs via `<include src=…>`. Maintaining those lists by hand is error-prone and couples authors
 * to the build's file layout — so ktox owns it. Because entry points run from a panel `onload`
 * (never as code on script import), nothing executes merely by being included, so it is safe and
 * simplest to include the full set in every layout; only the layout's own `onload` runs in its
 * own JS context. (Each `CustomUIElement` layout is an isolated JS context, so the scripts a HUD
 * needs must be present in that HUD's own layout — they cannot be centralized in the manifest.)
 *
 * The block is regenerated every run (any existing `<scripts>…</scripts>` is replaced), so it is
 * idempotent and always reflects the current transpiler output. Layout authors write **no**
 * `<include>` tags.
 */
@DisableCachingByDefault(because = "Rewrites layout <scripts> in place each run; not a cacheable computation")
abstract class InjectPanoramaScriptsTask : DefaultTask() {
    /** Directory of transpiled JS (the `scripts/custom_game` output). */
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val scriptsDir: DirectoryProperty

    /**
     * Directory of compiled/copied layout `.xml` files. Read and rewritten in place, so it is
     * declared `@Internal` (it is produced by upstream tasks this one `mustRunAfter`).
     */
    @get:Internal
    abstract val layoutDir: DirectoryProperty

    @TaskAction
    fun inject() {
        // Delegates to the shared [PanoramaScriptInjector] so the full-build and `dev` watch paths
        // use one implementation and can never diverge.
        PanoramaScriptInjector.injectAll(
            layoutRoot = layoutDir.get().asFile,
            scriptsRoot = scriptsDir.get().asFile,
        )
    }
}
