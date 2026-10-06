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

// A range's own bounds, beside the array of its elements: Kotlin prints `1..4` and `10 downTo 1 step 3`, which the
// elements alone cannot say (an empty range has none). A WeakMap, so the array itself is exactly the list it was.
var _ktoxRanges = new WeakMap();

function ktox_markRange(a, first, last, step) {
    _ktoxRanges.set(a, { first: first, last: last, step: step });
    return a;
}

// A range's `first`, `last` and `step` as Kotlin reports them, off the mark: an empty range has bounds and no
// elements (`(1..0).last` is 0), and `step` is signed (a `downTo` walks by a negative one). Off the array where
// the value is a plain list (a range handed on as one has no mark to read).
function ktox_rangeFirst(a) {
    var r = _ktoxRanges.get(a);
    return r === undefined ? a[0] : r.first;
}

function ktox_rangeLast(a) {
    var r = _ktoxRanges.get(a);
    return r === undefined ? a[a.length - 1] : r.last;
}

function ktox_rangeStepOf(a) {
    var r = _ktoxRanges.get(a);
    return r === undefined ? 1 : r.step;
}

// Kotlin's toString of a range or progression, or null when [a] is none.
function ktox_rangeText(a) {
    var r = _ktoxRanges.get(a);
    if (r === undefined) return null;
    if (r.step === 1) return r.first + ".." + r.last;
    if (r.step > 0) return r.first + ".." + r.last + " step " + r.step;
    return r.first + " downTo " + r.last + " step " + (-r.step);
}

function ktox_rangeTo(from, to) {
    var r = [];
    for (var i = from; i <= to; i++) r.push(i);
    return ktox_markRange(r, from, to, 1);
}

// Kotlin's `'a'..'e'`: the characters from a to b inclusive (a CharRange), which the numeric range cannot build
// from two one-character strings.
function ktox_charRange(from, to) {
    var r = [];
    for (var i = from.charCodeAt(0); i <= to.charCodeAt(0); i++) r.push(String.fromCharCode(i));
    return ktox_markRange(r, from, to, 1);
}

// Kotlin's `from until to`: the IntRange from..to-1.
function ktox_rangeUntil(from, to) {
    var r = [];
    for (var i = from; i < to; i++) r.push(i);
    return ktox_markRange(r, from, to - 1, 1);
}

// `range step n` as a VALUE: every n-th value of the range's array (a `for` over one is the counted loop).
function ktox_rangeStep(a, step) {
    if (step <= 0) throw ktox_exception("IllegalArgumentException", "Step must be positive, was: " + step + ".", { IllegalArgumentException: true, RuntimeException: true, Exception: true, Throwable: true });
    var r = [];
    for (var i = 0; i < a.length; i += step) r.push(a[i]);
    var source = _ktoxRanges.get(a);
    // Kotlin's progression keeps its first, walks the source's way, and ends on the last value it reaches.
    if (source !== undefined) ktox_markRange(r, source.first, r.length ? r[r.length - 1] : source.last, source.step > 0 ? step : -step);
    return r;
}

function ktox_rangeDownTo(from, to) {
    var r = [];
    for (var i = from; i >= to; i--) r.push(i);
    return ktox_markRange(r, from, to, -1);
}

// Kotlin's `indices`: the IntRange 0..size-1 of a collection.
function ktox_indices(a) {
    var n = a.length !== undefined ? a.length : a.size;
    var r = [];
    for (var i = 0; i < n; i++) r.push(i);
    return ktox_markRange(r, 0, n - 1, 1);
}

// ─── Wire-boolean normalization ────────────────────────────────────────────────────────────
// The engine mangles booleans on their way into Panorama: 0|1 NUMBERS (custom-event
// payloads) or "0"/"1" STRINGS (KV/nettable paths). `wireBool(x)` (dota-panorama-types)
// lowers here. Loose equality collapses every wire-false form — null, undefined, false,
// 0, "0" (== 0 loosely) and "" — plain !! would wrongly pass "0".
// ─── Kotlin's exception types ──────────────────────────────────────────────────────────────
// Kotlin's stdlib exceptions have no JS runtime class of their own, so every one of them used to become the platform
// `Error`: `throw IllegalStateException(m)` emitted `new Error(m)`, and a catch clause tested `__e instanceof Error`.
// Two clauses were then the SAME test and the first took whatever was thrown, while a single clause emitted a bare
// `catch (e)` that took everything — a clause running for an exception it does not name, with no signal at all.
//
// A thrown stdlib exception now carries its type name and its supertype set (the chains core keeps in
// KotlinMetadata.EXCEPTION_SUPERTYPES), and clauses match against that. This is lua's shape, helper for helper.

// The chain every exception this runtime throws ITSELF carries: each of them is a RuntimeException in Kotlin.
var _KTOX_RUNTIME_SUPERTYPES = { RuntimeException: true, Exception: true, Throwable: true };

function ktox_exception(typeName, message, supertypes, cause) {
    var given = !(message === null || message === undefined);
    var e = new Error(given ? String(message) : typeName);
    e.__ktox_exception = typeName;
    e.__supertypes = supertypes || {};
    // Kotlin's `cause`: the Throwable the exception was built with, else null.
    e.cause = cause === undefined ? null : cause;
    if (!given) {
        // Kotlin's `message` is null when none was given; the Error was built with the type name so its stack and
        // its own display still say what it is.
        Object.defineProperty(e, "message", { value: null, writable: true, configurable: true, enumerable: false });
        e.toString = function () { return typeName; };
    }
    return e;
}

// True when a catch clause naming `typeName` takes `err`.
//
// The supertype set is read off the VALUE, so one test serves both shapes: a thrown stdlib exception carries it on
// the instance, and a user class extending an exception carries it on its prototype (JsClassTranspiler stamps it),
// which an instance lookup finds just the same. A user class is also matched by its own name through `instanceof`
// at the call site, which is how it already worked.
//
// Throwable takes everything. A value that carries a supertype set answers from it alone, so an Error (what TODO()
// throws) is no Exception; any other thrown value is a runtime failure (a TypeError, say), which Exception takes too.
function ktox_exception_matches(err, typeName) {
    // A non-local exit passing through (a jump leaving an inlined lambda) is no clause's exception.
    if (err !== null && typeof err === "object" && err.__ktox_exit !== undefined) return false;
    if (typeName === "Throwable") return true;
    var supers = err !== null && typeof err === "object" ? err.__supertypes : undefined;
    if (supers === null || supers === undefined) return typeName === "Exception";
    return err.__ktox_exception === typeName || supers[typeName] === true;
}

// The text java.lang.Double.parseDouble reads, which is Kotlin's toDouble on the JVM: every character up to the space
// around the number is skipped; NaN and Infinity are numbers, signed or not; a decimal number may end in a type letter
// (f, F, d, D); a hexadecimal one needs its binary exponent (0x1.8p1). JS's own readers differ both ways: parseFloat
// takes "1.5abc" as 1.5 and answers NaN for "z", Number takes "   " as 0 and "0x10" as 16.
var _KTOX_NUMBER_FORMAT_SUPERTYPES = { IllegalArgumentException: true, RuntimeException: true, Exception: true, Throwable: true };
var _KTOX_DOUBLE_DECIMAL = /^[+-]?(\d+\.?\d*|\.\d+)([eE][+-]?\d+)?[fFdD]?$/;
var _KTOX_DOUBLE_HEX = /^([+-]?)0[xX]([0-9a-fA-F]*)\.?([0-9a-fA-F]*)[pP]([+-]?\d+)[fFdD]?$/;
function ktox_trimJvm(s) {
    return s.replace(/^[\x00-\x20]+|[\x00-\x20]+$/g, "");
}
function ktox_parseDouble(s) {
    if (typeof s === "number") return s;
    if (typeof s !== "string") return null;
    var t = ktox_trimJvm(s);
    var special = /^([+-]?)(NaN|Infinity)$/.exec(t);
    if (special !== null) return special[2] === "NaN" ? NaN : special[1] === "-" ? -Infinity : Infinity;
    if (_KTOX_DOUBLE_DECIMAL.test(t)) return Number(t.replace(/[fFdD]$/, ""));
    var hex = _KTOX_DOUBLE_HEX.exec(t);
    if (hex === null || (hex[2].length === 0 && hex[3].length === 0)) return null;
    var digits = hex[2] + hex[3];
    var v = 0;
    for (var i = 0; i < digits.length; i++) v = v * 16 + parseInt(digits.charAt(i), 16);
    v = v * Math.pow(2, Number(hex[4]) - 4 * hex[3].length);
    return hex[1] === "-" ? -v : v;
}
// toDouble / toFloat: the number the text is, else the JVM's NumberFormatException with the JVM's message. A Float is
// the Double rounded to a Float's precision, as Float.parseFloat answers it.
function ktox_toDouble(s) {
    var n = ktox_parseDouble(s);
    if (n === null) {
        var t = typeof s === "string" ? ktox_trimJvm(s) : String(s);
        throw ktox_exception("NumberFormatException", t === "" ? "empty String" : "For input string: \"" + t + "\"", _KTOX_NUMBER_FORMAT_SUPERTYPES);
    }
    return n;
}
function ktox_toFloat(s) {
    return ktox_fround(ktox_toDouble(s));
}
function ktox_toDoubleOrNull(s) {
    return ktox_parseDouble(s);
}
function ktox_toFloatOrNull(s) {
    var n = ktox_parseDouble(s);
    return n === null ? null : ktox_fround(n);
}

// `v is <a standard library exception>` (core's STDLIB_EXCEPTION_CHECK). A thrown one answers from its name and its
// supertype chain, as a catch clause does, and a program's class extending one from the chain on its prototype. Unlike
// a catch clause, which is handed only what was thrown, a check is handed any value: one with no chain is no Kotlin
// exception at all, Exception and Throwable included.
function ktox_isException(v, typeName) {
    if (v === null || v === undefined || typeof v !== "object" || v.__ktox_exit !== undefined) return false;
    var supers = v.__supertypes;
    if (supers === null || supers === undefined) return false;
    return typeName === "Throwable" || v.__ktox_exception === typeName || supers[typeName] === true;
}

// A plain `as` to a built-in kind: the value when it is of the kind, Kotlin's ClassCastException when it is not, and
// its NullPointerException for a null into a non-null type. `as?` answers null instead (the typeof guard the emitter
// writes inline). A plain cast used to answer the value unchecked.
function ktox_cast(v, kind, nullable) {
    if (v === null || v === undefined) {
        if (nullable) return null;
        throw ktox_exception("NullPointerException", "null cannot be cast to non-null type " + kind, _KTOX_RUNTIME_SUPERTYPES);
    }
    if (ktox_isKind(v, kind)) return v;
    throw ktox_exception("ClassCastException", typeof v + " cannot be cast to " + kind, _KTOX_RUNTIME_SUPERTYPES);
}

// A value's runtime KIND test: a typeof name, "int" (a whole number - an Int, a Long; a Double is a number too), or a
// container kind ("list", "map", "set", "pair", "triple", and "collection" for a list or a set).
// `v is Char`: a Char is a one-character string here (a String of one character held as an Any is one too; documented).
function ktox_isChar(v) {
    return typeof v === "string" && v.length === 1;
}

function ktox_isKind(v, kind) {
    switch (kind) {
        case "int": return Number.isInteger(v);
        case "list": return ktox_isListValue(v);
        case "collection": return ktox_isListValue(v) || v instanceof Set;
        case "map": return v instanceof Map;
        case "set": return v instanceof Set;
        case "pair": return v instanceof ktox_Pair;
        case "triple": return v instanceof ktox_Triple;
        default: return typeof v === kind;
    }
}

// Whether v is a value of the standard library interface `fqn` names (core's STANDARD_INTERFACE_CHECK): a value the
// runtime holds in a shape of its own - a string is a CharSequence and a Comparable, an array or a set an Iterable - or an
// instance whose class records the interface by that name, the runtime library's sequences and iterators among them.
function ktox_isStandard(v, fqn) {
    if (v === null || v === undefined) return false;
    const t = typeof v;
    if (fqn === "kotlin.CharSequence") {
        if (t === "string" || v instanceof ktox_StringBuilder) return true;
    } else if (fqn === "kotlin.Comparable") {
        if (t === "string" || t === "number" || t === "boolean") return true;
    } else if (fqn === "kotlin.collections.Iterable" || fqn === "kotlin.collections.MutableIterable") {
        // A list, not any array: a Pair and a Triple extend Array here.
        if (ktox_isListValue(v) || v instanceof Set) return true;
    }
    if (t !== "object" && t !== "function") return false;
    return (v.__ktox_interfaces || (v.constructor || {}).__ktox_interfaces || []).indexOf(fqn) >= 0;
}

// An object with nothing but its identity (core's PLAIN_OBJECT): an `Any()`, an `object {}`, equal only to itself.
class ktox_Object {}

// A class the RUNTIME defines (core's NATIVE_CLASS_CHECK): the constructor the global object holds under `name` (a dotted
// name walks it), or undefined where it holds none.
function ktox_nativeClass(name) {
    let found = globalThis;
    for (const part of name.split(".")) {
        if (found === null || found === undefined) return undefined;
        found = found[part];
    }
    return typeof found === "function" ? found : undefined;
}

// `v is C` against such a class: false where the runtime has no class of that name.
function ktox_isNative(v, name) {
    if (v === null || v === undefined) return false;
    const cls = ktox_nativeClass(name);
    return cls !== undefined && v instanceof cls;
}

// `v as? C` against such a class: the value where the runtime has no class of that name, as the cast always answered.
function ktox_asNative(v, name) {
    if (v === null || v === undefined) return null;
    const cls = ktox_nativeClass(name);
    return cls === undefined || v instanceof cls ? v : null;
}

// `v is T` against a reified T's runtime descriptor: a kind, a class (its constructor), or an interface ("#Name",
// which an implementor records by name).
function ktox_isOfType(v, d) {
    if (typeof d === "function") return v instanceof d;
    // An enum: its entries are bare values, and the value is one of them or is not.
    if (d !== null && typeof d === "object" && typeof d.values === "function") return d.values().includes(v);
    if (typeof d === "string" && d.charAt(0) === "#") {
        const name = d.substring(1);
        return v != null && ((v.__ktox_interfaces || (v.constructor || {}).__ktox_interfaces || []).indexOf(name) >= 0);
    }
    return ktox_isKind(v, d);
}

// An enum's ENTRY is a bare value (the string or the number that crosses the wire), so it has no member on it. For
// each entry, the enum declares what answers the members a supertype reaches (`interface Labelled { fun label() }`
// with `enum class Suit : Labelled`): an object of those members, each calling the enum's own function with the
// entry. Keyed by the entry itself, kind and all, which a plain object's keys are not.
function ktox_enum_selves(entries, members) {
    const selves = new Map();
    for (const entry of entries) {
        const self = {};
        for (const name of Object.keys(members)) {
            const member = members[name];
            self[name] = function(...args) { return member(entry, ...args); };
        }
        selves.set(entry, self);
    }
    return selves;
}

// What answers a member call for `value`, which is typed as an interface the enums after it implement: an instance
// of a class is an object and answers for itself; an entry is answered by its enum (ktox_enum_selves).
function ktox_enum_self(value, ...enums) {
    if (value === null || value === undefined || typeof value === "object" || typeof value === "function") return value;
    for (const e of enums) {
        const self = e.__ktox_self && e.__ktox_self.get(value);
        if (self !== undefined) return self;
    }
    return value;
}

// Kotlin's Result: what `runCatching { }` answers - the value, or the exception the block threw. A runtime class:
// its members are its own (core's RUNTIME_CLASS_MEMBER).
class ktox_Result {
    constructor(value, failure, isSuccess) {
        this.value = value;
        this.failure = failure;
        this.isSuccess = isSuccess;
        this.isFailure = !isSuccess;
    }
    static success(v) { return new ktox_Result(v, null, true); }
    static failure(e) { return new ktox_Result(null, e, false); }
    getOrNull() { return this.isSuccess ? this.value : null; }
    exceptionOrNull() { return this.isFailure ? this.failure : null; }
    getOrThrow() { if (this.isFailure) throw this.failure; return this.value; }
    getOrDefault(d) { return this.isFailure ? d : this.value; }
    getOrElse(fn) { return this.isFailure ? fn(this.failure) : this.value; }
    map(fn) { return this.isFailure ? this : ktox_Result.success(fn(this.value)); }
    mapCatching(fn) { return this.isFailure ? this : ktox_runCatching(() => fn(this.value)); }
    onSuccess(fn) { if (this.isSuccess) fn(this.value); return this; }
    onFailure(fn) { if (this.isFailure) fn(this.failure); return this; }
    fold(onSuccess, onFailure) { return this.isFailure ? onFailure(this.failure) : onSuccess(this.value); }
    recover(fn) { return this.isFailure ? ktox_Result.success(fn(this.failure)) : this; }
    toString() { return this.isFailure ? "Failure(" + ktox_toString(this.failure) + ")" : "Success(" + ktox_toString(this.value) + ")"; }
}

function ktox_runCatching(fn) {
    try {
        return ktox_Result.success(fn());
    } catch (e) {
        // A `return` out of the block (runCatching is inline in Kotlin) leaves through here: it is no failure, and it
        // goes on to the function it returns from.
        if (e !== null && typeof e === "object" && e.__ktox_exit !== undefined) throw e;
        return ktox_Result.failure(e);
    }
}

// A lateinit property's read: its value, or Kotlin's UninitializedPropertyAccessException (with Kotlin's message) for
// a read before the property's first assignment - the field is undefined until then.
function ktox_lateinit(value, name) {
    if (value === undefined || value === null) {
        throw ktox_exception("UninitializedPropertyAccessException", "lateinit property " + name + " has not been initialized", _KTOX_RUNTIME_SUPERTYPES);
    }
    return value;
}

// `list.iterator()`: Kotlin's Iterator over an array - hasNext and next, which the lowering of a `for` over a
// program's own iterator spells out, and which a program's `operator fun iterator()` answers with. `remove` (a
// MutableIterator's) takes the element `next` last answered out of the array the program holds; a Set's or a Map's
// iterator walks a snapshot and removes from the collection itself.
class ktox_Iterator {
    constructor(a, onRemove) {
        this.a = a;
        this.i = 0;
        this.last = -1;
        this.onRemove = onRemove;
    }
    hasNext() {
        return this.i < this.a.length;
    }
    next() {
        if (this.i >= this.a.length) throw ktox_exception("NoSuchElementException", "the iterator has no next element", _KTOX_RUNTIME_SUPERTYPES);
        this.last = this.i;
        return this.a[this.i++];
    }
    remove() {
        if (this.last < 0) throw ktox_exception("IllegalStateException", "remove() needs a next() before it", _KTOX_RUNTIME_SUPERTYPES);
        const removed = this.a.splice(this.last, 1)[0];
        this.i = this.last;
        this.last = -1;
        if (this.onRemove) this.onRemove(removed);
    }
}

// A sequence the runtime makes itself - `sequence { }`'s and Regex.findAll's: a Sequence to the program and to the
// runtime library's functions, which walk it through the Kotlin iterator its iterator() answers.
class KtoxNativeSequence {
    constructor(factory) {
        this.factory = factory;
    }
    iterator() {
        return this.factory();
    }
    // As an emitted class implementing Sequence walks: a `for` over it, in the program or in the runtime library.
    [Symbol.iterator]() {
        return ktox_kotlinIterator(this.iterator());
    }
}
KtoxNativeSequence.__ktox_interfaces = ["kotlin.sequences.Sequence"];

// `sequence { }` / `iterator { }`: the builder's block is a generator function, run a step to each value its walk
// asks for, so `sequence { while (true) yield(x) }.take(3)` runs three steps; each walk of a sequence runs it anew.
function ktox_sequenceBuilder(gen) {
    return new KtoxNativeSequence(function () {
        return new ktox_WalkingIterator({ [Symbol.iterator]: function () { return gen(undefined); } });
    });
}

function ktox_iteratorBuilder(gen) {
    return new ktox_WalkingIterator({ [Symbol.iterator]: function () { return gen(undefined); } });
}

// What a builder's yieldAll walks: a list, a set, a sequence (iterable each), or an iterator (hasNext / next).
function ktox_yieldable(xs) {
    if (xs !== null && xs !== undefined && typeof xs[Symbol.iterator] === "function") return xs;
    if (xs !== null && xs !== undefined && typeof xs.hasNext === "function") {
        return { [Symbol.iterator]: function* () { while (xs.hasNext()) yield xs.next(); } };
    }
    return xs;
}

// `list.listIterator(index)`: Kotlin's ListIterator over an array - Java's cursor BETWEEN elements, walked both ways,
// its next and previous indices, and the changes made through it: `set` replaces what next or previous last answered,
// `add` inserts at the cursor (and steps past it), `remove` takes out what was last answered.
class ktox_ListIterator {
    constructor(a, index) {
        if (index < 0 || index > a.length) {
            throw ktox_exception("IndexOutOfBoundsException", "Index: " + index + ", Size: " + a.length, _KTOX_RUNTIME_SUPERTYPES);
        }
        this.a = a;
        this.i = index;
        this.last = -1;
    }
    hasNext() { return this.i < this.a.length; }
    hasPrevious() { return this.i > 0; }
    nextIndex() { return this.i; }
    previousIndex() { return this.i - 1; }
    next() {
        if (this.i >= this.a.length) throw ktox_exception("NoSuchElementException", "the iterator has no next element", _KTOX_RUNTIME_SUPERTYPES);
        this.last = this.i;
        return this.a[this.i++];
    }
    previous() {
        if (this.i <= 0) throw ktox_exception("NoSuchElementException", "the iterator has no previous element", _KTOX_RUNTIME_SUPERTYPES);
        this.i--;
        this.last = this.i;
        return this.a[this.i];
    }
    set(v) {
        if (this.last < 0) throw ktox_exception("IllegalStateException", "set() needs a next() or a previous() before it", _KTOX_RUNTIME_SUPERTYPES);
        this.a[this.last] = v;
    }
    add(v) {
        this.a.splice(this.i, 0, v);
        this.i++;
        this.last = -1;
    }
    remove() {
        if (this.last < 0) throw ktox_exception("IllegalStateException", "remove() needs a next() or a previous() before it", _KTOX_RUNTIME_SUPERTYPES);
        this.a.splice(this.last, 1);
        if (this.last < this.i) this.i--;
        this.last = -1;
    }
}

function ktox_listIterator(a, index) {
    return new ktox_ListIterator(a, index === undefined ? 0 : index);
}

// An iterator over what is no array - a sequence, or any other iterable: it takes each element when asked for it.
class ktox_WalkingIterator {
    constructor(source) {
        this.walk = source[Symbol.iterator]();
        this.ahead = null;
    }
    hasNext() {
        if (this.ahead === null) this.ahead = this.walk.next();
        return !this.ahead.done;
    }
    next() {
        if (!this.hasNext()) throw ktox_exception("NoSuchElementException", "the iterator has no next element", _KTOX_RUNTIME_SUPERTYPES);
        const value = this.ahead.value;
        this.ahead = null;
        return value;
    }
    [Symbol.iterator]() {
        return ktox_kotlinIterator(this);
    }
}
ktox_WalkingIterator.__ktox_interfaces = ["kotlin.collections.Iterator"];


// A collection whose type did not say which it is (a `MutableCollection` holding a set) answers the iterator its
// runtime shape has: a Set's or a Map's, whose `remove` reaches the collection; the walking one has no `remove`.
// A Kotlin Iterator walked as JS walks an iterable: a program's Iterable, Sequence and Iterator classes carry a
// [Symbol.iterator] that answers this (JsClassTranspiler.iterationMember), so `for...of`, Array.from and the runtime's
// own walks reach them through the iterator the program wrote.
function ktox_kotlinIterator(it) {
    return {
        next: function () {
            return it.hasNext() ? { value: it.next(), done: false } : { value: undefined, done: true };
        },
    };
}

function ktox_iterator(a) {
    if (Array.isArray(a)) return new ktox_Iterator(a);
    // A program's own Iterable or Sequence answers its own iterator.
    if (a !== null && typeof a === "object" && typeof a.iterator === "function") return a.iterator();
    if (a instanceof Set) return ktox_setIterator(a);
    if (a instanceof Map) return ktox_mapIterator(a);
    return new ktox_WalkingIterator(a);
}

function ktox_setIterator(s) {
    return new ktox_Iterator(Array.from(s), function (v) { s.delete(v); });
}

function ktox_mapIterator(m) {
    return new ktox_Iterator(
        Array.from(m.entries(), function (e) { e.key = e[0]; e.value = e[1]; return e; }),
        function (e) { m.delete(e.key); },
    );
}

// Kotlin removeFirst/removeLast -- LOUD on an empty list; the OrNull variants answer null.
function ktox_removeFirst(t) {
    if (t.length === 0) throw ktox_exception("NoSuchElementException", "List is empty.", _KTOX_RUNTIME_SUPERTYPES);
    return t.shift();
}

function ktox_removeFirstOrNull(t) {
    return t.length === 0 ? null : t.shift();
}

function ktox_removeLast(t) {
    if (t.length === 0) throw ktox_exception("NoSuchElementException", "List is empty.", _KTOX_RUNTIME_SUPERTYPES);
    return t.pop();
}

function ktox_removeLastOrNull(t) {
    return t.length === 0 ? null : t.pop();
}

// Kotlin subList -- REPORTS a range the list does not hold; Array.prototype.slice CLAMPS, so
// `xs.subList(0, 9)` on a three-element list answered the whole list and `xs.subList(3, 1)`
// answered empty. Kotlin's two faces differ: an endpoint outside the list is an
// IndexOutOfBoundsException, but `from > to` is an IllegalArgumentException. Same contract and same
// message shape as lua's ktox_subList and cpp's ktox::subList.
// A list destructured into n names: Kotlin's componentN reads by index, and throws IndexOutOfBoundsException for the
// first index a short list does not have.
function ktox_destructure(a, n) {
    if (a.length < n) {
        throw ktox_exception(
            "IndexOutOfBoundsException",
            "Index " + a.length + " out of bounds for length " + a.length,
            _KTOX_RUNTIME_SUPERTYPES,
        );
    }
    return a;
}

function ktox_subList(t, from, to) {
    var len = t.length;
    if (from < 0 || to > len) {
        throw ktox_exception(
            "IndexOutOfBoundsException",
            "fromIndex: " + from + ", toIndex: " + to + ", size: " + len,
            _KTOX_RUNTIME_SUPERTYPES,
        );
    }
    if (from > to) {
        throw ktox_exception(
            "IllegalArgumentException",
            "fromIndex: " + from + " > toIndex: " + to,
            _KTOX_RUNTIME_SUPERTYPES,
        );
    }
    return t.slice(from, to);
}

// Kotlin copyOfRange -- NOT subList's contract, though it reads like one. Kotlin/JVM checks the END first
// (IndexOutOfBoundsException), then the ORDER (IllegalArgumentException), and only then a negative START, which it
// reports as an ArrayIndexOutOfBoundsException -- so `copyOfRange(-1, -2)` is the IllegalArgumentException, and only a
// clause naming ArrayIndexOutOfBoundsException (or its supertypes) takes `copyOfRange(-1, 2)`.
function ktox_copyOfRange(t, from, to) {
    var len = t.length;
    if (to > len) {
        throw ktox_exception(
            "IndexOutOfBoundsException",
            "toIndex (" + to + ") is greater than size (" + len + ").",
            _KTOX_RUNTIME_SUPERTYPES,
        );
    }
    if (from > to) {
        throw ktox_exception("IllegalArgumentException", from + " > " + to, _KTOX_RUNTIME_SUPERTYPES);
    }
    if (from < 0) {
        throw ktox_exception(
            "ArrayIndexOutOfBoundsException",
            "Index " + from + " out of bounds for length " + len,
            { IndexOutOfBoundsException: true, RuntimeException: true, Exception: true, Throwable: true },
        );
    }
    return t.slice(from, to);
}

// Kotlin copyOf(newSize): the first newSize elements, the rest filled with the ELEMENT's default -- 0, false, or null
// in the nullable array an Array<T> copies into. Only the receiver's type knows which, so the call site passes it; the
// pad used to be 0 whatever the array held. A negative size is Kotlin/JVM's NegativeArraySizeException, where
// `slice(0, n)` silently dropped elements from the END.
function ktox_copyOf(t, n, fill) {
    if (n < 0) throw ktox_exception("NegativeArraySizeException", String(n), _KTOX_RUNTIME_SUPERTYPES);
    var r = t.slice(0, n);
    while (r.length < n) r.push(fill);
    return r;
}

// Kotlin's sized factories: `IntArray(n)`, `IntArray(n) { ... }`, `Array(n) { ... }`, `List(n) { ... }`,
// `MutableList(n) { ... }` and `arrayOfNulls<T>(n)`. With an initializer, it is called with each index in order;
// without one, every element is `fill`. A negative size throws what Kotlin/JVM throws for that factory, which the
// call site names (core's NEGATIVE_SIZE_EXCEPTIONS): `new Array(-1)` raised a RangeError no Kotlin clause names, and
// `Array.from({ length: -1 })` silently answered [].
function ktox_sizedList(n, fill, init, negativeType) {
    if (n < 0) {
        var message = negativeType === "IllegalArgumentException" ? "Illegal Capacity: " + n : String(n);
        throw ktox_exception(negativeType, message, _KTOX_RUNTIME_SUPERTYPES);
    }
    var r = new Array(n);
    for (var i = 0; i < n; i++) r[i] = init ? init(i) : fill;
    return r;
}

// Kotlin Map.getValue -- LOUD on a missing key (Kotlin throws NoSuchElementException).
function ktox_getValue(m, key) {
    var v = m.get(key);
    if (v === undefined && !m.has(key)) {
        throw ktox_exception(
            "NoSuchElementException",
            "Key " + key + " is missing in the map.",
            _KTOX_RUNTIME_SUPERTYPES,
        );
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
        // ktox_entryBy rather than a native lookup: a RECORD key is found by value, the way
        // Kotlin's Map equality finds it, and the native `has` stays the fast path inside.
        for (var entry of a) {
            var other = ktox_entryBy(b, entry[0], ktox_deepEquals);
            if (other === undefined || !ktox_deepEquals(entry[1], other[1])) return false;
        }
        return true;
    }
    if (a instanceof Set || b instanceof Set) {
        if (!(a instanceof Set) || !(b instanceof Set) || a.size !== b.size) return false;
        for (var value of a) {
            if (!ktox_hasBy(b, value, ktox_deepEquals)) return false;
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
 * Kotlin's `==` between two values whose TYPE does not say what they are (an Any, a type parameter, a Collection):
 * the value's own equals. A list's is its elements in order, a set's its members, a map's its entries; an instance's
 * is the comparer its class declares; anything else is itself alone.
 *
 * @param {*} a
 * @param {*} b
 * @returns {boolean}
 */
// The comparer of an element that is ITSELF a collection, in the shape a class's own comparer takes (`__ktox_eq`): a
// list's and a map's contents, a set's members in any order, as Kotlin's equals compares them.
const ktox_DeepElements = { __ktox_eq: (a, b) => ktox_deepEquals(a, b) };
const ktox_DeepUnorderedElements = { __ktox_eq: (a, b) => ktox_deepEqualsUnordered(a, b) };

function ktox_anyEquals(a, b) {
    if (a === b) return true;
    if (a == null || b == null) return a == null && b == null;
    if (typeof a !== "object" || typeof b !== "object") return false;
    if (Array.isArray(a) || a instanceof Map || a instanceof Set) return ktox_deepEquals(a, b);
    if (Array.isArray(b) || b instanceof Map || b instanceof Set) return false;
    // `a`'s equals decides, as Kotlin's `a == b` calls it: its class's comparer, or the override an object expression
    // carries `__ktox_equals: true` for. A plain object - a record from the wire, of no class - is compared by the class
    // of the value it meets; an instance of a class declaring no equality is equal only to itself.
    var owner = a.constructor;
    if (owner != null && typeof owner.__ktox_eq === "function") return owner.__ktox_eq(a, b) === true;
    if (a.__ktox_equals === true) return a.equals(b) === true;
    if (owner == null || owner === Object) {
        var other = b.constructor;
        if (other != null && typeof other.__ktox_eq === "function") return other.__ktox_eq(a, b) === true;
    }
    return false;
}

// The comparer of values whose type does not say what they are equal to (core's OWN_EQUALITY_COMPARER: the elements of a
// List<Event>, the keys of a Map<Any, V>): each value's own equals.
const ktox_OwnEquality = { __ktox_eq: (a, b) => ktox_anyEquals(a, b) };

/**
 * Whether `==` on `v` answers by its identity alone, so that a Map's or a Set's own lookup is the whole of a search by
 * ktox_OwnEquality: a primitive, or an instance of a class that declares no equality (an engine's object, a class with
 * no comparer). A plain object is a record from the wire, equal to a data class of the same fields; an array, a Map and
 * a Set are equal by their contents; an object expression overriding equals says so itself.
 *
 * @param {*} v
 * @returns {boolean}
 */
function ktox_identityEqual(v) {
    if (v === null || typeof v !== "object") return true;
    if (v.__ktox_equals === true || Array.isArray(v) || v instanceof Map || v instanceof Set) return false;
    var c = v.constructor;
    if (c == null || c === Object) return false;
    return typeof c.__ktox_eq !== "function";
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
// Kotlin's Pair and Triple are data classes: equal when their parts are, printed "(a, b)", read as first/second/
// third. Each is the array [a, b] it always was here - index reads, destructuring and a Map's entries read [0]/[1] -
// as a subclass carrying the type's own definition: __ktox_eq (the comparer `==` and every element comparison go
// through, the protocol a source data class's emitted comparer follows), equals, toString and the names. Derived
// arrays (map, filter, slice) are plain Arrays, not tuples.
class ktox_Pair extends Array {
    constructor(first, second) {
        super();
        this.push(first, second);
    }
    static get [Symbol.species]() { return Array; }
    get first() { return this[0]; }
    get second() { return this[1]; }
    equals(other) { return ktox_Pair.__ktox_eq(this, other); }
    hashCode() { return (Math.imul(ktox_hashCode(this[0]), 31) + ktox_hashCode(this[1])) | 0; }
    toString() { return "(" + ktox_toString(this[0]) + ", " + ktox_toString(this[1]) + ")"; }
}
ktox_Pair.__ktox_eq = function (a, b) {
    if (a === b) return true;
    if (a == null || b == null || !Array.isArray(a) || !Array.isArray(b) || a.length !== b.length) return false;
    return ktox_deepEquals(a[0], b[0]) && ktox_deepEquals(a[1], b[1]);
};

class ktox_Triple extends Array {
    constructor(first, second, third) {
        super();
        this.push(first, second, third);
    }
    static get [Symbol.species]() { return Array; }
    get first() { return this[0]; }
    get second() { return this[1]; }
    get third() { return this[2]; }
    equals(other) { return ktox_Triple.__ktox_eq(this, other); }
    hashCode() { return (Math.imul((Math.imul(ktox_hashCode(this[0]), 31) + ktox_hashCode(this[1])) | 0, 31) + ktox_hashCode(this[2])) | 0; }
    toString() { return "(" + ktox_toString(this[0]) + ", " + ktox_toString(this[1]) + ", " + ktox_toString(this[2]) + ")"; }
}
// Kotlin's IndexedValue, which `withIndex` answers: the array [index, value] a destructuring lambda takes apart, read
// by name and printed as the data class it is.
class ktox_IndexedValue extends Array {
    constructor(index, value) {
        super();
        this.push(index, value);
    }
    static get [Symbol.species]() { return Array; }
    get index() { return this[0]; }
    get value() { return this[1]; }
    equals(other) { return ktox_IndexedValue.__ktox_eq(this, other); }
    hashCode() { return (Math.imul(ktox_hashCode(this[0]), 31) + ktox_hashCode(this[1])) | 0; }
    toString() { return "IndexedValue(index=" + ktox_toString(this[0]) + ", value=" + ktox_toString(this[1]) + ")"; }
}
ktox_IndexedValue.__ktox_eq = ktox_Pair.__ktox_eq;

// `random`, `randomOrNull`, `shuffled` and `shuffle`, by the host's own generator.
// The default Random's Long, its random bits and its random bytes. A Long is a JS number here, exact only to 2^53.
function ktox_randomLong() {
    return Math.floor(Math.random() * 9007199254740992) - 4503599627370496;
}
function ktox_randomBits(bitCount) {
    if (bitCount <= 0) return 0;
    const word = Math.floor(Math.random() * 4294967296);
    return bitCount >= 32 ? word | 0 : word >>> (32 - bitCount);
}
function ktox_randomBytes(size) {
    const bytes = [];
    for (let i = 0; i < size; i++) bytes.push(Math.floor(Math.random() * 256) - 128);
    return bytes;
}
// kotlin.random's Random(seed): XorWowRandom(seed.toInt(), (seed shr 32).toInt()), bit for bit, with each member
// kotlin.random.Random's own algorithm over it, so a seeded program answers the sequence the JVM answers for that
// seed. A Long is a JS number, exact to 2^53 (documented): nextLong() is exact while it fits, and nextLong(bound) reads
// the 64 bits it draws in halves, exact for a bound below 2^37.
function ktox_randomRangeError(from, until) {
    return ktox_exception("IllegalArgumentException", "Random range is empty: [" + from + ", " + until + ").");
}
class ktox_SeededRandom {
    constructor(seed) {
        const seed1 = seed | 0;
        const seed2 = Math.floor(seed / 4294967296) | 0;
        this.x = seed1;
        this.y = seed2;
        this.z = 0;
        this.w = 0;
        this.v = ~seed1;
        this.addend = (seed1 << 10) ^ (seed2 >>> 4);
        if ((this.x | this.y | this.z | this.w | this.v) === 0) {
            throw ktox_exception("IllegalArgumentException", "Initial state must have at least one non-zero element.");
        }
        for (let i = 0; i < 64; i++) this.next32();
    }
    next32() {
        let t = this.x;
        t = t ^ (t >>> 2);
        this.x = this.y;
        this.y = this.z;
        this.z = this.w;
        const v0 = this.v;
        this.w = v0;
        t = (t ^ (t << 1)) ^ v0 ^ (v0 << 4);
        this.v = t;
        this.addend = (this.addend + 362437) | 0;
        return (t + this.addend) | 0;
    }
    nextBits(bitCount) {
        const r = this.next32();
        if (bitCount === 0) return 0;
        return bitCount >= 32 ? r : r >>> (32 - bitCount);
    }
    nextInt(a, b) {
        if (a === undefined) return this.next32();
        return b === undefined ? this.intRange(0, a) : this.intRange(a, b);
    }
    intRange(from, until) {
        if (!(until > from)) throw ktox_randomRangeError(from, until);
        const n = (until - from) | 0;
        if (n > 0 || n === -2147483648) {
            let rnd;
            if ((n & -n) === n) {
                rnd = this.nextBits(31 - Math.clz32(n));
            } else {
                let v;
                let bits;
                do {
                    bits = this.next32() >>> 1;
                    v = bits % n;
                } while (((bits - v + (n - 1)) | 0) < 0);
                rnd = v;
            }
            return (from + rnd) | 0;
        }
        for (;;) {
            const rnd = this.next32();
            if (rnd >= from && rnd < until) return rnd;
        }
    }
    nextLong(a, b) {
        if (a === undefined) return this.next64();
        return b === undefined ? this.longRange(0, a) : this.longRange(a, b);
    }
    next64() {
        const hi = this.next32();
        const lo = this.next32();
        return hi * 4294967296 + lo;
    }
    longRange(from, until) {
        if (!(until > from)) throw ktox_randomRangeError(from, until);
        const n = until - from;
        if (n > 0) {
            let rnd;
            const nLow = n % 4294967296;
            const nHigh = Math.floor(n / 4294967296);
            const powerOfTwo = nLow === 0 ? nHigh > 0 && (nHigh & (nHigh - 1)) === 0 : nHigh === 0 && ((nLow | 0) & ((nLow - 1) | 0)) === 0;
            if (powerOfTwo) {
                if (nLow !== 0) rnd = this.nextBits(31 - Math.clz32(nLow | 0)) >>> 0;
                else if (nHigh === 1) rnd = this.next32() >>> 0;
                else rnd = this.nextBits(31 - Math.clz32(nHigh)) * 4294967296 + (this.next32() >>> 0);
            } else {
                let v;
                for (;;) {
                    const hi = this.next32();
                    const lo = this.next32();
                    // (hi:lo) ushr 1, as two unsigned words, and its remainder by n in halves.
                    const bitsHi = hi >>> 1;
                    const bitsLo = (hi & 1) * 2147483648 + (lo >>> 1);
                    let r = bitsHi % n;
                    r = (r * 65536 + Math.floor(bitsLo / 65536)) % n;
                    v = (r * 65536 + (bitsLo % 65536)) % n;
                    // Kotlin draws again while bits - v + (n - 1) overflows a Long: bits at or past 2^63 - (n - 1 - v).
                    const d = n - 1 - v;
                    let overflow = false;
                    if (d >= 1) {
                        const high = 2147483647 - Math.floor((d - 1) / 4294967296);
                        const low = 4294967296 - 1 - ((d - 1) % 4294967296);
                        overflow = bitsHi > high || (bitsHi === high && bitsLo >= low);
                    }
                    if (!overflow) break;
                }
                rnd = v;
            }
            return from + rnd;
        }
        for (;;) {
            const rnd = this.next64();
            if (rnd >= from && rnd < until) return rnd;
        }
    }
    nextBoolean() {
        return this.nextBits(1) !== 0;
    }
    nextFloat() {
        return this.nextBits(24) / 16777216;
    }
    double01() {
        const high = this.nextBits(26);
        return (high * 134217728 + this.nextBits(27)) / 9007199254740992;
    }
    nextDouble(a, b) {
        if (a === undefined) return this.double01();
        let from = a;
        let until = b;
        if (b === undefined) {
            from = 0;
            until = a;
        }
        if (!(until > from)) throw ktox_randomRangeError(from, until);
        const size = until - from;
        let r;
        if (!Number.isFinite(size) && Number.isFinite(from) && Number.isFinite(until)) {
            const r1 = this.double01() * (until / 2 - from / 2);
            r = from + r1 + r1;
        } else {
            r = from + this.double01() * size;
        }
        return r >= until ? ktox_nextDown(until) : r;
    }
    nextBytes(size) {
        const bytes = new Array(size);
        let position = 0;
        const steps = Math.floor(size / 4);
        for (let s = 0; s < steps; s++) {
            const value = this.next32();
            for (let k = 0; k < 4; k++) bytes[position + k] = ((value >>> (8 * k)) << 24) >> 24;
            position += 4;
        }
        const remainder = size - position;
        const last = this.nextBits(remainder * 8);
        for (let i = 0; i < remainder; i++) bytes[position + i] = ((last >>> (i * 8)) << 24) >> 24;
        return bytes;
    }
    // MutableList.shuffle(random): from the last index down, each element swapped with one drawn below it.
    shuffle(list) {
        for (let i = list.length - 1; i >= 1; i--) {
            const j = this.intRange(0, i + 1);
            const held = list[j];
            list[j] = list[i];
            list[i] = held;
        }
        return list;
    }
}
// The default Random held as a value (`val r: Random = Random`, a Random parameter handed the default): the same
// members, over Math.random.
const ktox_defaultRandom = {
    nextInt(a, b) {
        if (a === undefined) return Math.floor(Math.random() * 4294967296) - 2147483648;
        const from = b === undefined ? 0 : a;
        const until = b === undefined ? a : b;
        if (!(until > from)) throw ktox_randomRangeError(from, until);
        return from + Math.floor(Math.random() * (until - from));
    },
    nextLong(a, b) {
        if (a === undefined) return ktox_randomLong();
        const from = b === undefined ? 0 : a;
        const until = b === undefined ? a : b;
        if (!(until > from)) throw ktox_randomRangeError(from, until);
        return from + Math.floor(Math.random() * (until - from));
    },
    nextBits(bitCount) {
        return ktox_randomBits(bitCount);
    },
    nextBoolean() {
        return Math.random() < 0.5;
    },
    nextFloat() {
        return Math.random();
    },
    nextDouble(a, b) {
        if (a === undefined) return Math.random();
        const from = b === undefined ? 0 : a;
        const until = b === undefined ? a : b;
        if (!(until > from)) throw ktox_randomRangeError(from, until);
        return from + Math.random() * (until - from);
    },
    nextBytes(size) {
        return ktox_randomBytes(size);
    },
    shuffle(list) {
        return ktox_shuffle(list);
    },
};
function ktox_random(a) {
    if (a.length === 0) throw ktox_exception("NoSuchElementException", "Collection is empty.", _KTOX_RUNTIME_SUPERTYPES);
    return a[Math.floor(Math.random() * a.length)];
}

function ktox_randomOrNull(a) {
    return a.length === 0 ? null : a[Math.floor(Math.random() * a.length)];
}

function ktox_shuffle(a) {
    for (let i = a.length - 1; i > 0; i--) {
        const j = Math.floor(Math.random() * (i + 1));
        const held = a[i];
        a[i] = a[j];
        a[j] = held;
    }
}

function ktox_shuffled(a) {
    const r = Array.from(a);
    ktox_shuffle(r);
    return r;
}

// A list, for `is List` on a value typed Any: an array that is no Pair or Triple (both extend Array here).
function ktox_isListValue(v) {
    return Array.isArray(v) && !(v instanceof ktox_Pair) && !(v instanceof ktox_Triple) && !(v instanceof ktox_IndexedValue);
}

ktox_Triple.__ktox_eq = function (a, b) {
    if (a === b) return true;
    if (a == null || b == null || !Array.isArray(a) || !Array.isArray(b) || a.length !== b.length) return false;
    return ktox_deepEquals(a[0], b[0]) && ktox_deepEquals(a[1], b[1]) && ktox_deepEquals(a[2], b[2]);
};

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

/**
 * Membership by COMPARER — Kotlin's `contains` for a container whose elements compare structurally.
 *
 * The native `has` stays the FAST PATH: an identity hit answers in O(1), and only a structural miss
 * pays for the scan. `for..of` accepts an Array, a Set and a Map key iterator alike, so one shape
 * serves every receiver.
 *
 * @param {*} c an iterable container
 * @param {*} v the sought value
 * @param {function(*, *): boolean} eq
 * @returns {boolean}
 */
/**
 * Where an element EQUAL to v sits in an array, or -1 — the indexOf face of ktox_hasBy, for the callers that must
 * change the element they found (a list's `-=` splices it out). indexOf alone compares with SameValueZero, which
 * never finds a structural equal.
 */
function ktox_indexOfBy(a, v, eq) {
    for (var i = 0; i < a.length; i++) {
        if (eq(a[i], v)) return i;
    }
    return -1;
}

// A collection read through a type that does not say whether it is a list or a set (an Iterable, a Collection), as
// the list of its elements: the array itself where it is one, else its elements in the order it answers them.
function ktox_asList(c) {
    if (c == null || Array.isArray(c)) return c;
    // A program's own Iterable, or a sequence's asIterable() view: the elements its Kotlin iterator walks. Array.from
    // read nothing from one, which has no JS iterator, and `bag.first()` found an empty list.
    if (typeof c === "object" && typeof c.iterator === "function") {
        const out = [];
        const it = c.iterator();
        while (it.hasNext()) out.push(it.next());
        return out;
    }
    return Array.from(c);
}

// The members that CHANGE a collection, reached through a type that does not say whether it is a list or a set (a
// MutableCollection): the value's own, so a set keeps one of each and a list takes every one. `eq` is the elements'
// structural comparer, where they have one.
function ktox_coll_add(c, v, eq) {
    if (c instanceof Set) {
        if (eq !== undefined ? ktox_hasBy(c, v, eq) : c.has(v)) return false;
        c.add(v);
        return true;
    }
    c.push(v);
    return true;
}

function ktox_coll_addAll(c, xs, eq) {
    let changed = false;
    for (const v of xs) {
        if (ktox_coll_add(c, v, eq)) changed = true;
    }
    return changed;
}

function ktox_coll_remove(c, v, eq) {
    if (c instanceof Set) {
        if (eq === undefined) return c.delete(v);
        for (const e of c) {
            if (eq(e, v)) return c.delete(e);
        }
        return false;
    }
    const i = eq !== undefined ? c.findIndex((e) => eq(e, v)) : c.indexOf(v);
    if (i < 0) return false;
    c.splice(i, 1);
    return true;
}

// Takes out of `c` every element `drops` names, and answers whether any went.
function ktox_coll_removeWhere(c, drops) {
    if (c instanceof Set) {
        let changed = false;
        for (const e of Array.from(c)) {
            if (drops(e)) {
                c.delete(e);
                changed = true;
            }
        }
        return changed;
    }
    const n = c.length;
    let kept = 0;
    for (let i = 0; i < n; i++) {
        if (!drops(c[i])) c[kept++] = c[i];
    }
    c.length = kept;
    return kept !== n;
}

function ktox_coll_holds(xs, eq) {
    if (eq !== undefined) return (e) => ktox_hasBy(xs, e, eq);
    if (xs instanceof Set) return (e) => xs.has(e);
    const list = ktox_asList(xs);
    return (e) => list.includes(e);
}

// removeAll and retainAll take the elements, or the predicate that names them.
function ktox_coll_removeAll(c, xs, eq) {
    return ktox_coll_removeWhere(c, typeof xs === "function" ? xs : ktox_coll_holds(xs, eq));
}

function ktox_coll_retainAll(c, xs, eq) {
    const keeps = typeof xs === "function" ? xs : ktox_coll_holds(xs, eq);
    return ktox_coll_removeWhere(c, (e) => !keeps(e));
}

function ktox_coll_clear(c) {
    if (c instanceof Set) c.clear();
    else c.length = 0;
}

// What a `...To` function adds to its destination: a list (an array) appends each value, a set holds each once - by
// `eq` where its elements' equality is their own. Answers the destination, as Kotlin's do.
function ktox_addEach(dst, values, eq) {
    if (dst instanceof Set) {
        for (const v of values) if (eq === undefined ? !dst.has(v) : !ktox_hasBy(dst, v, eq)) dst.add(v);
    } else {
        for (const v of values) dst.push(v);
    }
    return dst;
}

function ktox_hasBy(c, v, eq) {
    if (typeof c.has === "function") {
        if (c.has(v)) return true;
        // A value equal only to itself is the one the Set's own lookup finds, or none.
        if (eq === ktox_OwnEquality.__ktox_eq && ktox_identityEqual(v)) return false;
    }
    for (var e of c) {
        if (eq(e, v)) return true;
    }
    return false;
}

/**
 * The `[key, value]` entry of `m` whose key compares equal to `k` under `eq`, or undefined.
 *
 * The one lookup shape behind every keyed member — get, put, remove, getOrPut and friends all need
 * the EXISTING key (LinkedHashMap's contract: the first insertion keeps the slot), not merely the
 * value. `m.has(k)` first, so an identity hit stays O(1).
 *
 * @param {Map} m
 * @param {*} k
 * @param {function(*, *): boolean} eq
 * @returns {Array|undefined}
 */
function ktox_entryBy(m, k, eq) {
    if (m.has(k)) return [k, m.get(k)];
    // A key equal only to itself is the one the Map's own lookup finds, or none.
    if (eq === ktox_OwnEquality.__ktox_eq && ktox_identityEqual(k)) return undefined;
    for (var e of m) {
        if (eq(e[0], k)) return e;
    }
    return undefined;
}

/**
 * The elements of `iterable` with structural duplicates dropped — FIRST occurrence wins, which is
 * Kotlin's contract for `distinct`, `toSet` and `setOf` alike. A JS `Set` cannot be made to
 * collapse two structurally-equal members after construction, so the dedupe happens before it.
 *
 * @param {*} iterable
 * @param {function(*, *): boolean} eq
 * @returns {Array}
 */
function ktox_dedupeBy(iterable, eq) {
    var r = [];
    // The values equal only to themselves are told apart by identity, in a Set: a set of an interface's handles is
    // built in one pass. No other value is equal to one of them (ktox_identityEqual).
    var seen = eq === ktox_OwnEquality.__ktox_eq ? new Set() : null;
    for (var v of iterable) {
        if (seen !== null && ktox_identityEqual(v)) {
            if (!seen.has(v)) { seen.add(v); r.push(v); }
            continue;
        }
        if (!ktox_hasBy(r, v, eq)) r.push(v);
    }
    return r;
}

/**
 * `[key, value]` entries with structurally-equal keys merged — the FIRST key keeps the slot, the
 * LAST value wins it, which is LinkedHashMap's contract for `mapOf(k to "x", k to "y")`.
 *
 * @param {*} entries an iterable of `[key, value]` pairs
 * @param {function(*, *): boolean} eq
 * @returns {Array}
 */
function ktox_entriesDedupeBy(entries, eq) {
    var r = [];
    // A key equal only to itself keeps its slot by identity, in a Map (see ktox_dedupeBy).
    var seen = eq === ktox_OwnEquality.__ktox_eq ? new Map() : null;
    outer: for (var e of entries) {
        if (seen !== null && ktox_identityEqual(e[0])) {
            var held = seen.get(e[0]);
            if (held !== undefined) { held[1] = e[1]; continue; }
            var fresh = [e[0], e[1]];
            seen.set(e[0], fresh);
            r.push(fresh);
            continue;
        }
        for (var q of r) {
            if (eq(q[0], e[0])) { q[1] = e[1]; continue outer; }
        }
        r.push([e[0], e[1]]);
    }
    return r;
}

// ─── Grouping ──────────────────────────────────────────────────────────────────────────────
// Kotlin's Grouping, `groupingBy`'s answer: the source and its key selector. Nothing is grouped until an operation
// aggregates it, and each operation is aggregateTo with its own operation, as Kotlin defines them. `eq` is the KEY
// comparer for a key that compares structurally: a JS Map keys on SameValueZero.
function ktox_groupingBy(source, keyOf) {
    return { source: source, keyOf: keyOf };
}

// Each element in order hands the operation (key, accumulator, element, first), and its answer becomes the key's entry
// in dest; `first` is whether dest held no entry for the key yet.
function ktox_grouping_aggregateTo(g, dest, op, eq) {
    for (var e of g.source) {
        var k = g.keyOf(e);
        var entry = eq ? ktox_entryBy(dest, k, eq) : (dest.has(k) ? [k, dest.get(k)] : undefined);
        // Stored under the key already there (a Kotlin map keeps it); the operation gets the element's own.
        dest.set(entry === undefined ? k : entry[0], op(k, entry === undefined ? null : entry[1], e, entry === undefined));
    }
    return dest;
}

function ktox_grouping_aggregate(g, op, eq) {
    return ktox_grouping_aggregateTo(g, new Map(), op, eq);
}

function ktox_grouping_foldTo(g, dest, initial, op, eq) {
    return ktox_grouping_aggregateTo(g, dest, function (k, acc, e, first) { return op(first ? initial : acc, e); }, eq);
}

function ktox_grouping_fold(g, initial, op, eq) {
    return ktox_grouping_foldTo(g, new Map(), initial, op, eq);
}

function ktox_grouping_foldBySelectorTo(g, dest, initialOf, op, eq) {
    return ktox_grouping_aggregateTo(g, dest, function (k, acc, e, first) { return op(k, first ? initialOf(k, e) : acc, e); }, eq);
}

function ktox_grouping_foldBySelector(g, initialOf, op, eq) {
    return ktox_grouping_foldBySelectorTo(g, new Map(), initialOf, op, eq);
}

function ktox_grouping_reduceTo(g, dest, op, eq) {
    return ktox_grouping_aggregateTo(g, dest, function (k, acc, e, first) { return first ? e : op(k, acc, e); }, eq);
}

function ktox_grouping_reduce(g, op, eq) {
    return ktox_grouping_reduceTo(g, new Map(), op, eq);
}

function ktox_grouping_eachCountTo(g, dest, eq) {
    return ktox_grouping_foldTo(g, dest, 0, function (acc) { return acc + 1; }, eq);
}

function ktox_grouping_eachCount(g, eq) {
    return ktox_grouping_eachCountTo(g, new Map(), eq);
}

// Kotlin's String.replace(oldValue, newValue, ignoreCase): every occurrence of oldValue from the start,
// each stepped past by its length and by at least one character, so an empty oldValue occurs before
// every character and once at the end ("abc" becomes "-a-b-c-"). ignoreCase searches lowercased copies
// and keeps the original text. Inside the loop the search never starts past the length, where JS's
// indexOf would still find an empty needle and Kotlin's would not.
function ktox_replace(s, oldValue, newValue, ignoreCase) {
    var hay = ignoreCase ? s.toLowerCase() : s;
    var needle = ignoreCase ? oldValue.toLowerCase() : oldValue;
    var at = hay.indexOf(needle);
    if (at < 0) return s;
    var out = "";
    var from = 0;
    do {
        out += s.substring(from, at) + newValue;
        from = at + oldValue.length;
        if (at >= s.length) break;
        at = hay.indexOf(needle, at + Math.max(oldValue.length, 1));
    } while (at > 0);
    return out + s.substring(from);
}

// Kotlin's findAnyOf, or findLastAnyOf when `last`: the first (or last) index at which any of `strings`
// occurs, paired with the string that occurs there ([index, string], a Pair), or null. At one index the
// string listed first wins. One needle compared case-sensitively takes Kotlin's own indexOf / lastIndexOf
// path, whose clamping differs at the edges. A `startIndex` of undefined is Kotlin's default: 0, or the
// last index when `last`. Kotlin defines indexOfAny and lastIndexOfAny as this call's index.
function ktox_findAnyOf(s, strings, startIndex, ignoreCase, last) {
    var xs = Array.from(strings);
    var at = function (i) {
        for (var j = 0; j < xs.length; j++) {
            var x = xs[j];
            if (i >= 0 && i <= s.length - x.length &&
                (ignoreCase ? s.substring(i, i + x.length).toLowerCase() === x.toLowerCase() : s.startsWith(x, i))) {
                return x;
            }
        }
        return undefined;
    };
    if (!last) {
        var from = startIndex === undefined ? 0 : startIndex;
        if (!ignoreCase && xs.length === 1) {
            var first = s.indexOf(xs[0], from);
            return first < 0 ? null : [first, xs[0]];
        }
        for (var i = Math.max(from, 0); i <= s.length; i++) {
            var hit = at(i);
            if (hit !== undefined) return [i, hit];
        }
        return null;
    }
    var fromLast = startIndex === undefined ? s.length - 1 : startIndex;
    if (!ignoreCase && xs.length === 1) {
        if (fromLast < 0) return null;
        var lastAt = s.lastIndexOf(xs[0], Math.min(fromLast, s.length - xs[0].length));
        return lastAt < 0 || s.length < xs[0].length ? null : [lastAt, xs[0]];
    }
    for (var k = Math.min(fromLast, s.length - 1); k >= 0; k--) {
        var lastHit = at(k);
        if (lastHit !== undefined) return [k, lastHit];
    }
    return null;
}

// Kotlin's split over one or more plain delimiters, with ignoreCase and limit. `limit` is a maximum part
// count whose last part keeps everything left unsplit (0 means none), and a negative one throws, as
// Kotlin's does. One non-empty delimiter walks indexOf; several, or an empty one, walk findAnyOf, where
// an empty match moves the next search on by one character. JS's own String.split differs on both
// counts: "abc".split("") has no empty ends, and its limit truncates.
function ktox_split(s, delimiters, ignoreCase, limit) {
    var k = limit === undefined ? 0 : limit;
    if (k < 0) {
        throw ktox_exception(
            "IllegalArgumentException",
            "Limit must be non-negative, but was " + k,
            _KTOX_RUNTIME_SUPERTYPES,
        );
    }
    var ds = Array.from(delimiters);
    var parts = [];
    if (ds.length === 1 && ds[0].length > 0) {
        var hay = ignoreCase ? s.toLowerCase() : s;
        var d = ignoreCase ? ds[0].toLowerCase() : ds[0];
        var next = hay.indexOf(d, 0);
        if (next === -1 || k === 1) return [s];
        var cur = 0;
        do {
            parts.push(s.substring(cur, next));
            cur = next + d.length;
            if (k > 0 && parts.length === k - 1) break;
            next = hay.indexOf(d, cur);
        } while (next !== -1);
        parts.push(s.substring(cur));
        return parts;
    }
    var start = 0;
    var searchFrom = 0;
    var counter = 0;
    for (;;) {
        counter++;
        var match = (k > 0 && counter >= k) || searchFrom > s.length ? null : ktox_findAnyOf(s, ds, searchFrom, ignoreCase, false);
        if (match === null) {
            parts.push(s.substring(start));
            return parts;
        }
        parts.push(s.substring(start, match[0]));
        start = match[0] + match[1].length;
        searchFrom = start + (match[1].length === 0 ? 1 : 0);
    }
}


// Kotlin's toString for the values this runtime represents with JS's own: a list or an array is a JS
// array, a set a JS Set and a map a JS Map, and JS prints those as "1,2", "[object Set]" and
// "[object Map]" where Kotlin prints "[1, 2]", "[1, 2]" and "{a=1}". Elements print the same way; null
// and undefined print "null"; anything else prints as JS prints it (a class's own toString included).
// Kotlin's Double.toString, which JS's own is not: JS writes a whole-valued number without a fraction ("1" for
// 1.0) where Kotlin writes "1.0", and switches to exponent form at a different size (1e21 against 1e7). Only the
// static type says a value is a Double, so the emitter calls this where it knows.
//
// Kotlin's shape (Java's): a NaN is "NaN" and the infinities are "Infinity"/"-Infinity"; zero keeps its sign as
// "0.0"/"-0.0"; a magnitude in [1e-3, 1e7) is written plainly with at least one digit after the point; anything else
// is d.dddEn, the mantissa in [1, 10) with at least one fraction digit. toExponential() with no argument gives the
// shortest digits that read back as the same number, which is what Kotlin prints.
// Rounds a double to the nearest IEEE binary32, the way Kotlin's Float rounds after every operation. Math.fround is
// exactly that; a Float32Array store is the same rounding for an engine whose V8 predates it. Which one is decided
// once, at load, rather than on every call.
// Kotlin's Unit object, where a program reads it as a value: a JS function answering Unit returns undefined, so core
// marks the reads and each one answers this. It prints as Kotlin prints it, and is equal to itself alone.
var ktox_Unit = Object.freeze({ toString: function () { return "kotlin.Unit"; } });

// What an expression of type Unit answers once evaluated (its argument, the expression, is evaluated by the call).
function ktox_unit() {
    return ktox_Unit;
}

var ktox_fround_native = Math.fround || null;
var ktox_fround_cell = ktox_fround_native === null ? new Float32Array(1) : null;

// Kotlin's Double.toInt(): truncation toward zero, SATURATED at the Int bounds, NaN to 0 (`| 0` wraps instead).
function ktox_toInt32(v) {
    if (v !== v) return 0;
    if (v >= 2147483647) return 2147483647;
    if (v <= -2147483648) return -2147483648;
    return Math.trunc(v);
}

// Kotlin's Double.toLong(): truncation toward zero, NaN to 0; a double past 2^53 is already an integer.
function ktox_toInt64(v) {
    if (v !== v) return 0;
    return Math.trunc(v);
}

// Kotlin's round(): half to EVEN, where Math.round is half up (2.5 is 2, 3.5 is 4, -2.5 is -2).
// kotlin.math's log(x, base): NaN for a base that is not positive or is one, else ln x over ln base. Math.log takes
// one argument, so `log(8.0, 2.0)` answered ln 8.
function ktox_log(x, base) {
    if (base <= 0 || base === 1) return NaN;
    return Math.log(x) / Math.log(base);
}
// The neighbours of a double, its ulp, its sign copied from another and its IEEE remainder, as Java's Math.nextUp,
// nextDown, nextAfter, ulp, copySign and IEEEremainder answer them, which is what kotlin.math calls. A neighbour is
// read through the double's bits.
const ktox_doubleBits = new Float64Array(1);
const ktox_doubleWords = new Uint32Array(ktox_doubleBits.buffer);
const ktox_lowWord = new Uint8Array(new Uint16Array([1]).buffer)[0] === 1 ? 0 : 1;
function ktox_nextUp(x) {
    if (Number.isNaN(x) || x === Infinity) return x;
    if (x === 0) return Number.MIN_VALUE;
    ktox_doubleBits[0] = x;
    const lo = ktox_lowWord;
    const hi = 1 - ktox_lowWord;
    if (x > 0) {
        ktox_doubleWords[lo] = (ktox_doubleWords[lo] + 1) >>> 0;
        if (ktox_doubleWords[lo] === 0) ktox_doubleWords[hi] += 1;
    } else {
        if (ktox_doubleWords[lo] === 0) ktox_doubleWords[hi] -= 1;
        ktox_doubleWords[lo] = (ktox_doubleWords[lo] - 1) >>> 0;
    }
    return ktox_doubleBits[0];
}
function ktox_nextDown(x) {
    return -ktox_nextUp(-x);
}
function ktox_nextTowards(x, to) {
    if (Number.isNaN(x) || Number.isNaN(to)) return NaN;
    if (x === to) return to;
    return to > x ? ktox_nextUp(x) : ktox_nextDown(x);
}
function ktox_ulp(x) {
    if (Number.isNaN(x)) return NaN;
    x = Math.abs(x);
    if (x === Infinity) return Infinity;
    if (x === Number.MAX_VALUE) return x - ktox_nextDown(x);
    return ktox_nextUp(x) - x;
}
function ktox_withSign(magnitude, sign) {
    const negative = sign < 0 || Object.is(sign, -0);
    return negative ? -Math.abs(magnitude) : Math.abs(magnitude);
}
function ktox_IEEErem(x, y) {
    if (Number.isNaN(x) || Number.isNaN(y) || !Number.isFinite(x) || y === 0) return NaN;
    if (!Number.isFinite(y)) return x;
    const q = x / y;
    let n = Math.round(q);
    // Halfway: the even quotient, as IEEE rounds.
    if (Math.abs(q - Math.trunc(q)) === 0.5) n = 2 * Math.round(q / 2);
    const r = x - n * y;
    return r === 0 ? (x < 0 || Object.is(x, -0) ? -0 : 0) : r;
}
function ktox_round(v) {
    var r = Math.round(v);
    if (Math.abs(v % 1) === 0.5 && r % 2 !== 0) return r - 1;
    return r;
}

// Kotlin's toString(radix) on an integral number: digits 0-9a-z, a leading minus, radix 2..36 or
// IllegalArgumentException.
function ktox_intToString(v, radix) {
    if (radix < 2 || radix > 36) {
        throw ktox_exception("IllegalArgumentException", "radix " + radix + " was not in valid range 2..36", _KTOX_ARGUMENT_SUPERTYPES);
    }
    return Math.trunc(v).toString(radix);
}

// Kotlin's substring(start[, end]) checks its bounds - begin <= end <= length - and throws
// StringIndexOutOfBoundsException; JS's substring CLAMPS ("abc".substring(0, 5) is "abc") and swaps a reversed pair.
var _KTOX_STRING_INDEX_SUPERTYPES = { IndexOutOfBoundsException: true, RuntimeException: true, Exception: true, Throwable: true };
function ktox_substring(s, start, end) {
    if (end === undefined) end = s.length;
    if (start < 0 || end > s.length || start > end) {
        throw ktox_exception(
            "StringIndexOutOfBoundsException",
            "begin " + start + ", end " + end + ", length " + s.length,
            _KTOX_STRING_INDEX_SUPERTYPES,
        );
    }
    return s.substring(start, end);
}

// Kotlin's Int and Long division and remainder throw ArithmeticException on a zero divisor, where JS answers
// Infinity, 0 (after `| 0`) or NaN. The Int quotient is truncated and wrapped: Int.MIN_VALUE / -1 is itself.
var _KTOX_ARITHMETIC_SUPERTYPES = { ArithmeticException: true, RuntimeException: true, Exception: true, Throwable: true };
function ktox_divisionByZero() {
    return ktox_exception("ArithmeticException", "/ by zero", _KTOX_ARITHMETIC_SUPERTYPES);
}
function ktox_idiv(a, b) {
    if (b === 0) throw ktox_divisionByZero();
    return (Math.trunc(a / b) | 0);
}
// A Long's bitwise operations (core's LONG_BITWISE). A Long is 64 bits and JS's bit operators 32: the value is split
// into its signed high and unsigned low words, each combined with them, and joined back - exact for every Long a JS
// number holds exactly (|v| < 2^53, documented). Shifts use the count's low six bits, as Kotlin's do.
const KTOX_W = 4294967296;
function ktox_long_words(v) {
    const lo = ((v % KTOX_W) + KTOX_W) % KTOX_W;
    return [(v - lo) / KTOX_W, lo];
}
function ktox_long_join(hi, lo) {
    return (hi | 0) * KTOX_W + (lo >>> 0);
}
function ktox_long_and(a, b) {
    const [ah, al] = ktox_long_words(a); const [bh, bl] = ktox_long_words(b);
    return ktox_long_join(ah & bh, al & bl);
}
function ktox_long_or(a, b) {
    const [ah, al] = ktox_long_words(a); const [bh, bl] = ktox_long_words(b);
    return ktox_long_join(ah | bh, al | bl);
}
function ktox_long_xor(a, b) {
    const [ah, al] = ktox_long_words(a); const [bh, bl] = ktox_long_words(b);
    return ktox_long_join(ah ^ bh, al ^ bl);
}
function ktox_long_shl(v, n) {
    let r = v * Math.pow(2, ((n % 64) + 64) % 64);
    if (r >= 9223372036854775808 || r < -9223372036854775808) r = ((r + 9223372036854775808) % 18446744073709551616 + 18446744073709551616) % 18446744073709551616 - 9223372036854775808;
    return r;
}
function ktox_long_shr(v, n) {
    return Math.floor(v / Math.pow(2, ((n % 64) + 64) % 64));
}
function ktox_long_ushr(v, n) {
    n = ((n % 64) + 64) % 64;
    if (n === 0) return v;
    const [hi, lo] = ktox_long_words(v);
    const uhi = hi >>> 0;
    if (n >= 32) return Math.floor(uhi / Math.pow(2, n - 32));
    return Math.floor(uhi / Math.pow(2, n)) * KTOX_W + (uhi % Math.pow(2, n)) * Math.pow(2, 32 - n) + Math.floor(lo / Math.pow(2, n));
}

function ktox_irem(a, b) {
    if (b === 0) throw ktox_divisionByZero();
    return a % b;
}
function ktox_ldiv(a, b) {
    if (b === 0) throw ktox_divisionByZero();
    return Math.trunc(a / b);
}

// Kotlin's roundToInt()/roundToLong(): half UP (2.5 is 3, -2.5 is -2), SATURATED at the bounds, and NaN throws
// IllegalArgumentException - where Math.round passed 1e10 and NaN straight through.
var _KTOX_ARGUMENT_SUPERTYPES = { IllegalArgumentException: true, RuntimeException: true, Exception: true, Throwable: true };
function ktox_roundToInt32(v) {
    if (v !== v) throw ktox_exception("IllegalArgumentException", "Cannot round NaN value.", _KTOX_ARGUMENT_SUPERTYPES);
    return ktox_toInt32(Math.floor(v + 0.5));
}
function ktox_roundToInt64(v) {
    if (v !== v) throw ktox_exception("IllegalArgumentException", "Cannot round NaN value.", _KTOX_ARGUMENT_SUPERTYPES);
    return Math.floor(v + 0.5);
}

function ktox_fround(v) {
    if (ktox_fround_native !== null) return ktox_fround_native(v);
    ktox_fround_cell[0] = v;
    return ktox_fround_cell[0];
}

// The shared body. A Float and a Double are written the same way and differ only in how many digits "reads back as
// the same number" leaves: Kotlin writes 1.0f/3 as "0.33333334" and the double holding it as "0.3333333432674408".
function ktox_floating_string(v, isFloat) {
    if (v !== v) return "NaN";
    if (v === Infinity) return "Infinity";
    if (v === -Infinity) return "-Infinity";
    var sign = "";
    if (v < 0 || (v === 0 && 1 / v < 0)) {
        sign = "-";
        v = -v;
    }
    if (v === 0) return sign + "0.0";
    var parts = v.toExponential().split("e");
    if (isFloat) {
        // Nine digits always suffice for a binary32, and the shortest of them that reads back as this same Float is
        // what Kotlin prints.
        for (var precision = 0; precision < 9; precision++) {
            var candidate = v.toExponential(precision);
            if (ktox_fround(Number(candidate)) === v) {
                parts = candidate.split("e");
                break;
            }
        }
    }
    var digits = parts[0].replace(".", "").replace(/0+$/, "");
    if (digits === "") digits = "0";
    var exponent = parseInt(parts[1], 10);
    if (exponent >= -3 && exponent < 7) {
        if (exponent >= 0) {
            var head = digits.slice(0, exponent + 1);
            while (head.length < exponent + 1) head += "0";
            var tail = digits.slice(exponent + 1);
            return sign + head + "." + (tail === "" ? "0" : tail);
        }
        var zeros = "";
        for (var i = 0; i < -exponent - 1; i++) zeros += "0";
        return sign + "0." + zeros + digits;
    }
    var lead = digits.slice(0, 1);
    var rest = digits.slice(1);
    return sign + lead + "." + (rest === "" ? "0" : rest) + "E" + exponent;
}

function ktox_tostring_double(v) {
    // A Double? that is null prints as Kotlin prints it (the formatter read a member of null).
    if (v === null || v === undefined) return "null";
    return ktox_floating_string(v, false);
}

function ktox_tostring_float(v) {
    if (v === null || v === undefined) return "null";
    return ktox_floating_string(v, true);
}

// isNullOrEmpty: null, or a String, a list, a Map or a Set with nothing in it, the receiver read once. Rendered as
// `v == null || v.length === 0` it read the receiver twice, and an empty Map or Set, which has no length, was not empty.
function ktox_isNullOrEmpty(v) {
    if (v == null) return true;
    if (typeof v === "string" || Array.isArray(v)) return v.length === 0;
    return v.size === 0;
}

// isNullOrBlank: null, or a String of nothing but whitespace, the receiver read once.
function ktox_isNullOrBlank(s) {
    return s == null || s.trim().length === 0;
}

function ktox_toString(v) {
    if (v === null || v === undefined) return "null";
    if (v instanceof ktox_Pair || v instanceof ktox_Triple || v instanceof ktox_IndexedValue) return v.toString();
    if (Array.isArray(v)) {
        // A range prints its bounds (`0..2`), not its elements.
        var range = ktox_rangeText(v);
        if (range !== null) return range;
        // A map's entry is the array [key, value] that carries both by name too, and prints `key=value`.
        if (v.length === 2 && "key" in v && "value" in v) return ktox_toString(v.key) + "=" + ktox_toString(v.value);
        return "[" + v.map(ktox_toString).join(", ") + "]";
    }
    if (v instanceof Set) return "[" + Array.from(v, ktox_toString).join(", ") + "]";
    if (v instanceof Map) {
        return "{" + Array.from(v, function (e) { return ktox_toString(e[0]) + "=" + ktox_toString(e[1]); }).join(", ") + "}";
    }
    // A number that is not whole, or is past a Long's range, is a Double (or a Float, written as the Double it is here):
    // Kotlin's digits and exponent, where JS writes "0.00001" and "1.5e+300". A whole one in a Long's range prints as
    // the Int or Long it is here (a whole Double held as an Any too; documented).
    if (typeof v === "number" && (!Number.isInteger(v) || Math.abs(v) >= 9.2233720368547758e18)) return ktox_tostring_double(v);
    return String(v);
}

// Kotlin's toString for a Pair or a Triple, which this runtime represents as an array: "(a, 1)". Only the
// emitter knows a value is one, from its type.
function ktox_tupleToString(v) {
    if (v === null || v === undefined) return "null";
    return "(" + v.map(ktox_toString).join(", ") + ")";
}

// The globals the emitters render. Assigned rather than exported so the emitted call site needs no
// import and no namespace — see the note at the top.
// A function value converted to a `fun interface` (a SAM conversion) is an OBJECT in Kotlin: the interface's one
// abstract method runs the function, so a call through the interface is a method call whatever made the value (see
// ktox_sam in ktox-lib.lua). `varargAt` is the index of the method's vararg parameter or -1 (the method takes those
// arguments listed, the function takes them as one array); `defaults` holds the interface's default members, if any.
function ktox_sam(fn, method, varargAt, interfaces, defaults) {
    var object = defaults ? Object.assign({}, defaults) : {};
    object.__ktox_interfaces = interfaces;
    object[method] = varargAt < 0
        ? function (...args) { return fn(...args); }
        : function (...args) { return fn(...args.slice(0, varargAt), args.slice(varargAt)); };
    return object;
}

// A `fun interface` value handed to a native, which calls a FUNCTION: the value's method, bound to it.
function ktox_samFn(object, method) {
    if (object === null || object === undefined) return object;
    return function (...args) { return object[method](...args); };
}

// Kotlin's `"...".format(args)` / `String.format(f, args)`: Java's Formatter, the part of its spec a program spells by
// hand. `%[index$][flags][width][.precision]conversion` - flags `-#+ 0,(`, conversions b B s S c C d o x X e E f g
// G h H % n. Rounding is Java's HALF_UP on the value's exact decimal expansion, which toFixed / toExponential give
// for a non-negative value (the sign goes on afterwards: their tie rule is "the larger", HALF_UP's is "away from
// zero"). A `d` on a non-integer, a missing argument and an unknown conversion throw IllegalArgumentException
// (Java's IllegalFormat family extends it). This target refused `format` outright before.
function ktox_format_pad(text, flags, width) {
    if (width < 0 || text.length >= width) return text;
    var fill = " ".repeat(width - text.length);
    return flags.indexOf("-") >= 0 ? text + fill : fill + text;
}

function ktox_format_group(digits) {
    var out = "";
    for (var i = 0; i < digits.length; i++) {
        if (i > 0 && (digits.length - i) % 3 === 0) out += ",";
        out += digits.charAt(i);
    }
    return out;
}

// A signed number's text: `body` the digits (a decimal point and fraction included), `intDigits` its integer part.
function ktox_format_number(negative, body, flags, width, intDigits) {
    if (intDigits !== undefined && flags.indexOf(",") >= 0) body = ktox_format_group(intDigits) + body.substring(intDigits.length);
    var sign = "", tail = "";
    if (negative) {
        if (flags.indexOf("(") >= 0) { sign = "("; tail = ")"; } else sign = "-";
    } else if (flags.indexOf("+") >= 0) {
        sign = "+";
    } else if (flags.indexOf(" ") >= 0) {
        sign = " ";
    }
    if (flags.indexOf("0") >= 0 && width > sign.length + body.length + tail.length) {
        body = "0".repeat(width - sign.length - body.length - tail.length) + body;
    }
    return ktox_format_pad(sign + body + tail, flags, width);
}

// The SHORTEST decimal spelling of a non-negative finite double, as its significant digits and the position of the
// decimal point among them (`pointPos` digits precede it: 0.00125 is "125" at -2). Java's Formatter rounds THESE
// digits half-up (2.675 prints "2.68" where the exact expansion toFixed rounds gives "2.67"), and String() spells
// them.
function ktox_format_digits(abs) {
    if (abs === 0) return { digits: "0", pointPos: 1 };
    var text = String(abs);
    var e = text.search(/[eE]/);
    var mantissa = e < 0 ? text : text.substring(0, e);
    var exponent = e < 0 ? 0 : parseInt(text.substring(e + 1), 10);
    var dot = mantissa.indexOf(".");
    var int = dot < 0 ? mantissa : mantissa.substring(0, dot);
    var frac = dot < 0 ? "" : mantissa.substring(dot + 1);
    var digits = int + frac;
    var pointPos = int.length + exponent;
    var lead = digits.match(/^0*/)[0].length;
    digits = digits.substring(lead);
    pointPos -= lead;
    digits = digits.replace(/0+$/, "");
    if (digits === "") return { digits: "0", pointPos: 1 };
    return { digits: digits, pointPos: pointPos };
}

// Keeps the first `keep` significant digits, rounding HALF_UP on the next; a carry out of the first digit adds one
// and moves the point.
function ktox_format_keep(d, keep) {
    if (keep < 0) return { digits: "", pointPos: d.pointPos };
    if (keep >= d.digits.length) return d;
    var kept = d.digits.substring(0, keep);
    var pointPos = d.pointPos;
    if (d.digits.charAt(keep) >= "5") {
        var chars = kept.split("");
        var i = chars.length - 1;
        var carry = true;
        while (i >= 0 && carry) {
            if (chars[i] === "9") { chars[i] = "0"; } else { chars[i] = String.fromCharCode(chars[i].charCodeAt(0) + 1); carry = false; }
            i--;
        }
        kept = chars.join("");
        if (carry) { kept = "1" + kept; pointPos += 1; }
    }
    return { digits: kept, pointPos: pointPos };
}

// Fixed notation with p decimals.
function ktox_format_fixed(abs, p) {
    var d = ktox_format_digits(abs);
    d = ktox_format_keep(d, d.pointPos + p);
    var int, frac;
    if (d.pointPos <= 0) {
        int = "0";
        frac = "0".repeat(-d.pointPos) + d.digits;
    } else {
        int = d.digits.substring(0, d.pointPos) + "0".repeat(Math.max(0, d.pointPos - d.digits.length));
        frac = d.digits.substring(d.pointPos);
    }
    frac = (frac + "0".repeat(p)).substring(0, p);
    return p === 0 ? int : int + "." + frac;
}

// Scientific notation with p decimals: d.ddd e+xx.
function ktox_format_exp(abs, p, upper) {
    var d = ktox_format_keep(ktox_format_digits(abs), p + 1);
    var digits = d.digits + "0".repeat(Math.max(0, p + 1 - d.digits.length));
    var exponent = abs === 0 ? 0 : d.pointPos - 1;
    var text = digits.charAt(0);
    if (p > 0) text += "." + digits.substring(1, p + 1);
    var ed = String(Math.abs(exponent));
    if (ed.length < 2) ed = "0" + ed;
    return text + (upper ? "E" : "e") + (exponent < 0 ? "-" : "+") + ed;
}

function ktox_format_mismatch(conv, v) {
    return ktox_exception("IllegalArgumentException", conv + " != " + (v === null || v === undefined ? "null" : typeof v), _KTOX_RUNTIME_SUPERTYPES);
}

function ktox_format_one(v, flags, width, precision, conv, spec) {
    var lower = conv.toLowerCase();
    var upper = conv !== lower;
    var isNull = v === null || v === undefined;
    var isInteger = typeof v === "number" && Number.isInteger(v);
    var text;
    switch (lower) {
        case "b":
            text = isNull ? "false" : (typeof v === "boolean" ? String(v) : "true");
            if (precision >= 0) text = text.substring(0, precision);
            text = ktox_format_pad(text, flags, width);
            break;
        case "h":
            text = isNull ? "null" : (ktox_hashCode(v) >>> 0).toString(16);
            if (precision >= 0) text = text.substring(0, precision);
            text = ktox_format_pad(text, flags, width);
            break;
        case "s":
            text = isNull ? "null" : ktox_toString(v);
            if (precision >= 0) text = text.substring(0, precision);
            text = ktox_format_pad(text, flags, width);
            break;
        case "c":
            if (isNull) text = "null";
            else if (isInteger) text = String.fromCodePoint(v);
            else if (typeof v === "string" && v.length === 1) text = v;
            else throw ktox_format_mismatch(conv, v);
            text = ktox_format_pad(text, flags, width);
            break;
        case "d": {
            if (!isInteger) throw ktox_format_mismatch(conv, v);
            var digits = Math.abs(v) < 1e21 ? Math.abs(v).toFixed(0) : String(Math.abs(v));
            text = ktox_format_number(v < 0, digits, flags, width, digits);
            break;
        }
        case "o":
        case "x": {
            if (!isInteger) throw ktox_format_mismatch(conv, v);
            var radix = lower === "x" ? 16 : 8;
            var body;
            if (v >= 0) body = v.toString(radix);
            else if (v >= -2147483648) body = (v >>> 0).toString(radix); // an Int: its 32-bit two's complement
            else body = BigInt.asUintN(64, BigInt(v)).toString(radix);
            var prefix = flags.indexOf("#") >= 0 ? (radix === 16 ? "0x" : "0") : "";
            if (flags.indexOf("0") >= 0 && width > prefix.length + body.length) body = "0".repeat(width - prefix.length - body.length) + body;
            text = ktox_format_pad(prefix + body, flags, width);
            break;
        }
        case "f":
        case "e":
        case "g": {
            if (typeof v !== "number") throw ktox_format_mismatch(conv, v);
            if (v !== v) { text = ktox_format_pad("NaN", flags, width); break; }
            if (!isFinite(v)) {
                var inf = v > 0 ? (flags.indexOf("+") >= 0 ? "+Infinity" : "Infinity") : (flags.indexOf("(") >= 0 ? "(Infinity)" : "-Infinity");
                text = ktox_format_pad(inf, flags, width);
                break;
            }
            var negative = v < 0 || (v === 0 && 1 / v < 0);
            var abs = Math.abs(v);
            if (lower === "f") {
                var fixed = ktox_format_fixed(abs, precision < 0 ? 6 : precision);
                text = ktox_format_number(negative, fixed, flags, width, fixed.split(".")[0]);
            } else if (lower === "e") {
                text = ktox_format_number(negative, ktox_format_exp(abs, precision < 0 ? 6 : precision, upper), flags, width, undefined);
            } else {
                // %g: p significant digits; the ROUNDED magnitude decides between the two notations.
                var p = precision < 0 ? 6 : (precision === 0 ? 1 : precision);
                var rounded = ktox_format_keep(ktox_format_digits(abs), p);
                var exponent = abs === 0 ? 0 : rounded.pointPos - 1;
                if (exponent >= -4 && exponent < p) {
                    var plain = ktox_format_fixed(abs, Math.max(0, p - 1 - exponent));
                    text = ktox_format_number(negative, plain, flags, width, plain.split(".")[0]);
                } else {
                    text = ktox_format_number(negative, ktox_format_exp(abs, p - 1, upper), flags, width, undefined);
                }
            }
            break;
        }
        default:
            throw ktox_exception("IllegalArgumentException", "Conversion = '" + conv + "'", _KTOX_RUNTIME_SUPERTYPES);
    }
    return upper ? text.toUpperCase() : text;
}

function ktox_format(fmt) {
    var args = Array.prototype.slice.call(arguments, 1);
    var out = "";
    var i = 0, nextArg = 0, n = fmt.length;
    while (i < n) {
        var c = fmt.charAt(i);
        if (c !== "%") {
            var j = fmt.indexOf("%", i);
            if (j < 0) j = n;
            out += fmt.substring(i, j);
            i = j;
            continue;
        }
        var m = /^%(\d+\$)?([-#+ 0,(]*)(\d+)?(\.\d+)?([a-zA-Z%])/.exec(fmt.substring(i));
        if (m === null) throw ktox_exception("IllegalArgumentException", "Unknown format specifier at " + i + " in '" + fmt + "'", _KTOX_RUNTIME_SUPERTYPES);
        i += m[0].length;
        var flags = m[2];
        var width = m[3] === undefined ? -1 : parseInt(m[3], 10);
        var precision = m[4] === undefined ? -1 : parseInt(m[4].substring(1), 10);
        var conv = m[5];
        if (conv === "%") { out += ktox_format_pad("%", flags, width); continue; }
        if (conv === "n") { out += "\n"; continue; }
        var index = m[1] === undefined ? nextArg++ : parseInt(m[1], 10) - 1;
        if (index >= args.length) throw ktox_exception("IllegalArgumentException", "Format specifier '" + m[0] + "'", _KTOX_RUNTIME_SUPERTYPES);
        out += ktox_format_one(args[index], flags, width, precision, conv, m[0]);
    }
    return out;
}

// Kotlin's three-way compare of two values: a declared compareTo through the object, else `<` / `>` - exactly -1, 0
// or 1. What sorted / max / min and the comparator factories order by (the emitter inlines the same for its own).
function ktox_compare(a, b) {
    if (a != null && typeof a.compareTo === "function") return a.compareTo(b);
    return a < b ? -1 : a > b ? 1 : 0;
}

// A SORTED set and a SORTED map - Kotlin's TreeSet and TreeMap, what sortedSetOf / toSortedSet and sortedMapOf /
// toSortedMap answer: a Set and a Map (so everything that reads one reads these) whose members stay in the order
// the comparer gives them on every later add or set, not only at their making. A member goes in front of the
// first one that compares above it: the ones behind are taken out and put back after it, since a Set and a Map
// order by insertion alone. The super constructors add nothing (they are given no members), so the comparer is
// in place before the first add.
class ktox_SortedSet extends Set {
    constructor(cmp, items) {
        super();
        this.__ktox_cmp = cmp || ktox_compare;
        if (items !== undefined) for (const v of items) this.add(v);
    }
    // The member the comparer cannot tell from `v`, or undefined: a TreeSet holds one of those and answers `has`
    // for any of them (`sortedSetOf(compareBy { it.length }, "a", "b")` has one element, and holds "z").
    __ktox_held(v) {
        if (this.__ktox_cmp === undefined) return super.has(v) ? v : undefined;
        for (const e of this) if (this.__ktox_cmp(e, v) === 0) return e;
        return undefined;
    }
    has(v) { return this.__ktox_held(v) !== undefined; }
    delete(v) {
        const held = this.__ktox_held(v);
        return held !== undefined && super.delete(held);
    }
    add(v) {
        if (this.has(v)) return this;
        const after = [];
        for (const e of this) if (this.__ktox_cmp(e, v) > 0) after.push(e);
        for (const e of after) super.delete(e);
        super.add(v);
        for (const e of after) super.add(e);
        return this;
    }
}

class ktox_SortedMap extends Map {
    constructor(cmp, entries) {
        super();
        this.__ktox_cmp = cmp || ktox_compare;
        if (entries !== undefined) for (const [k, v] of entries) this.set(k, v);
    }
    // The key the comparer cannot tell from `k`, or undefined: a TreeMap holds one key of those, and reads, writes and
    // removes through it (`put("cd", 2)` beside "ab" under compareBy { it.length } keeps the key "ab", valued 2).
    __ktox_held(k) {
        if (super.has(k)) return k;
        for (const key of super.keys()) if (this.__ktox_cmp(key, k) === 0) return key;
        return undefined;
    }
    has(k) { return this.__ktox_held(k) !== undefined; }
    get(k) {
        const held = this.__ktox_held(k);
        return held === undefined ? undefined : super.get(held);
    }
    delete(k) {
        const held = this.__ktox_held(k);
        return held !== undefined && super.delete(held);
    }
    set(k, v) {
        const held = this.__ktox_held(k);
        if (held !== undefined) return super.set(held, v);
        const after = [];
        for (const [key, value] of this) if (this.__ktox_cmp(key, k) > 0) after.push([key, value]);
        for (const [key] of after) super.delete(key);
        super.set(k, v);
        for (const [key, value] of after) super.set(key, value);
        return this;
    }
}

// TreeMap(sortedMap) / TreeSet(sortedSet): a copy ordered by the SOURCE's own comparer, as Java's constructors taking
// a sorted source are.
function ktox_sortedCopy(type, source) {
    return new type(source.__ktox_cmp, source);
}

// `v in lo..hi` over Comparables that are not numbers (a class with compareTo, a String): ClosedRange.contains.
function ktox_inRange(lo, v, hi) {
    return ktox_compare(lo, v) <= 0 && ktox_compare(v, hi) <= 0;
}

// StringBuilder: Kotlin's, with its members under their Kotlin names; `length` reads the text's. `buildString { }`
// lowers to one (core).
class ktox_StringBuilder {
    constructor(initial) { this._text = (initial === undefined || typeof initial === "number") ? "" : ktox_toString(initial); }
    get length() { return this._text.length; }
    append(value) { this._text += ktox_toString(value); return this; }
    appendLine(value) { if (value !== undefined) this.append(value); this._text += "\n"; return this; }
    toString() { return this._text; }
    clear() { this._text = ""; return this; }
    insert(index, value) { this._text = this._text.slice(0, index) + ktox_toString(value) + this._text.slice(index); return this; }
    reverse() { this._text = Array.from(this._text).reverse().join(""); return this; }
    deleteAt(index) { this._text = this._text.slice(0, index) + this._text.slice(index + 1); return this; }
    get(index) { return this._text[index]; }
    // setLength: Kotlin's - truncates, or pads with the NUL character.
    setLength(n) { this._text = n <= this._text.length ? this._text.slice(0, n) : this._text + "\0".repeat(n - this._text.length); }
    indexOf(s, startIndex) { return this._text.indexOf(s, startIndex === undefined ? 0 : Math.max(0, startIndex)); }
    lastIndexOf(s, startIndex) { return startIndex === undefined ? this._text.lastIndexOf(s) : (startIndex < 0 ? -1 : this._text.lastIndexOf(s, startIndex)); }
    substring(startIndex, endIndex) { return ktox_substring(this._text, startIndex, endIndex); }
    // subSequence: the characters from startIndex up to (not including) endIndex, as a string.
    subSequence(startIndex, endIndex) { return ktox_substring(this._text, startIndex, endIndex); }
    set(index, c) { this._text = this._text.slice(0, index) + c + this._text.slice(index + 1); }
    setCharAt(index, c) { this.set(index, c); }
    deleteRange(startIndex, endIndex) { this._text = this._text.slice(0, startIndex) + this._text.slice(endIndex); return this; }
}

// hashCode: Kotlin's (Java's) hash of a value. An Int is itself; a Boolean 1231/1237; a Char (a one-character
// string here) its code, which is also the String polynomial of it; a String Java's 31-polynomial over its UTF-16
// units; a Long the xor of its two halves; a Double the xor of the halves of its IEEE bits; a List the 31-polynomial
// from 1; a Set the sum of its members; a Map the sum of key xor value; a Pair/Triple/data class Kotlin's generated
// one; null 0. A whole-number Double is an Int here: one number type (documented). A plain object hashes by an
// identity id.
const ktox_identity_ids = new WeakMap();
let ktox_next_identity = 0;
function ktox_hashCode(v) {
    if (v === null || v === undefined) return 0;
    if (typeof v === "boolean") return v ? 1231 : 1237;
    if (typeof v === "number") {
        if (Number.isInteger(v)) {
            if (v >= -2147483648 && v <= 2147483647) return v | 0;
            const hi = Math.floor(v / 4294967296);
            const lo = v - hi * 4294967296;
            return (lo ^ hi) | 0;
        }
        if (v !== v) return 2146959360;
        const view = new DataView(new ArrayBuffer(8));
        view.setFloat64(0, v);
        return (view.getInt32(0) ^ view.getInt32(4)) | 0;
    }
    if (typeof v === "string") {
        let h = 0;
        for (let i = 0; i < v.length; i++) h = (Math.imul(h, 31) + v.charCodeAt(i)) | 0;
        return h;
    }
    if (typeof v.hashCode === "function") return v.hashCode() | 0;
    if (Array.isArray(v)) {
        let h = 1;
        for (const e of v) h = (Math.imul(h, 31) + ktox_hashCode(e)) | 0;
        return h;
    }
    if (v instanceof Set) {
        let h = 0;
        for (const e of v) h = (h + ktox_hashCode(e)) | 0;
        return h;
    }
    if (v instanceof Map) {
        let h = 0;
        for (const [k, value] of v) h = (h + (ktox_hashCode(k) ^ ktox_hashCode(value))) | 0;
        return h;
    }
    if (typeof v === "object") {
        let id = ktox_identity_ids.get(v);
        if (id === undefined) { id = ++ktox_next_identity; ktox_identity_ids.set(v, id); }
        return id;
    }
    return 0;
}

// Kotlin's Regex over JS's RegExp, with Kotlin's surface: find / findAll / matchEntire / matches / containsMatchIn /
// replace / replaceFirst / split, a MatchResult with value, range, groupValues, groups (by number and by name) and
// next(). Options as flags: i (IGNORE_CASE), m (MULTILINE), s (DOT_MATCHES_ALL), L (LITERAL).
function ktox_regexReplacement(r) {
    // Kotlin's replacement syntax into RegExp's: `\$` a literal dollar, `\\` a backslash, `${name}` a named group.
    var out = "";
    for (var i = 0; i < r.length; i++) {
        var c = r[i];
        if (c === "\\" && i + 1 < r.length) {
            var n = r[i + 1];
            out += n === "$" ? "$$" : n;
            i++;
        } else if (c === "$" && r[i + 1] === "{") {
            var j = r.indexOf("}", i);
            out += "$<" + r.substring(i + 2, j) + ">";
            i = j;
        } else {
            out += c;
        }
    }
    return out;
}

class ktox_MatchGroup {
    constructor(value, range) { this.value = value; this.range = range; }
}

class ktox_MatchResult {
    constructor(regex, input, m) {
        this._regex = regex;
        this._input = input;
        this.value = m[0];
        this.range = ktox_rangeTo(m.index, m.index + m[0].length - 1);
        this.groupValues = [];
        this.groups = [];
        for (var i = 0; i < m.length; i++) {
            var g = m[i];
            this.groupValues.push(g === undefined ? "" : g);
            this.groups.push(g === undefined ? null : new ktox_MatchGroup(g, null));
        }
        if (m.groups) {
            for (var name in m.groups) {
                var v = m.groups[name];
                this.groups[name] = v === undefined ? null : new ktox_MatchGroup(v, null);
            }
        }
        this._end = m.index + m[0].length;
        this._emptyAdvance = m[0].length === 0 ? 1 : 0;
    }
    next() {
        var from = this._end + this._emptyAdvance;
        if (from > this._input.length) return null;
        return this._regex.find(this._input, from);
    }
}

class ktox_Regex {
    constructor(pattern, flags) {
        this.pattern = pattern;
        this.options = flags || "";
        var f = "";
        if (this.options.indexOf("i") >= 0) f += "i";
        if (this.options.indexOf("m") >= 0) f += "m";
        if (this.options.indexOf("s") >= 0) f += "s";
        var source = this.options.indexOf("L") >= 0 ? pattern.replace(/[.*+?^${}()|[\]\\]/g, "\\$&") : pattern;
        this._re = new RegExp(source, f);
        this._g = new RegExp(source, f + "g");
    }
    _fresh() { return new RegExp(this._g.source, this._g.flags); }
    find(input, startIndex) {
        startIndex = startIndex || 0;
        if (startIndex < 0 || startIndex > input.length) {
            throw ktox_exception("IndexOutOfBoundsException", "Start index out of bounds: " + startIndex + ", input length: " + input.length, { RuntimeException: true, Exception: true, Throwable: true });
        }
        var re = this._fresh();
        re.lastIndex = startIndex;
        var m = re.exec(input);
        return m === null ? null : new ktox_MatchResult(this, input, m);
    }
    findAll(input, startIndex) {
        var out = [];
        var m = this.find(input, startIndex || 0);
        while (m !== null) { out.push(m); m = m.next(); }
        return new KtoxNativeSequence(function () { return new ktox_WalkingIterator(out); });
    }
    matchEntire(input) {
        var re = new RegExp("^(?:" + this._re.source + ")$", this._re.flags);
        var m = re.exec(input);
        return m === null ? null : new ktox_MatchResult(this, input, m);
    }
    matches(input) { return this.matchEntire(input) !== null; }
    containsMatchIn(input) { return this._re.test(input); }
    replace(input, replacement) {
        if (typeof replacement === "function") {
            var self = this;
            var out = "";
            var last = 0;
            var m = this.find(input, 0);
            while (m !== null) {
                out += input.substring(last, m.range.length === 0 ? m._end : m.range[0]) + String(replacement(m));
                last = m._end;
                m = m.next();
            }
            return out + input.substring(last);
        }
        return input.replace(this._g, ktox_regexReplacement(replacement));
    }
    replaceFirst(input, replacement) {
        if (typeof replacement === "function") {
            var m = this.find(input, 0);
            if (m === null) return input;
            var start = m._end - m.value.length;
            return input.substring(0, start) + String(replacement(m)) + input.substring(m._end);
        }
        return input.replace(this._re, ktox_regexReplacement(replacement));
    }
    split(input, limit) {
        limit = limit || 0;
        var out = [];
        var last = 0;
        var m = this.find(input, 0);
        while (m !== null) {
            if (m.value.length > 0) {
                if (limit > 0 && out.length === limit - 1) break;
                out.push(input.substring(last, m._end - m.value.length));
                last = m._end;
            }
            m = m.next();
        }
        out.push(input.substring(last));
        return out;
    }
    toString() { return this.pattern; }
}

// The publishing block stands LAST: a class is in its temporal dead zone until its declaration runs, where a
// function is hoisted, so a block before `class ktox_StringBuilder` threw at load.
if (typeof globalThis !== "undefined") {
    globalThis.ktox_sam = ktox_sam;
    globalThis.ktox_DeepElements = ktox_DeepElements;
    globalThis.ktox_OwnEquality = ktox_OwnEquality;
    globalThis.ktox_identityEqual = ktox_identityEqual;
    globalThis.ktox_isNullOrEmpty = ktox_isNullOrEmpty;
    globalThis.ktox_isNullOrBlank = ktox_isNullOrBlank;
    globalThis.ktox_DeepUnorderedElements = ktox_DeepUnorderedElements;
    globalThis.ktox_destructure = ktox_destructure;
    globalThis.ktox_samFn = ktox_samFn;
    globalThis.ktox_findAnyOf = ktox_findAnyOf;
    globalThis.ktox_hashCode = ktox_hashCode;
    globalThis.ktox_cast = ktox_cast;
    globalThis.ktox_Iterator = ktox_Iterator;
    globalThis.ktox_compare = ktox_compare;
    globalThis.ktox_inRange = ktox_inRange;
    globalThis.ktox_iterator = ktox_iterator;
    globalThis.ktox_WalkingIterator = ktox_WalkingIterator;
    globalThis.ktox_isStandard = ktox_isStandard;
    globalThis.ktox_Object = ktox_Object;
    globalThis.ktox_nativeClass = ktox_nativeClass;
    globalThis.ktox_isNative = ktox_isNative;
    globalThis.ktox_asNative = ktox_asNative;
    globalThis.ktox_setIterator = ktox_setIterator;
    globalThis.ktox_mapIterator = ktox_mapIterator;
    globalThis.ktox_lateinit = ktox_lateinit;
    globalThis.ktox_Result = ktox_Result;
    globalThis.ktox_runCatching = ktox_runCatching;
    globalThis.ktox_split = ktox_split;
    globalThis.ktox_format = ktox_format;
    globalThis.ktox_format_pad = ktox_format_pad;
    globalThis.ktox_format_group = ktox_format_group;
    globalThis.ktox_format_number = ktox_format_number;
    globalThis.ktox_format_digits = ktox_format_digits;
    globalThis.ktox_format_keep = ktox_format_keep;
    globalThis.ktox_format_fixed = ktox_format_fixed;
    globalThis.ktox_format_exp = ktox_format_exp;
    globalThis.ktox_format_mismatch = ktox_format_mismatch;
    globalThis.ktox_format_one = ktox_format_one;
    globalThis.ktox_replace = ktox_replace;
    globalThis.ktox_groupingBy = ktox_groupingBy;
    globalThis.ktox_grouping_aggregateTo = ktox_grouping_aggregateTo;
    globalThis.ktox_grouping_aggregate = ktox_grouping_aggregate;
    globalThis.ktox_grouping_foldTo = ktox_grouping_foldTo;
    globalThis.ktox_grouping_fold = ktox_grouping_fold;
    globalThis.ktox_grouping_foldBySelectorTo = ktox_grouping_foldBySelectorTo;
    globalThis.ktox_grouping_foldBySelector = ktox_grouping_foldBySelector;
    globalThis.ktox_grouping_reduceTo = ktox_grouping_reduceTo;
    globalThis.ktox_grouping_reduce = ktox_grouping_reduce;
    globalThis.ktox_grouping_eachCountTo = ktox_grouping_eachCountTo;
    globalThis.ktox_grouping_eachCount = ktox_grouping_eachCount;
    globalThis.ktox_rangeTo = ktox_rangeTo;
    globalThis.ktox_charRange = ktox_charRange;
    globalThis.ktox_toInt32 = ktox_toInt32;
    globalThis.ktox_toInt64 = ktox_toInt64;
    globalThis.ktox_intToString = ktox_intToString;
    globalThis.ktox_Pair = ktox_Pair;
    globalThis.ktox_IndexedValue = ktox_IndexedValue;
    globalThis.ktox_SortedSet = ktox_SortedSet;
    globalThis.ktox_SortedMap = ktox_SortedMap;
    globalThis.ktox_random = ktox_random;
    globalThis.ktox_randomOrNull = ktox_randomOrNull;
    globalThis.ktox_shuffle = ktox_shuffle;
    globalThis.ktox_randomLong = ktox_randomLong;
    globalThis.ktox_randomBits = ktox_randomBits;
    globalThis.ktox_randomBytes = ktox_randomBytes;
    globalThis.ktox_randomRangeError = ktox_randomRangeError;
    globalThis.ktox_SeededRandom = ktox_SeededRandom;
    globalThis.ktox_defaultRandom = ktox_defaultRandom;
    globalThis.ktox_shuffled = ktox_shuffled;
    globalThis.ktox_Triple = ktox_Triple;
    globalThis.ktox_substring = ktox_substring;
    globalThis.ktox_divisionByZero = ktox_divisionByZero;
    globalThis.ktox_idiv = ktox_idiv;
    globalThis.ktox_irem = ktox_irem;
    globalThis.ktox_markRange = ktox_markRange;
    globalThis.ktox_rangeText = ktox_rangeText;
    globalThis.ktox_rangeFirst = ktox_rangeFirst;
    globalThis.ktox_rangeLast = ktox_rangeLast;
    globalThis.ktox_rangeStepOf = ktox_rangeStepOf;
    globalThis.ktox_indices = ktox_indices;
    globalThis.ktox_isKind = ktox_isKind;
    globalThis.ktox_isChar = ktox_isChar;
    globalThis.ktox_isOfType = ktox_isOfType;
    globalThis.ktox_enum_selves = ktox_enum_selves;
    globalThis.ktox_enum_self = ktox_enum_self;
    globalThis.ktox_long_words = ktox_long_words;
    globalThis.ktox_long_join = ktox_long_join;
    globalThis.ktox_long_and = ktox_long_and;
    globalThis.ktox_long_or = ktox_long_or;
    globalThis.ktox_long_xor = ktox_long_xor;
    globalThis.ktox_long_shl = ktox_long_shl;
    globalThis.ktox_long_shr = ktox_long_shr;
    globalThis.ktox_long_ushr = ktox_long_ushr;
    globalThis.ktox_isListValue = ktox_isListValue;
    globalThis.ktox_ldiv = ktox_ldiv;
    globalThis.ktox_roundToInt32 = ktox_roundToInt32;
    globalThis.ktox_roundToInt64 = ktox_roundToInt64;
    globalThis.ktox_round = ktox_round;
    globalThis.ktox_nextUp = ktox_nextUp;
    globalThis.ktox_nextDown = ktox_nextDown;
    globalThis.ktox_nextTowards = ktox_nextTowards;
    globalThis.ktox_ulp = ktox_ulp;
    globalThis.ktox_withSign = ktox_withSign;
    globalThis.ktox_IEEErem = ktox_IEEErem;
    globalThis.ktox_log = ktox_log;
    globalThis.ktox_rangeUntil = ktox_rangeUntil;
    globalThis.ktox_rangeDownTo = ktox_rangeDownTo;
    globalThis.ktox_rangeStep = ktox_rangeStep;
    globalThis.ktox_removeFirst = ktox_removeFirst;
    globalThis.ktox_removeFirstOrNull = ktox_removeFirstOrNull;
    globalThis.ktox_removeLast = ktox_removeLast;
    globalThis.ktox_removeLastOrNull = ktox_removeLastOrNull;
    globalThis.ktox_getValue = ktox_getValue;
    globalThis.ktox_subList = ktox_subList;
    globalThis.ktox_copyOfRange = ktox_copyOfRange;
    globalThis.ktox_copyOf = ktox_copyOf;
    globalThis.ktox_sizedList = ktox_sizedList;
    globalThis.ktox_exception = ktox_exception;
    globalThis.ktox_exception_matches = ktox_exception_matches;
    globalThis.ktox_kotlinIterator = ktox_kotlinIterator;
    globalThis.ktox_isException = ktox_isException;
    globalThis.ktox_parseDouble = ktox_parseDouble;
    globalThis.ktox_toDouble = ktox_toDouble;
    globalThis.ktox_toFloat = ktox_toFloat;
    globalThis.ktox_toDoubleOrNull = ktox_toDoubleOrNull;
    globalThis.ktox_toFloatOrNull = ktox_toFloatOrNull;
    globalThis.ktox_trimJvm = ktox_trimJvm;
    globalThis.ktox_deepEquals = ktox_deepEquals;
    globalThis.ktox_anyEquals = ktox_anyEquals;
    globalThis.ktox_deepEqualsUnordered = ktox_deepEqualsUnordered;
    globalThis.ktox_hasBy = ktox_hasBy;
    globalThis.ktox_asList = ktox_asList;
    globalThis.ktox_coll_add = ktox_coll_add;
    globalThis.ktox_coll_addAll = ktox_coll_addAll;
    globalThis.ktox_coll_remove = ktox_coll_remove;
    globalThis.ktox_coll_removeAll = ktox_coll_removeAll;
    globalThis.ktox_coll_retainAll = ktox_coll_retainAll;
    globalThis.ktox_coll_clear = ktox_coll_clear;
    globalThis.ktox_coll_removeWhere = ktox_coll_removeWhere;
    globalThis.ktox_coll_holds = ktox_coll_holds;
    globalThis.ktox_indexOfBy = ktox_indexOfBy;
    globalThis.ktox_entryBy = ktox_entryBy;
    globalThis.ktox_dedupeBy = ktox_dedupeBy;
    globalThis.ktox_entriesDedupeBy = ktox_entriesDedupeBy;
    globalThis.ktox_fround = ktox_fround;
    globalThis.ktox_floating_string = ktox_floating_string;
    globalThis.ktox_tostring_double = ktox_tostring_double;
    globalThis.ktox_tostring_float = ktox_tostring_float;
    globalThis.ktox_toString = ktox_toString;
    globalThis.ktox_tupleToString = ktox_tupleToString;
    globalThis.ktox_StringBuilder = ktox_StringBuilder;
    globalThis.ktox_regexReplacement = ktox_regexReplacement;
    globalThis.ktox_MatchGroup = ktox_MatchGroup;
    globalThis.ktox_MatchResult = ktox_MatchResult;
    globalThis.ktox_Regex = ktox_Regex;
    globalThis.ktox_Unit = ktox_Unit;
    globalThis.ktox_unit = ktox_unit;
    globalThis.ktox_sortedCopy = ktox_sortedCopy;
    globalThis.ktox_addEach = ktox_addEach;
    globalThis.ktox_ListIterator = ktox_ListIterator;
    globalThis.ktox_listIterator = ktox_listIterator;
    globalThis.ktox_sequenceBuilder = ktox_sequenceBuilder;
    globalThis.ktox_iteratorBuilder = ktox_iteratorBuilder;
    globalThis.ktox_yieldable = ktox_yieldable;
}
