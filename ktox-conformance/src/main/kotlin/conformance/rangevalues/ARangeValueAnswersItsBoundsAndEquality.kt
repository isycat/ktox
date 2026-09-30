package conformance.rangevalues.arangevalueanswersitsboundsandequality

fun bounds(r: IntProgression): String = "" + r.first + ":" + r.last + ":" + r.step

fun probe(): String {
    val r = 1..9
    val stepped = r step 2
    val uneven = 1..10 step 3
    val down = 9 downTo 1 step 3
    val empty = 1..0
    val chars = 'a'..'e'
    val longs = 1L..3L
    val untilEnd = 0 until 5
    val same = 1..9
    return "" + r.first + r.last + r.step + "|" + stepped.first + stepped.last + stepped.step + "|" + uneven.last +
        "|" + down.first + down.last + down.step + "|" + empty.first + empty.last + "|" + chars.first + chars.last +
        chars.step + "|" + longs.last + "|" + untilEnd.last + (untilEnd step 2).last + "|" + bounds(down) +
        bounds(stepped) + "|" + (r == same) + (r == 1..8) + (stepped == (1..9 step 2)) + (empty == (5..4)) +
        (r != same) + (down == (9 downTo 3 step 3)) + (chars == 'a'..'e') + (longs == 1L..3L) +
        (untilEnd == 0..4) + (empty == r)
}
