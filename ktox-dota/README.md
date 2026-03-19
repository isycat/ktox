# ktox-dota

Root orchestration Gradle plugin for multi-project Dota 2 addon builds.

Plugin id: `com.isycat.ktox-dota`

## Overview

Apply this plugin to the **root project** of a multi-project Dota 2 addon build. It wires the
`:lua` and `:panorama` child projects together, stages output into a local build directory, and
syncs that output to the live Dota addon directories on disk.

## Minimal usage

```kotlin
// settings.gradle.kts
include(":lua")
include(":panorama")

// build.gradle.kts (root project)
plugins { id("com.isycat.ktox-dota") }

dotaAddon {
    projectName = "my_addon"
}
```

## Configuration (`dotaAddon { }`)

| Property | Type | Default | Description |
|---|---|---|---|
| `projectName` | `String` | Gradle project name | Logical name of the addon — used to resolve the Dota addon directory paths. |
| `luaEnabled` | `Boolean` | `true` | When `false`, the `:lua` child project is skipped entirely. |
| `panoramaEnabled` | `Boolean` | `true` | When `false`, the `:panorama` child project is skipped. |
| `luaProjectPath` | `String` | `":lua"` | Gradle project path for the Lua sub-project. |
| `panoramaProjectPath` | `String` | `":panorama"` | Gradle project path for the Panorama sub-project. |
| `generateRootAddonLuaFile` | `Boolean` | `true` | Generates a root `addon_game_mode.lua` that `require`s the Lua entry point. |
| `addonContentDir` | `Directory` | `<root>/content/` | Source-of-truth content directory synced to the live addon content dir. |
| `contentDir` | `Directory` | Steam library auto-detected | Live Dota addon content directory (`content/dota_addons/<name>/`). |
| `vscriptsDir` | `Directory` | Steam library auto-detected | Live Dota addon vscripts directory (`game/dota_addons/<name>/scripts/vscripts/`). |

## Gradle targets

### `buildAddon`

Compiles Kotlin sources for both the `:lua` and `:panorama` child projects without syncing
anything to disk.  Used by all sync targets as their upstream dependency.

```
./gradlew buildAddon
```

---

### `syncAddon`

Full build followed by a sync of all outputs to the live Dota addon directories.

- Runs `buildAddon` (which runs `:lua:build` and `:panorama:build`).
- Syncs staged vscripts → `game/dota_addons/<name>/scripts/vscripts/` via a Gradle [Sync](https://docs.gradle.org/current/dsl/org.gradle.api.tasks.Sync.html) task (stale destination files are automatically deleted).
- Syncs `<root>/content/` → `content/dota_addons/<name>/` (same deletion semantics).

```
./gradlew syncAddon
```

---

### `syncAddonIncremental`

**Fast alternative to `syncAddon`.**  Skips the full Kotlin compilation pipeline and only
re-transpiles the `.kt` files that changed since the last run (using Gradle's `@Incremental`
input tracking).  The symbol index is always rebuilt from all source files so cross-file
`require()` / import paths remain correct.

The outputs are then synced to the live Dota addon directories exactly like `syncAddon`, so
deleted source files automatically lose their corresponding output files in the addon directory.

```
./gradlew syncAddonIncremental
```

> **Tip:** Use this target during active development instead of `syncAddon`.  The Gradle daemon
> stays warm, only changed files are re-parsed and written, and the full Kotlin compiler pipeline
> is bypassed.

---

### `syncLuaToDota`

Syncs the staged vscripts output directory to the live Dota addon vscripts directory.
Depends on `buildAddon`.  Stale Lua files in the destination are deleted automatically.

```
./gradlew syncLuaToDota
```

---

### `syncContentToDota`

Syncs `<root>/content/` (the static asset tree plus generated panorama outputs) to the live
Dota addon content directory.  Depends on `buildAddon`.  Stale files are deleted automatically.

```
./gradlew syncContentToDota
```

---

### `syncLuaToDotaIncremental`

Incremental Lua-only sync.  Runs `transpileKotlinToLua` (incremental), generates the root addon
Lua file if enabled, then syncs the staged vscripts directory to the live addon directory.

```
./gradlew syncLuaToDotaIncremental
```

---

### `syncContentToDotaIncremental`

Incremental Panorama/JS-only sync.  Runs `transpileKotlinToV8Js`, `copyPanoramaLayout`, and
`copyPanoramaStyles` (all incremental), then syncs `<root>/content/` to the live addon content
directory.

```
./gradlew syncContentToDotaIncremental
```

---

### `dev` — live watch

**Blocking task.** Performs a full initial transpile, syncs all outputs to the live Dota addon
directories, then watches both the Lua and Panorama source trees indefinitely.  On every save,
only the changed file is re-transpiled and the new output is mirrored to the live directory
immediately.  Press **Ctrl-C** to stop.

```
./gradlew dev
```

#### Why it is fast

After the initial build, each file save goes through the following hot path:

| Step | Typical cost |
|---|---|
| `WatchService` event delivery | ~0–10 ms |
| 50 ms debounce window (coalesces rapid saves) | 50 ms |
| `parseFile(changedFile)` — one file re-parsed from disk | ~5–20 ms |
| `buildSymbolIndexFromParsed(cache)` — index rebuilt from in-memory PSI, **zero disk I/O** | ~1–5 ms |
| `LuaFileTranspiler` / `V8JsFileTranspiler` — transpile the single changed file | ~5–30 ms |
| `outFile.writeText(result)` + mirror to live addon dir | <1 ms |
| **Total wall-clock** | **~60–100 ms** |

Key design points that keep the hot path short:

- All `KtFile` PSI trees are kept in memory between changes; only the one changed file is
  re-parsed on each event.
- The symbol index is rebuilt from the cached PSI with zero additional disk I/O.
- Lua and Panorama watchers run on separate daemon threads and never block each other.
- The Gradle JVM and the Kotlin PSI environment stay alive between changes — no startup cost.
- The `luaCompileClasspath` / `panoramaCompileClasspath` properties are declared `@Classpath`
  so Gradle resolves the underlying configurations during input fingerprinting (on the execution
  thread, which holds the exclusive resolution lock) before the task action runs.  The resolved
  `Set<File>` values are then passed to daemon threads as plain data — no Gradle state is ever
  accessed off-thread.

#### Comparison

> **Note:** Times below are representative estimates for a medium-sized addon project on modern
> desktop hardware (12+ core CPU, SSD).  Actual times vary with project complexity, number of
> source files, and system resources.

| Scenario | Approximate time |
|---|---|
| `./gradlew syncAddon` (full build, cold Gradle) | 15–30 s |
| `./gradlew syncAddonIncremental` (incremental, warm Gradle daemon) | 2–5 s |
| `dev` hot path (one file changed) | **~60–100 ms** |

---

## Content directory layout

```
<root>/
  content/
    panorama/
      .gitignore              ← ignores scripts/, layout/, styles/
      images/                 ← committed static assets
      scripts/custom_game/    ← generated JS          (gitignored)
      layout/custom_game/     ← copied layout XML      (gitignored)
      styles/custom_game/     ← copied CSS/Sass output (gitignored)
    materials/                ← committed
    models/                   ← committed
    …
```

## Task dependency graph

```
syncAddon
  └─ buildAddon
       ├─ :lua:build          ← full Kotlin compile + transpile
       └─ :panorama:build     ← full Kotlin compile + transpile
  ├─ syncLuaToDota            ← Sync staged vscripts → live vscripts dir
  └─ syncContentToDota        ← Sync content/ → live content dir

syncAddonIncremental
  ├─ syncLuaToDotaIncremental
  │    └─ :lua:transpileKotlinToLua  (incremental)
  └─ syncContentToDotaIncremental
       ├─ :panorama:transpileKotlinToV8Js  (incremental)
       ├─ :panorama:copyPanoramaLayout
       └─ :panorama:copyPanoramaStyles

dev  (blocking watch — no task dependencies, manages lifecycle internally)
     initial build: full transpile → sync all outputs to live addon dirs
     hot path:      re-transpile changed file → mirror output to live addon dir
```
