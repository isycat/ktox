package com.isycat.ktox.core

/**
 * An enum whose entries ARE values of the host: a `@NativeName` enum TYPE (the engine's own enum, whose entries are its
 * globals or its enum object's members) or one whose entries carry `@ReplaceReferencesWithLiteral` (the value itself).
 *
 * Only the value reaches the target — a number, in every enum the dota bindings declare — so nothing the Kotlin enum
 * knows about its entries survives: `name`, `ordinal`, `entries`, `valueOf` and the natural order are all facts about
 * the DECLARATION. Core has the declaration ([nativeEnumOf] reads it off the classpath), so it lowers each of them to
 * the Kotlin a person would write by hand, and every target renders that with what it already has.
 */
data class NativeEnum(
    /** The Kotlin FQN, as [KtoxAnalysis.typeShapeOf] answers it. */
    val fqn: String,
    /** The enum's own `@NativeName` (the engine's enum object in JS), or null when only its entries carry one. */
    val classNativeName: String?,
    /** Its entries in DECLARATION order — the order `ordinal` and `entries` are about. */
    val entries: List<NativeEnumEntry>,
) {
    val simpleName: String get() = fqn.substringAfterLast('.')

    /**
     * Entries that share their value with an EARLIER entry, mapped to it — the engine's own aliases
     * (`DOTA_TEAM_FIRST` is `DOTA_TEAM_GOODGUYS`, value 2). At runtime they are ONE value, so which entry a value
     * came from is not a question the target can answer: everything that reads an entry's identity is refused for
     * such an enum rather than answered with a guess.
     */
    val aliases: Map<String, String> =
        LinkedHashMap<String, String>().also { found ->
            val seen = HashMap<String, String>()
            for (entry in entries) {
                val value = entry.numericValue ?: continue
                val first = seen.putIfAbsent(value, entry.name)
                if (first != null) found[entry.name] = first
            }
        }

    /** Whether the entries' values RISE with their declaration order, which makes the host's order Kotlin's order. */
    val orderMatchesDeclaration: Boolean =
        entries.mapNotNull { it.numericValue?.toLongOrNull() }.let { values ->
            values.size == entries.size && values.zipWithNext().all { (a, b) -> a < b }
        }

    /**
     * The entry a RUNTIME value answers as, per value — the only thing a value can say about itself when the engine
     * gives several entries the same one.
     *
     * The engine's duplicates are its own range markers: `DOTA_TEAM_FIRST` is where the teams begin and
     * `DOTA_TEAM_GOODGUYS` is a team, both value 2; `DOTA_TEAM_CUSTOM_MIN` is `DOTA_TEAM_CUSTOM_1`. The entry that is
     * NOT a marker is what the value means, so that is the name a value answers, and a read of the marker's own
     * constant still answers the marker ([KtoxNativeEnumLowering] folds a constant receiver).
     *
     * Null for a value whose names are ALL markers, or none — nothing chooses between them, and an identity read on
     * such a value is refused rather than guessed.
     */
    val canonicalByValue: Map<String, NativeEnumEntry?> =
        entries
            .groupBy { it.numericValue ?: it.name }
            .mapValues { (_, sharing) ->
                if (sharing.size == 1) {
                    sharing.single()
                } else {
                    sharing.filterNot { it.isRangeMarker }.singleOrNull()
                }
            }

    /** The entry a runtime value of [entry]'s value answers as, or null when nothing chooses. */
    fun canonicalOf(entry: NativeEnumEntry): NativeEnumEntry? = canonicalByValue[entry.numericValue ?: entry.name]

    /** Entry names that share a value with no single answer — what an identity read is refused for. */
    val ambiguous: List<List<String>> =
        entries
            .groupBy { it.numericValue ?: it.name }
            .filterValues { it.size > 1 && canonicalByValue[it.first().numericValue ?: it.first().name] == null }
            .map { (_, sharing) -> sharing.map { it.name } }
}

/** One entry of a [NativeEnum]: its Kotlin name, what the target reads it as, and the number it declares. */
data class NativeEnumEntry(
    val name: String,
    /** The `@ReplaceReferencesWithLiteral` literal, when the entry declares the value itself. */
    val literal: String?,
    /** The entry's native name — the global (lua) or the enum object's member (JS) — when it has one. */
    val nativeName: String?,
    /** The number the enum's `value` property declares for the entry, when it declares one. */
    val numericValue: String?,
) {
    /**
     * Whether the name marks a RANGE rather than a value of its own: `DOTA_TEAM_FIRST`, `DOTA_TEAM_CUSTOM_MIN`,
     * `DOTA_SLOT_TYPE_PLAYER_LOADOUT_END`. The engine gives each the value of the entry it bounds, and that entry is
     * what a value means.
     */
    val isRangeMarker: Boolean =
        name.split('_').any { it in setOf("FIRST", "LAST", "MIN", "MAX", "COUNT", "START", "END") }
}

/**
 * [fqn] as a [NativeEnum], or null when it is not an enum whose entries are the host's own values (a ktox-transpiled
 * enum renders as a table keyed by its entry names, which knows all of this by itself).
 */
fun nativeEnumOf(fqn: String): NativeEnum? {
    val bare = fqn.removeSuffix("?")
    if (!isBareGlobalEnum(bare)) return null
    val clazz = forNameOrPropertyType(bare) ?: return null
    val names = runCatching { clazz.enumConstants?.map { (it as Enum<*>).name } }.getOrNull() ?: return null
    if (names.isEmpty()) return null
    val classNativeName = resolveEnumClassNativeName(bare)
    val literals = names.map { enumEntryReplacementLiteral(bare, it) }
    // Only an enum whose entries ARE the host's values: the HOST declares the type (a class-level `@NativeName`, as
    // every engine enum has), or every entry carries its value as a literal. An enum ktox EMITS is a different thing
    // even when its entries are renamed - a program's own `enum class ItemType { @NativeName("reserveUnit")
    // RESERVE_UNIT }` becomes a real table in the output, whose members hold those names and whose own name and
    // ordinal tables answer for it. Claiming one of those wrote comparisons against globals no VM defines.
    if (classNativeName == null && literals.any { it == null }) return null
    return NativeEnum(
        fqn = bare,
        classNativeName = classNativeName,
        entries =
            names.map { name ->
                NativeEnumEntry(
                    name = name,
                    literal = literals[names.indexOf(name)],
                    nativeName = nativeEnumEntryNativeName(bare, name),
                    numericValue = enumEntryNumericValue(bare, name),
                )
            },
    )
}
