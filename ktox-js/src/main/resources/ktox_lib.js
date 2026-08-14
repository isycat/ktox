// ktox_lib.js — the ktox-js runtime, for every JS target.
//
// Everything here is plain JS with no host in it: ranges, mutable-list members, keyed lookup, and
// Kotlin's structural equality. It lived in ktox_panorama.js, which meant a plain (non-panorama) JS
// target had no runtime at all — every helper the emitter rendered was a ReferenceError, and the
// emitters worked around it by inlining what they could and leaving the rest broken.
//
// Published on globalThis as well as declared: a call site renders a BARE `ktox_deepEquals(…)` in
// every module system, and a top-level `function` is module-scoped under ESM and CommonJS. Panorama
// has no module system, where the declaration alone is already a global and the assignment is a
// harmless re-statement of it.

function ktox_rangeTo(from, to) {
    var r = [];
    for (var i = from; i <= to; i++) r.push(i);
    return r;
}

function ktox_rangeUntil(from, to) {
    var r = [];
    for (var i = from; i < to; i++) r.push(i);
    return r;
}

function ktox_rangeDownTo(from, to) {
    var r = [];
    for (var i = from; i >= to; i--) r.push(i);
    return r;
}

// ─── Wire-boolean normalization ────────────────────────────────────────────────────────────
// The engine mangles booleans on their way into Panorama: 0|1 NUMBERS (custom-event
// payloads) or "0"/"1" STRINGS (KV/nettable paths). `wireBool(x)` (dota-panorama-types)
// lowers here. Loose equality collapses every wire-false form — null, undefined, false,
// 0, "0" (== 0 loosely) and "" — plain !! would wrongly pass "0".
// Kotlin removeFirst/removeLast -- LOUD on an empty list; the OrNull variants answer null.
function ktox_removeFirst(t) {
    if (t.length === 0) throw new Error("ktox_removeFirst: list is empty");
    return t.shift();
}

function ktox_removeFirstOrNull(t) {
    return t.length === 0 ? null : t.shift();
}

function ktox_removeLast(t) {
    if (t.length === 0) throw new Error("ktox_removeLast: list is empty");
    return t.pop();
}

function ktox_removeLastOrNull(t) {
    return t.length === 0 ? null : t.pop();
}

// Kotlin Map.getValue -- LOUD on a missing key (Kotlin throws NoSuchElementException).
function ktox_getValue(m, key) {
    var v = m.get(key);
    if (v === undefined && !m.has(key)) {
        throw new Error("ktox_getValue: key '" + key + "' is missing from the map");
    }
    return v;
}

/**
 * Kotlin's `==` between two COLLECTIONS: their CONTENTS, not their identity.
 *
 * `===` on two arrays (or two Maps, or two Sets) is identity, so two separately-built collections
 * holding the same values compared FALSE — silently, which is how pocket2's tier graph ended up
 * repainting on every shop event: its "did the odds change" guard could never answer yes.
 *
 * Ordered where the values are ordered (a list's element order is part of its value) and by key
 * where they are keyed. Recursive, because a list of lists is still a list.
 *
 * @param {*} a
 * @param {*} b
 * @returns {boolean}
 */
function ktox_deepEquals(a, b) {
    if (a === b) return true;
    if (a == null || b == null) return a == null && b == null;
    if (Array.isArray(a) || Array.isArray(b)) {
        if (!Array.isArray(a) || !Array.isArray(b) || a.length !== b.length) return false;
        for (var i = 0; i < a.length; i++) {
            if (!ktox_deepEquals(a[i], b[i])) return false;
        }
        return true;
    }
    if (a instanceof Map || b instanceof Map) {
        if (!(a instanceof Map) || !(b instanceof Map) || a.size !== b.size) return false;
        for (var entry of a) {
            if (!b.has(entry[0]) || !ktox_deepEquals(entry[1], b.get(entry[0]))) return false;
        }
        return true;
    }
    if (a instanceof Set || b instanceof Set) {
        if (!(a instanceof Set) || !(b instanceof Set) || a.size !== b.size) return false;
        for (var value of a) {
            if (!b.has(value)) return false;
        }
        return true;
    }
    if (typeof a !== "object" || typeof b !== "object") return false;
    // A networked collection arrives as a plain OBJECT keyed "1".."n", which is still the same
    // question asked of the same values.
    var aKeys = Object.keys(a);
    if (aKeys.length !== Object.keys(b).length) return false;
    for (var j = 0; j < aKeys.length; j++) {
        if (!ktox_deepEquals(a[aKeys[j]], b[aKeys[j]])) return false;
    }
    return true;
}

/**
 * Kotlin's `==` between two SETS: their MEMBERS, in any order.
 *
 * A `setOf(...)` lowers to an ARRAY here, so ktox_deepEquals compares it position by position and
 * calls `setOf(1, 2)` different from `setOf(2, 1)`. Kotlin does not.
 *
 * @param {*} a
 * @param {*} b
 * @returns {boolean}
 */
function ktox_deepEqualsUnordered(a, b) {
    if (a === b) return true;
    if (a instanceof Set || b instanceof Set) return ktox_deepEquals(a, b);
    if (!Array.isArray(a) || !Array.isArray(b) || a.length !== b.length) return false;
    for (var i = 0; i < a.length; i++) {
        var found = false;
        for (var j = 0; j < b.length; j++) {
            if (ktox_deepEquals(a[i], b[j])) { found = true; break; }
        }
        if (!found) return false;
    }
    return true;
}

// The globals the emitters render. Assigned rather than exported so the emitted call site needs no
// import and no namespace — see the note at the top.
if (typeof globalThis !== "undefined") {
    globalThis.ktox_rangeTo = ktox_rangeTo;
    globalThis.ktox_rangeUntil = ktox_rangeUntil;
    globalThis.ktox_rangeDownTo = ktox_rangeDownTo;
    globalThis.ktox_removeFirst = ktox_removeFirst;
    globalThis.ktox_removeFirstOrNull = ktox_removeFirstOrNull;
    globalThis.ktox_removeLast = ktox_removeLast;
    globalThis.ktox_removeLastOrNull = ktox_removeLastOrNull;
    globalThis.ktox_getValue = ktox_getValue;
    globalThis.ktox_deepEquals = ktox_deepEquals;
    globalThis.ktox_deepEqualsUnordered = ktox_deepEqualsUnordered;
}
