package conformance.safefalseresult.avaluetypedbyatypeparameterthroughasafechain

class Cell<T>(val value: T)

class Shelf<T>(val cell: Cell<T>?)

fun <T> read(s: Shelf<T>?): T? = s?.cell?.value

fun probe(): String = "" + read(Shelf(Cell(false))) + "," + (read(Shelf(Cell(false))) == false)
