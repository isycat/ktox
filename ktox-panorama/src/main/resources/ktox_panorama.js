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
    var p = clazz.prototype;
    while (p && p !== Object.prototype) {
        var names = Object.getOwnPropertyNames(p);
        for (var i = 0; i < names.length; i++) {
            var name = names[i];
            if (name === "constructor") continue;
            if (Object.prototype.hasOwnProperty.call(panel, name)) continue;
            Object.defineProperty(panel, name, Object.getOwnPropertyDescriptor(p, name));
        }
        p = Object.getPrototypeOf(p);
    }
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
