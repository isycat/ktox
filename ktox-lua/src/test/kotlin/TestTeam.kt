import com.isycat.ktox.annotations.NativeName

/**
 * Mirrors a Dota enum (e.g. DOTATeam): an external enum whose constants carry a
 * `@NativeName` mapping each entry to a bare Lua global constant.  Used to verify that
 * `TestTeam.BAD` lowers to the global `TEAM_BAD`, not `TestTeam:TEAM_BAD()` (nil global).
 */
@NativeName("Team_t")
enum class TestTeam(val v: Int) {
    @NativeName("TEAM_GOOD")
    GOOD(1),

    @NativeName("TEAM_BAD")
    BAD(2),

    // No entry-level @NativeName: the Kotlin name already matches the Lua global. Because the
    // enum *type* is @NativeName-annotated, this must still lower to the bare global `PLAIN`.
    PLAIN(3),
}
