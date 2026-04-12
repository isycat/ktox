// ktox_panorama.js — Panorama UI panel binding helpers for ktox-panorama.
//
// Provides null-safe, idiomatic helpers for binding Panorama panel children at
// runtime.  These helpers are deployed alongside transpiled code in all build
// modes (static, live dev, and ktox-dota).
//
// Usage:
//   var label  = ktoxFindChild(parent, "Label", "HeroName");
//   var items  = ktoxFindChildren(parent, "Panel", null, "ability-slot");
//   ktoxGraftClass(MyPanelClass, panel);

/**
 * Find a single child panel matching the given filters.
 *
 * Returns null when parent is null/undefined so callers can safely chain calls
 * without extra null guards.
 *
 * @param {Panel|null|undefined} parent  The parent panel to search.
 * @param {string} tag                   Required panel type (e.g. "Label", "Panel", "Image").
 * @param {string|null} [id]             Optional panel id to match (exact equality).
 * @param {string|null} [cls]            Optional CSS class to match via BHasClass.
 * @param {number} [index=0]             Zero-based index into the filtered results.
 * @returns {Panel|null}                 Matching child at the given index, or null.
 */
function ktoxFindChild(parent, tag, id, cls, index) {
    if (parent == null) return null;
    if (index === undefined) index = 0;
    var children = parent.Children();
    var n = 0;
    for (var i = 0; i < children.length; i++) {
        var c = children[i];
        if (c.paneltype !== tag) continue;
        if (id != null && c.id !== id) continue;
        if (cls != null && !(c.BHasClass && c.BHasClass(cls))) continue;
        if (n === index) return c;
        n++;
    }
    return null;
}

/**
 * Find all child panels matching the given filters.
 *
 * Returns null (not []) when parent is null/undefined — null signals
 * "parent not found" and is distinct from "no matching children" ([]).
 *
 * @param {Panel|null|undefined} parent  The parent panel to search.
 * @param {string} tag                   Required panel type (e.g. "Label", "Panel", "Image").
 * @param {string|null} [id]             Optional panel id to match (exact equality).
 * @param {string|null} [cls]            Optional CSS class to match via BHasClass.
 * @returns {Panel[]|null}               Filtered array of children, or null if parent is null.
 */
function ktoxFindChildren(parent, tag, id, cls) {
    if (parent == null) return null;
    var children = parent.Children();
    var result = [];
    for (var i = 0; i < children.length; i++) {
        var c = children[i];
        if (c.paneltype !== tag) continue;
        if (id != null && c.id !== id) continue;
        if (cls != null && !(c.BHasClass && c.BHasClass(cls))) continue;
        result.push(c);
    }
    return result;
}

/**
 * Graft a class onto a Panorama panel's prototype chain.
 *
 * Walks to the deepest prototype of clazz.prototype (stopping before
 * Object.prototype or the panel's own proto) and sets it to
 * Object.getPrototypeOf(panel), so the class hierarchy gains access to
 * the panel's native Panorama API.
 *
 * Replaces the inline IIFE pattern emitted by older transpiler output:
 *   (function(clazz, oldProto) { ... })(MyClass, Object.getPrototypeOf(panel));
 *
 * @param {Function} clazz  The class to graft.
 * @param {Panel}    panel  The panel whose prototype chain to graft onto.
 */
function ktoxGraftClass(clazz, panel) {
    var oldProto = Object.getPrototypeOf(panel);
    var p = clazz.prototype;
    while (true) {
        var next = Object.getPrototypeOf(p);
        if (!next || next === Object.prototype || next === oldProto) break;
        p = next;
    }
    if (Object.getPrototypeOf(p) !== oldProto) Object.setPrototypeOf(p, oldProto);
}
