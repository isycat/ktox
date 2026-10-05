package conformance.timemarks.atimemarkmeasuresforward

import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

// A monotonic mark measures time forward from when it was made: what has elapsed is not negative and not long, a mark
// moved a second later has not passed yet and one moved a second earlier has; durations add and compare.
fun probe(): String {
    val mark = TimeSource.Monotonic.markNow()
    val elapsed = mark.elapsedNow()
    val later = mark + 1.seconds
    val earlier = mark - 1.seconds
    return listOf(
        elapsed >= Duration.ZERO,
        elapsed < 10.seconds,
        later.hasPassedNow(),
        earlier.hasPassedNow(),
        later.hasNotPassedNow(),
        (500.milliseconds + 1.seconds).inWholeMilliseconds,
        2.seconds > 1500.milliseconds,
    ).toString()
}
