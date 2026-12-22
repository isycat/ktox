// The conformance corpus a backend runs, in shards (ConformanceCorpus.SHARDS) Gradle spreads over test JVMs, and the
// ledger of runtime functions no program executes, which only the union of every shard answers for. A backend applies
// this with `extra["ktoxConformanceLanguage"]` set to the name its ledger file carries (`<language>-unexecuted.txt`).
//
// One JVM transpiling, running and comparing all of the corpus was most of each backend's suite, while the machine's
// other cores sat idle. Each test JVM now records what it ran (ConformanceLedger) into a directory this test task empties
// first, and checkConformanceLedger, which every run of the task ends with, reads them all.

val ktoxConformanceLanguage = extra["ktoxConformanceLanguage"] as String
val ktoxConformanceLedger: File = layout.buildDirectory.dir("ktox-conformance-ledger").get().asFile
val ktoxUnexecutedList: File = file("src/test/resources/conformance/$ktoxConformanceLanguage-unexecuted.txt")

val checkConformanceLedger =
    tasks.register("checkConformanceLedger") {
        description = "Holds conformance/$ktoxConformanceLanguage-unexecuted.txt to what every shard of the corpus executed."
        doLast {
            val parts = ktoxConformanceLedger.listFiles { f -> f.name.startsWith("$ktoxConformanceLanguage-") }.orEmpty()
            if (parts.isEmpty()) return@doLast
            var corpus = 0
            val ran = HashSet<String>()
            val defined = HashSet<String>()
            val executed = HashSet<String>()
            for (part in parts) {
                for (line in part.readLines()) {
                    val kind = line.substringBefore(' ')
                    val value = line.substringAfter(' ')
                    when (kind) {
                        "corpus" -> corpus = value.toInt()
                        "ran" -> ran += value
                        "defined" -> defined += value
                        "executed" -> executed += value
                    }
                }
            }
            // A filtered run executes part of the corpus; only the whole corpus answers for the runtime.
            if (ran.size < corpus) return@doLast
            val listed =
                ktoxUnexecutedList
                    .readLines()
                    .map { it.substringBefore('#').trim() }
                    .filter { it.isNotEmpty() }
                    .toSet()
            val unexecuted = defined - executed
            val newlyUnexecuted = (unexecuted - listed).sorted()
            val nowExecuted = (listed - unexecuted).sorted()
            if (newlyUnexecuted.isNotEmpty() || nowExecuted.isNotEmpty()) {
                throw GradleException(
                    "the $ktoxConformanceLanguage runtime functions no conformance program executes are not " +
                        "conformance/$ktoxConformanceLanguage-unexecuted.txt:\n" +
                        (
                            if (newlyUnexecuted.isEmpty()) {
                                ""
                            } else {
                                "no program executes (add a program that does):\n" + newlyUnexecuted.joinToString("\n") { "  $it" } + "\n"
                            }
                        ) +
                        (if (nowExecuted.isEmpty()) "" else "executed now (take them off the list):\n" + nowExecuted.joinToString("\n") { "  $it" }),
                )
            }
        }
    }

tasks.named<Test>("test") {
    // The shards (and every other test class) over up to four JVMs, one for every two cores: each compiles the transpiler
    // and the Kotlin frontend for itself, which is two thirds of the CPU it uses. Four on a four-core machine took a
    // quarter longer than two.
    maxParallelForks =
        (findProperty("ktox.testForks") as String?)?.toInt()
            ?: (Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, 4)
    systemProperty("ktox.conformance.ledger", ktoxConformanceLedger.absolutePath)
    doFirst {
        ktoxConformanceLedger.deleteRecursively()
        ktoxConformanceLedger.mkdirs()
    }
    finalizedBy(checkConformanceLedger)
}
