package com.isycat.ktox.core

import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * A STANDING GUARD over the *registries*, driven by the REAL `kotlin.collections` surface read off the
 * classpath — the idiom of `JsStringMemberSurfaceTest`, which enumerates the JS String prototype rather
 * than hand-listing what to check.
 *
 * THE HOLE THIS CLOSES. Both emitters' unlowered-member guards fire only for a name a registry KNOWS
 * (`funcName in ITERABLE_FUNCTIONS || … MUTABLE_COLLECTION_MEMBERS || … MAP_MEMBERS`). A List/Array
 * member absent from every registry is therefore invisible three times over: it is never stamped
 * STDLIB_ELIGIBLE, so it skips the stdlib lowerings; it escapes the reject-guard, so it does not fail
 * the build; and it is invisible to the emitters' own surface tests, which hand-list their cases. It
 * reaches `plainDotCall()` verbatim, type-checks clean, and is a missing method the first time it runs.
 * That is pocket2 KTOX-ISSUES #234's mechanism, and `slice`, `takeLast`, `dropLast`, `containsAll`,
 * `asReversed`, `toTypedArray`, `copyOf`, `getOrElse`-on-a-list and the whole `to<Kind>Array` family
 * were all sitting in it.
 *
 * So: every public `kotlin.collections` extension whose receiver is an Iterable/Collection/List/Array
 * must be either KNOWN to a registry or listed in [deliberatelyUnregistered] with a reason. A name in
 * neither fails THIS test, at build time, with the name in the message — which is the whole point.
 *
 * This does not assert the member is LOWERED (each emitter's own surface test does that). It asserts the
 * guard can SEE it, which is the precondition for either outcome being reached at all.
 */
class CollectionSurfaceRegistryGuardTest {
    /** Every registry an emitter's guard, dispatch or factory branch consults. */
    private val registered: Set<String> =
        KotlinMetadata.ITERABLE_FUNCTIONS +
            KotlinMetadata.MUTABLE_COLLECTION_MEMBERS +
            KotlinMetadata.MAP_MEMBERS +
            KotlinMetadata.SET_ALGEBRA_FUNCTIONS +
            KotlinMetadata.LIST_ACCESS_FUNCTIONS +
            KotlinMetadata.STRING_FUNCTIONS +
            KotlinMetadata.COMPARATOR_MEMBERS +
            KotlinMetadata.COMPARATOR_FACTORIES +
            KotlinMetadata.TUPLE_COMPONENT_FUNCTIONS.keys +
            KotlinMetadata.OPERATOR_METHOD_NAMES +
            KotlinMetadata.LIST_CONSTRUCTORS +
            KotlinMetadata.SET_CONSTRUCTORS +
            KotlinMetadata.MAP_CONSTRUCTORS +
            KotlinMetadata.SEQUENCE_CONSTRUCTORS +
            KotlinMetadata.NOT_NULL_LIST_CONSTRUCTORS +
            KotlinMetadata.NOT_NULL_SET_CONSTRUCTORS +
            KotlinMetadata.SIZED_COLLECTION_FACTORIES.keys +
            setOf(KotlinMetadata.ARRAY_OF_NULLS) +
            // Property-shaped members: each emitter's property-read branch handles them, so they never
            // reach the CALL guard. `indices` and `lastIndex` were the two with no branch at all.
            setOf("size", "length", "indices", "lastIndex", "keys", "values", "entries")

    /**
     * Stdlib IMPLEMENTATION detail, not a spelling an author can write: `@PublishedApi`/internal
     * helpers, the JVM-name-mangled primitive overloads of `sum`/`average`, the `*OrThrow` internals
     * behind `max`/`min`, and the synthetic `getX` property accessors. Reflection cannot tell these from
     * public API, so they are named here and filtered out BEFORE the registry check.
     */
    private val internalImplementationNames: Set<String> =
        setOf(
            "asCollection", "asReversedMutable", "build",
            "collectionSizeOrDefault", "collectionSizeOrNull", "collectionToArrayCommonImpl",
            "convertToListIfNotCollection", "copyToArrayOfAny", "optimizeReadOnlyList",
            "flatMapSequence", "flatMapSequenceTo",
        )

    /** `sumOfInt`, `averageOfDouble`, `maxOrThrow`, `getIndices`, … — mangled or synthetic spellings. */
    private fun isMangledOverload(name: String): Boolean =
        name.endsWith("OrThrow") ||
            Regex("^(sumOf|averageOf)(Byte|Short|Int|Long|Float|Double)$").matches(name) ||
            Regex("^get[A-Z]").containsMatchIn(name)

    /**
     * Names on the real surface that no ktox registry claims, ON PURPOSE. Every entry is a decision, so
     * a name arriving here without one fails the test instead of silently shipping.
     */
    private val deliberatelyUnregistered: Set<String> =
        setOf(
            // The `*Right` folds. No target runtime has them and every one is `reversed().fold(…)`, so a
            // lowering would be a second way to spell something that already works.
            "foldRight", "foldRightIndexed", "reduceRight", "reduceRightIndexed",
            "reduceRightOrNull", "reduceRightIndexedOrNull",
            // Destination-taking overloads with no caller in the tree. `filterTo`/`mapTo`/`groupByTo`/
            // `associateTo` ARE registered; these three need their own destination-aware lowering and
            // nothing asks for one yet.
            "toCollection", "joinTo",
            // `binarySearch` requires a SORTED receiver and answers a negative insertion point on a
            // miss — a contract that is easy to get subtly wrong and that nothing here needs.
            "binarySearch", "binarySearchBy",
            // Deep array structure/printing. Kotlin's contents-recursive semantics over a nested array
            // have no cheap equivalent while neither emitter has structural equality at all.
            "contentDeepEquals", "contentDeepHashCode", "contentDeepToString",
            // `copyInto` writes THROUGH into a destination array at an offset — an aliasing contract no
            // dynamic-target lowering here models, so it must not be guessed at.
            "copyInto",
            // Array-typed twins of members that ARE registered (`reversed`, `slice`, `sortedWith`).
            // Registering them would only add spellings; the registered ones cover every use.
            "reversedArray", "sliceArray", "sortedArrayWith",
            // The Random-taking overloads: the source of randomness is a parameter ktox has no shape for.
            "random", "randomOrNull",
        )

    /** Receiver type names that make a `kotlin.collections` extension part of THIS surface. */
    private val collectionReceivers =
        setOf("java.lang.Iterable", "java.util.Collection", "java.util.List", "java.util.Set")

    private fun surfaceNames(className: String): List<String> =
        runCatching { Class.forName(className) }
            .getOrNull()
            ?.methods
            ?.filter { java.lang.reflect.Modifier.isPublic(it.modifiers) }
            ?.filter { it.parameterCount > 0 }
            ?.filter { it.parameterTypes[0].name in collectionReceivers || it.parameterTypes[0].isArray }
            // The stdlib mangles its overload sets with `$default` / `-<hash>` suffixes; only the plain
            // Kotlin name is a spelling an author can write.
            ?.map { it.name }
            ?.filterNot { it.contains('$') || it.contains('-') }
            ?.filterNot { it in internalImplementationNames || isMangledOverload(it) }
            ?.distinct()
            ?.sorted()
            .orEmpty()

    private val surface: List<String> by lazy {
        (surfaceNames("kotlin.collections.CollectionsKt") + surfaceNames("kotlin.collections.ArraysKt"))
            .distinct()
    }

    @Test
    fun `every kotlin collections member is registry-known or a documented exception`() {
        assertTrue(
            surface.size > 100,
            "the kotlin.collections facade did not resolve off the test classpath — this guard would " +
                "pass VACUOUSLY, which is worse than failing (found ${surface.size} names)",
        )
        val unknown = surface.filterNot { it in registered || it in deliberatelyUnregistered }
        assertTrue(
            unknown.isEmpty(),
            "these kotlin.collections members are in NO ktox registry, so BOTH emitters skip their " +
                "stdlib dispatch AND their unlowered-member guard — the call reaches plainDotCall() " +
                "verbatim, type-checks clean, and is a missing method the first time it runs (#234's " +
                "mechanism). Register each one, or add it to `deliberatelyUnregistered` with a reason:\n" +
                unknown.joinToString("\n") { "  $it" },
        )
    }

    /** The exception list must not rot into a list of names that are no longer on the surface. */
    @Test
    fun `the documented exceptions are all really on the kotlin collections surface`() {
        val stale = deliberatelyUnregistered.filterNot { it in surface }
        assertTrue(
            stale.isEmpty(),
            "these exceptions name members that are not on the surface any more — delete them so the " +
                "list stays a set of live decisions:\n" + stale.joinToString("\n") { "  $it" },
        )
    }
}
