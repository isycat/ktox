plugins {
    kotlin("jvm") version "2.3.10" apply false
    id("com.isycat.maven-central-publisher") version "1.0.0" apply false
}

subprojects {
    // Every test JVM's temporary directory is the task's own, under the build directory, wiped before the task and
    // deleted after it. The suites make a temporary directory per test and never deleted them; %TEMP% on this machine
    // held 379,603 `ktox-*` directories after a few days of builds, and every temporary file and every V8 or LuaJIT the
    // emission checks spawn crawled through it (a JS suite of 20 minutes took 80).
    tasks.withType<Test>().configureEach {
        // Never from the build cache (org.gradle.caching, gradle.properties): a test task's outputs are its results, and
        // an edge executes its tests, whatever an identical checkout answered before.
        outputs.cacheIf { false }
        val scratch = layout.buildDirectory.dir("tmp/test-scratch/$name").get().asFile
        systemProperty("java.io.tmpdir", scratch.absolutePath)
        // One compiler environment alive for the test JVM's life, so parser after parser does not build it again
        // (KotlinParser.KEEP_ENVIRONMENT): half of a small test's time.
        systemProperty("ktox.keepAnalysisEnvironment", "true")
        doFirst {
            scratch.deleteRecursively()
            scratch.mkdirs()
        }
        doLast { scratch.deleteRecursively() }
        // -Pktox.testJvmArgs="<arguments>" adds JVM arguments to every test JVM. CI's one-CPU runners pass
        // -XX:TieredStopAtLevel=1: a test JVM lives a few minutes there, too short for C2's code to pay back the one
        // CPU its compiler threads take from the tests (js's conformance shards took 142-151 s with it, 217 s
        // without). Not to lua's, whose TranspileThroughputGuardTest measures throughput against a budget.
        (findProperty("ktox.testJvmArgs") as String?)?.let { args ->
            jvmArgs(args.split(' ').filter { it.isNotBlank() })
        }
        // CI (build.yml) runs a language module's suite as several jobs, since one ubuntu-slim CPU takes 10-13 of the
        // job's 15 minutes over the whole of it: -Pktox.testGroup=conformance runs only the conformance corpus's shard
        // classes, all of them, so their ledger check (gradle/ktox-conformance-ledger.gradle.kts) still sees every
        // shard; -Pktox.testGroup=others runs every other class, in slices. Unset, the task runs every class.
        when (val group = findProperty("ktox.testGroup")) {
            null -> {}
            "conformance" -> filter.includeTestsMatching("*ConformanceTest*")
            "others" -> filter.excludeTestsMatching("*ConformanceTest*")
            else -> throw GradleException("ktox.testGroup is conformance or others, not $group")
        }
        // -Pktox.testSlice=<i>/<n> runs slice i of n of the task's test classes, each class (with its nested classes)
        // in one slice by its name's hash, the same slice on every machine. CI splits a module's other classes over two
        // or three jobs with it; it never slices the conformance shards, whose ledger check needs one run that saw them
        // all.
        (findProperty("ktox.testSlice") as String?)?.let { slice ->
            val (index, count) =
                slice.split('/').mapNotNull { it.toIntOrNull() }.takeIf { it.size == 2 && it[0] in 1..it[1] }
                    ?: throw GradleException("ktox.testSlice is <i>/<n> with 1 <= i <= n, not $slice")
            exclude { element ->
                val className = element.relativePath.pathString.substringBefore('$').removeSuffix(".class")
                !element.isDirectory && Math.floorMod(className.hashCode(), count) != index - 1
            }
        }
    }
}

allprojects {
    group = "com.isycat"
    // No -Pversion → a SNAPSHOT, never a release-looking version. The core suite releases as 0.4.EVEN
    // (downstream consumer tracks use 0.4.ODD — parity kept even in the snapshot fallbacks: core .2, consumers .1).
    // Dev builds pass -Pversion=local-0.3.8.<n> to publish a cache-busting local build to Maven Local.
    version = properties["version"] ?: "0.0.1-SNAPSHOT"
}

tasks.register<Exec>("docs") {
    description = "Serves the ktox documentation locally using mkdocs. Requires mkdocs to be installed."
    workingDir = projectDir
    commandLine("python3", "-m", "mkdocs", "serve")
}
