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
 * Filters are applied as a cascade: tag is always required, then id and cls
 * are applied in order only when the current candidate set still has more than
 * one match.  This means a reliable tag+id pair will win without ever needing
 * the class, while cls acts as a tie-breaker for panels whose classes may be
 * dynamically added or removed.  If a filter step would eliminate all
 * remaining candidates it is skipped to preserve resilience.
 *
 * Returns null when parent is null/undefined so callers can safely chain calls
 * without extra null guards.
 *
 * @param {Panel|null|undefined} parent  The parent panel to search.
 * @param {string} tag                   Required panel type (e.g. "Label", "Panel", "Image").
 * @param {string|null} [id]             Optional panel id for disambiguation (exact match).
 * @param {string|null} [cls]            Optional CSS class for disambiguation (BHasClass partial match).
 * @param {number} [index=0]             Zero-based index into the final candidate set.
 * @returns {Panel|null}                 Matching child at the given index, or null.
 */
function ktoxFindChild(parent, tag, id, cls, index) {
    if (parent == null) return null;
    if (index === undefined) index = 0;
    var children = parent.Children();
    var candidates = [];
    for (var i = 0; i < children.length; i++) {
        if (children[i].paneltype === tag) candidates.push(children[i]);
    }
    if (candidates.length > 1 && id != null) {
        var byId = [];
        for (var i = 0; i < candidates.length; i++) {
            if (candidates[i].id === id) byId.push(candidates[i]);
        }
        if (byId.length > 0) candidates = byId;
    }
    if (candidates.length > 1 && cls != null) {
        var byCls = [];
        for (var i = 0; i < candidates.length; i++) {
            var c = candidates[i];
            if (c.BHasClass && c.BHasClass(cls)) byCls.push(c);
        }
        if (byCls.length > 0) candidates = byCls;
    }
    return candidates.length > index ? candidates[index] : null;
}

/**
 * Find all child panels matching the given filters.
 *
 * Filters are applied as a cascade: tag is always required, then id and cls
 * are applied in order only when the current candidate set still has more than
 * one match.  If a filter step would eliminate all remaining candidates it is
 * skipped to preserve resilience (cls in particular may be absent due to
 * dynamic class changes).
 *
 * Returns null (not []) when parent is null/undefined — null signals
 * "parent not found" and is distinct from "no matching children" ([]).
 *
 * @param {Panel|null|undefined} parent  The parent panel to search.
 * @param {string} tag                   Required panel type (e.g. "Label", "Panel", "Image").
 * @param {string|null} [id]             Optional panel id for disambiguation (exact match).
 * @param {string|null} [cls]            Optional CSS class for disambiguation (BHasClass partial match).
 * @returns {Panel[]|null}               Filtered array of children, or null if parent is null.
 */
function ktoxFindChildren(parent, tag, id, cls) {
    if (parent == null) return null;
    var children = parent.Children();
    var candidates = [];
    for (var i = 0; i < children.length; i++) {
        if (children[i].paneltype === tag) candidates.push(children[i]);
    }
    if (candidates.length > 1 && id != null) {
        var byId = [];
        for (var i = 0; i < candidates.length; i++) {
            if (candidates[i].id === id) byId.push(candidates[i]);
        }
        if (byId.length > 0) candidates = byId;
    }
    if (candidates.length > 1 && cls != null) {
        var byCls = [];
        for (var i = 0; i < candidates.length; i++) {
            var c = candidates[i];
            if (c.BHasClass && c.BHasClass(cls)) byCls.push(c);
        }
        if (byCls.length > 0) candidates = byCls;
    }
    return candidates;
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
