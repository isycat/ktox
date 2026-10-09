package conformance.results.aresultmapscatchingandprintsitself

// `mapCatching` maps a success and catches what the mapping throws into a failure, and leaves a failure as it is;
// `onSuccess` sees a success alone and answers the result it was asked of; a success prints as `Success(value)`.
fun probe(): String {
    val ok = runCatching { 21 }
    val doubled = ok.mapCatching { it * 2 }
    val blown = ok.mapCatching { if (it > 0) throw IllegalStateException("boom") else it }
    val failed: Result<Int> = Result.failure(IllegalArgumentException("bad"))
    val seen = mutableListOf<String>()
    doubled.onSuccess { seen.add("doubled $it") }
    blown.onSuccess { seen.add("never") }
    failed.mapCatching { it + 1 }.onFailure { seen.add("still ${it.message}") }
    return listOf(
        doubled.toString(),
        doubled.isSuccess,
        blown.isFailure,
        blown.exceptionOrNull()?.message,
        failed.mapCatching { it + 1 }.isFailure,
        Result.success("s").toString(),
        Result.success(listOf(1, 2)).onSuccess { seen.add("list of ${it.size}") }.getOrNull(),
        seen,
    ).toString()
}
