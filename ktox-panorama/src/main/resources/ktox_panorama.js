// ktox_panorama.js — Panorama UI panel binding helpers for ktox-panorama.
//
// Provides null-safe helpers for binding Panorama panel children at runtime, built on the
// native Panorama panel API (FindChildTraverse / FindChildrenWithClassTraverse / GetChild) —
// the same primitives Dota's own UI and community addons (e.g. pocket) use. We deliberately do
// NOT use panel.Children(): although it is declared in the type defs, it is not reliably a
// function at runtime in Panorama.
//
// Usage:
//   var label  = ktoxFindChild(parent, "Label", "HeroName");
//   var items  = ktoxFindChildren(parent, "Panel", null, "ability-slot");
//   ktoxGraftClass(MyPanelClass, panel);

/**
 * Find a single child panel matching the given filters, using native Panorama lookups.
 *
 *  - id present  → parent.FindChildTraverse(id) (ids are unique; tag/cls/index ignored).
 *  - cls present → parent.FindChildrenWithClassTraverse(firstClass), optionally filtered by
 *                  paneltype === tag, then the [index]-th match.
 *  - otherwise   → the (tagIndex ?? index)-th direct/descendant child whose paneltype === tag,
 *                  walked via GetChildCount()/GetChild().
 *
 * Returns null when parent is null/undefined or nothing matches, so callers can chain safely.
 *
 * @param {Panel|null|undefined} parent
 * @param {string} tag                 Required panel type (e.g. "Label", "Panel", "Image").
 * @param {string|null} [id]           Panel id (exact, unique) — fastest, preferred.
 * @param {string|null} [cls]          CSS class (first token used for the native class lookup).
 * @param {number} [index=0]           Zero-based index into the class/tag match set.
 * @param {number} [tagIndex]          Fallback index into the tag-only set.
 * @returns {Panel|null}
 */
function ktoxFindChild(parent, tag, id, cls, index, tagIndex) {
    if (parent == null) return null;
    if (index === undefined) index = 0;

    if (id != null) {
        var byId = parent.FindChildTraverse(id);
        if (byId != null) return byId;
    }

    if (cls != null) {
        var firstClass = cls.indexOf(' ') === -1 ? cls : cls.split(' ')[0];
        var byClass = parent.FindChildrenWithClassTraverse(firstClass);
        if (byClass != null && byClass.length > 0) {
            if (tag != null) {
                var tagged = [];
                for (var i = 0; i < byClass.length; i++) {
                    if (byClass[i].paneltype === tag) tagged.push(byClass[i]);
                }
                if (tagged.length > index) return tagged[index];
            }
            if (byClass.length > index) return byClass[index];
        }
    }

    // Tag-only fallback (e.g. a bound Label with no id/class): nth child of this type.
    var wanted = tagIndex !== undefined ? tagIndex : index;
    var count = parent.GetChildCount();
    var seen = 0;
    for (var j = 0; j < count; j++) {
        var c = parent.GetChild(j);
        if (c != null && c.paneltype === tag) {
            if (seen === wanted) return c;
            seen++;
        }
    }
    return null;
}

/**
 * Find all child panels matching the given filters, using native Panorama lookups.
 *
 *  - id present  → [parent.FindChildTraverse(id)] (or [] when not found).
 *  - cls present → parent.FindChildrenWithClassTraverse(firstClass), optionally filtered by tag.
 *  - otherwise   → every child whose paneltype === tag, via GetChildCount()/GetChild().
 *
 * Always returns an array (never null).
 *
 * @param {Panel|null|undefined} parent
 * @param {string} tag
 * @param {string|null} [id]
 * @param {string|null} [cls]
 * @returns {Panel[]}
 */
function ktoxFindChildren(parent, tag, id, cls) {
    if (parent == null) return [];

    if (id != null) {
        var byId = parent.FindChildTraverse(id);
        return byId != null ? [byId] : [];
    }

    if (cls != null) {
        var firstClass = cls.indexOf(' ') === -1 ? cls : cls.split(' ')[0];
        var byClass = parent.FindChildrenWithClassTraverse(firstClass);
        if (byClass == null) return [];
        if (tag == null) return byClass;
        var tagged = [];
        for (var i = 0; i < byClass.length; i++) {
            if (byClass[i].paneltype === tag) tagged.push(byClass[i]);
        }
        return tagged;
    }

    var result = [];
    var count = parent.GetChildCount();
    for (var j = 0; j < count; j++) {
        var c = parent.GetChild(j);
        if (c != null && c.paneltype === tag) result.push(c);
    }
    return result;
}

/**
 * Graft a class's methods onto a Panorama panel.
 *
 * Copies the class's prototype methods (and accessors) onto the panel as own properties, so the
 * panel gains __panoramaInit__ / onLoad / onActivate etc. while keeping its NATIVE prototype
 * untouched — native Panorama panels expose their API (FindChildTraverse, GetChild, …) on a
 * built-in prototype that breaks if re-parented, so we must not call setPrototypeOf on the panel.
 *
 * @param {Function} clazz  The class to graft.
 * @param {Panel}    panel  The panel to graft onto.
 */
function ktoxGraftClass(clazz, panel) {
    // The names the panel owned BEFORE the graft. Only these can be a real collision: anything the
    // walk itself puts there is the view's own.
    var owned = {};
    var pre = Object.getOwnPropertyNames(panel);
    for (var j = 0; j < pre.length; j++) owned[pre[j]] = true;

    var taken = {};
    var p = clazz.prototype;
    while (p && p !== Object.prototype) {
        var names = Object.getOwnPropertyNames(p);
        for (var i = 0; i < names.length; i++) {
            var name = names[i];
            if (name === "constructor") continue;
            // Already answered by a MORE DERIVED prototype in this same chain: that is an override,
            // which is what overriding means, not a clash.
            if (taken[name]) continue;
            taken[name] = true;
            // The panel already OWNS this name, so the view's member does not reach it: every call
            // to it lands on panorama's own, or on nothing. Silent, and indistinguishable from a
            // method that simply does not work — so name the collision.
            //
            // A RE-BOOTSTRAP of the same class is not a collision: the name it finds is the member
            // it grafted last time, and saying so once per panel per load is noise that buries the
            // real ones.
            if (owned[name]) {
                if (ktoxSameMember(panel, p, name)) continue;
                $.Msg(
                    "[ktox] " + (clazz.name || "view") + "." + name +
                        " collides with a member the panel already owns; the view's own is unreachable — rename it",
                );
                continue;
            }
            Object.defineProperty(panel, name, Object.getOwnPropertyDescriptor(p, name));
        }
        p = Object.getPrototypeOf(p);
    }
}

/**
 * Whether the panel's `name` IS the prototype's — compared as descriptors, because reading an
 * accessor to compare it would run the view's getter against the wrong `this`.
 *
 * @param {Panel}  panel  The grafted-onto panel.
 * @param {Object} p      The prototype being grafted.
 * @param {string} name   The member name.
 * @returns {boolean}
 */
function ktoxSameMember(panel, p, name) {
    var a = Object.getOwnPropertyDescriptor(panel, name);
    var b = Object.getOwnPropertyDescriptor(p, name);
    if (!a || !b) return false;
    if (a.get || a.set || b.get || b.set) return a.get === b.get && a.set === b.set;
    return a.value === b.value;
}

// ─── Kotlin range constructors ─────────────────────────────────────────────────────────────
// The JS backend lowers `a..b`, `a until b` / `a..<b`, and `a downTo b` to these calls, so they
// must be defined wherever emitted code runs — this lib is included first in every layout.
// Ranges materialise as plain arrays: every consumer the transpiler emits (for-of, .includes,
// .forEach) operates on arrays, matching the Lua backend's table-based ranges.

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

// ─── Singleton @PanoramaView object proxy ──────────────────────────────────────────────────
// A `@PanoramaView object` emits a hidden impl class `<Name>__cls` (the full class pipeline —
// bootstrap grafts onto the panel, `this` IS the panel in every method) plus
// `const <Name> = ktoxViewObjectProxy(...)`: the object global is this lazy forwarding proxy.
// The panel binds on first touch — a method call or property access resolves `defaultId` via
// FindChildTraverse from the context root (one panel per JS context: the singleton contract),
// an inline `onload="<Name>.bootstrap('<id>')"` binds a placed view eagerly, and Kotlin's
// `bindTo(panel)` (emitted as `.bootstrap(panel)`) binds an out-of-context panel explicitly —
// e.g. a script context whose context root does not CONTAIN the panel it borrows.
function ktoxViewObjectProxy(cls, defaultId, methodNames, propNames) {
    var proxy = {
        __ktoxPanelCache: null,
        __ktoxPanelId: defaultId,
        bootstrap: function(panelOrId) {
            var panel = panelOrId;
            if (typeof panelOrId === "string") {
                var ctx = $.GetContextPanel();
                panel = ctx != null ? ctx.FindChildTraverse(panelOrId) : null;
            }
            if (panel == null) return null;
            if (proxy.__ktoxPanelCache !== panel) {
                proxy.__ktoxPanelCache = panel;
                cls.bootstrap(panel);
            }
            return panel;
        },
        __resolvePanel: function() {
            if (proxy.__ktoxPanelCache == null) {
                var root = $.GetContextPanel();
                var found = root != null ? root.FindChildTraverse(proxy.__ktoxPanelId) : null;
                if (found != null) {
                    proxy.bootstrap(found);
                } else {
                    // Loud, not a silent no-op: a member touch on an unbound view object means the
                    // call does NOTHING — say so once per touch so the misuse is findable in the log.
                    $.Msg("[ktox] view object '" + proxy.__ktoxPanelId + "' touched but no panel with that id exists in this context — place the view in this document or bindTo(panel) first");
                }
            }
            return proxy.__ktoxPanelCache;
        },
    };
    methodNames.forEach(function(m) {
        proxy[m] = function() {
            var p = proxy.__resolvePanel();
            return p == null ? undefined : p[m].apply(p, arguments);
        };
    });
    propNames.forEach(function(pr) {
        Object.defineProperty(proxy, pr, {
            get: function() {
                var p = proxy.__resolvePanel();
                return p == null ? undefined : p[pr];
            },
            set: function(v) {
                var p = proxy.__resolvePanel();
                if (p != null) p[pr] = v;
            },
        });
    });
    return proxy;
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

function ktox_wireBool(v) {
    return !(v == null || v == false || v == 0 || v == "");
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
