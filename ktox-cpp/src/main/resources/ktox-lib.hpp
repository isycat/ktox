#pragma once
// ktox-lib.hpp - ktox C++ runtime support library

#include <string>
#include <vector>
#include <unordered_map>
#include <unordered_set>
#include <optional>
#include <functional>
#include <stdexcept>
#include <algorithm>
#include <numeric>
#include <sstream>
#include <cstdint>
#include <tuple>
#include <iostream>

namespace ktox {

// Base type for Any
struct Any {
    virtual ~Any() = default;
    virtual std::string toString() const { return "Any"; }
};

// RAII scope guard for Kotlin finally blocks.
// Runs the cleanup function when the guard goes out of scope (normal exit or exception).
struct ScopeGuard {
    std::function<void()> cleanup;
    ScopeGuard(std::function<void()> fn) : cleanup(std::move(fn)) {}
    ~ScopeGuard() { if (cleanup) cleanup(); }
    ScopeGuard(const ScopeGuard&) = delete;
    ScopeGuard& operator=(const ScopeGuard&) = delete;
};

// Range support for Kotlin's .. operator
template<typename T>
struct Range {
    T start;
    T end_val;
    bool inclusive;

    Range(T s, T e, bool inc = true) : start(s), end_val(e), inclusive(inc) {}

    bool contains(T val) const {
        return val >= start && (inclusive ? val <= end_val : val < end_val);
    }

    struct Iterator {
        T current;
        T end_val;
        bool inclusive;
        bool operator!=(const Iterator& other) const { return current != other.current; }
        T operator*() const { return current; }
        Iterator& operator++() { ++current; return *this; }
    };
    Iterator begin() const { return {start, end_val, inclusive}; }
    Iterator end() const { return {inclusive ? static_cast<T>(end_val + 1) : end_val, end_val, inclusive}; }
};

template<typename T>
Range<T> range(T start, T end) { return Range<T>(start, end, true); }

template<typename T>
Range<T> range_until(T start, T end) { return Range<T>(start, end, false); }

// Safe optional access helpers
template<typename T, typename F>
auto safe_call(const std::optional<T>& opt, F func) -> std::optional<decltype(func(*opt))> {
    if (!opt.has_value()) return std::nullopt;
    return func(*opt);
}

template<typename T, typename F>
auto safe_get(const std::optional<T>& opt, F func) -> std::optional<decltype(func(*opt))> {
    if (!opt.has_value()) return std::nullopt;
    return func(*opt);
}

// Contains helper for collections
template<typename C, typename T>
bool contains(const C& container, const T& value) {
    return std::find(container.begin(), container.end(), value) != container.end();
}

template<typename K, typename V, typename T>
bool contains(const std::unordered_map<K,V>& map, const T& key) {
    return map.find(key) != map.end();
}

template<typename T>
bool contains(const Range<T>& r, T value) {
    return r.contains(value);
}

// Kotlin-style println
template<typename T>
void println(const T& value) {
    std::cout << value << '\n';
}

inline void println() {
    std::cout << '\n';
}

template<typename T>
void print(const T& value) {
    std::cout << value;
}

// toString helpers
template<typename T>
std::string toString(const T& value) {
    std::ostringstream oss;
    oss << value;
    return oss.str();
}

// Scope functions
template<typename T, typename F>
T& also(T& obj, F block) {
    block(obj);
    return obj;
}

template<typename T, typename F>
auto let(T& obj, F block) -> decltype(block(obj)) {
    return block(obj);
}

template<typename T, typename F>
std::optional<T> takeIf(T obj, F predicate) {
    if (predicate(obj)) return obj;
    return std::nullopt;
}

template<typename T, typename F>
std::optional<T> takeUnless(T obj, F predicate) {
    if (!predicate(obj)) return obj;
    return std::nullopt;
}

template<typename T, typename F>
T& apply(T& obj, F block) {
    block(obj);
    return obj;
}

// run scope function — executes a lambda and returns the result
template<typename F>
auto run(F block) -> decltype(block()) {
    return block();
}

// forEach helper — calls block(item) for each element
template<typename C, typename F>
void forEach(const C& container, F block) {
    for (const auto& item : container) block(item);
}

// map helper — returns a new vector with block applied to each element
template<typename C, typename F>
auto map(const C& container, F block) -> std::vector<decltype(block(*container.begin()))> {
    std::vector<decltype(block(*container.begin()))> result;
    result.reserve(container.size());
    for (const auto& item : container) result.push_back(block(item));
    return result;
}

// filter helper — returns a new vector with elements matching predicate
template<typename C, typename F>
C filter(const C& container, F predicate) {
    C result;
    std::copy_if(container.begin(), container.end(), std::back_inserter(result), predicate);
    return result;
}

// any_of / all_of / none_of wrappers
template<typename C, typename F>
bool any(const C& container, F predicate) {
    return std::any_of(container.begin(), container.end(), predicate);
}

template<typename C, typename F>
bool all(const C& container, F predicate) {
    return std::all_of(container.begin(), container.end(), predicate);
}

template<typename C, typename F>
bool none(const C& container, F predicate) {
    return std::none_of(container.begin(), container.end(), predicate);
}

// sorted / reversed copies
template<typename C>
C sorted(C container) {
    std::sort(container.begin(), container.end());
    return container;
}

// sortedWith: sort with a custom comparator (Kotlin's sortedWith equivalent)
template<typename C, typename F>
C sortedWith(C container, F comparator) {
    std::sort(container.begin(), container.end(), comparator);
    return container;
}

template<typename C>
C reversed(C container) {
    std::reverse(container.begin(), container.end());
    return container;
}

// reversed specialization for std::string (needed because std::string isn't sequence-copyable via template above)
inline std::string reversed(std::string s) {
    std::reverse(s.begin(), s.end());
    return s;
}

// joinToString
template<typename C>
std::string joinToString(const C& container, const std::string& separator = ", ") {
    std::ostringstream oss;
    bool first = true;
    for (const auto& item : container) {
        if (!first) oss << separator;
        oss << item;
        first = false;
    }
    return oss.str();
}

// String utilities
inline std::string to_upper(std::string s) {
    std::transform(s.begin(), s.end(), s.begin(), [](unsigned char c) { return std::toupper(c); });
    return s;
}

inline std::string to_lower(std::string s) {
    std::transform(s.begin(), s.end(), s.begin(), [](unsigned char c) { return std::tolower(c); });
    return s;
}

inline std::string trim(std::string s) {
    s.erase(s.begin(), std::find_if(s.begin(), s.end(), [](unsigned char c) { return !std::isspace(c); }));
    s.erase(std::find_if(s.rbegin(), s.rend(), [](unsigned char c) { return !std::isspace(c); }).base(), s.end());
    return s;
}

inline std::string ltrim(std::string s) {
    s.erase(s.begin(), std::find_if(s.begin(), s.end(), [](unsigned char c) { return !std::isspace(c); }));
    return s;
}

inline std::string rtrim(std::string s) {
    s.erase(std::find_if(s.rbegin(), s.rend(), [](unsigned char c) { return !std::isspace(c); }).base(), s.end());
    return s;
}

inline bool starts_with(const std::string& s, const std::string& prefix) {
    return s.size() >= prefix.size() && s.compare(0, prefix.size(), prefix) == 0;
}

inline bool ends_with(const std::string& s, const std::string& suffix) {
    return s.size() >= suffix.size() && s.compare(s.size() - suffix.size(), suffix.size(), suffix) == 0;
}

inline std::string replace_all(std::string s, const std::string& from, const std::string& to) {
    size_t pos = 0;
    while ((pos = s.find(from, pos)) != std::string::npos) {
        s.replace(pos, from.size(), to);
        pos += to.size();
    }
    return s;
}

inline std::vector<std::string> split(const std::string& s, const std::string& delimiter) {
    std::vector<std::string> result;
    size_t start = 0, pos = 0;
    while ((pos = s.find(delimiter, start)) != std::string::npos) {
        result.push_back(s.substr(start, pos - start));
        start = pos + delimiter.size();
    }
    result.push_back(s.substr(start));
    return result;
}

// repeat: call block n times
template<typename F>
void repeat(int32_t n, F block) {
    for (int32_t __i = 0; __i < n; ++__i) block(__i);
}

// concat: concatenate two collections
template<typename C>
C concat(C a, const C& b) {
    a.insert(a.end(), b.begin(), b.end());
    return a;
}

// flatMap: apply block to each element, then flatten results
template<typename C, typename F>
auto flatMap(const C& container, F block) {
    using InnerC = std::decay_t<decltype(block(*container.begin()))>;
    InnerC result;
    for (const auto& item : container) {
        auto sub = block(item);
        result.insert(result.end(), sub.begin(), sub.end());
    }
    return result;
}

// flatten: flatten a vector of vectors
template<typename T>
std::vector<T> flatten(const std::vector<std::vector<T>>& container) {
    std::vector<T> result;
    for (const auto& inner : container) {
        result.insert(result.end(), inner.begin(), inner.end());
    }
    return result;
}

// zip: combine two collections into a vector of pairs
template<typename C1, typename C2>
auto zip(const C1& c1, const C2& c2) {
    using T1 = typename C1::value_type;
    using T2 = typename C2::value_type;
    std::vector<std::pair<T1, T2>> result;
    auto it1 = c1.begin();
    auto it2 = c2.begin();
    while (it1 != c1.end() && it2 != c2.end()) {
        result.push_back({*it1++, *it2++});
    }
    return result;
}

// take: first n elements
template<typename C>
C take(const C& container, std::ptrdiff_t n) {
    C result;
    auto it = container.begin();
    for (std::ptrdiff_t i = 0; i < n && it != container.end(); ++i, ++it)
        result.push_back(*it);
    return result;
}

// drop: skip first n elements
template<typename C>
C drop(const C& container, std::ptrdiff_t n) {
    C result;
    auto it = container.begin();
    std::advance(it, std::min(n, static_cast<std::ptrdiff_t>(container.size())));
    while (it != container.end()) result.push_back(*it++);
    return result;
}

// takeWhile: take elements while predicate is true
template<typename C, typename F>
C take_while(const C& container, F predicate) {
    C result;
    for (const auto& item : container) {
        if (!predicate(item)) break;
        result.push_back(item);
    }
    return result;
}

// dropWhile: drop elements while predicate is true
template<typename C, typename F>
C drop_while(const C& container, F predicate) {
    C result;
    auto it = container.begin();
    while (it != container.end() && predicate(*it)) ++it;
    while (it != container.end()) result.push_back(*it++);
    return result;
}

// distinct: remove duplicate elements (preserves first occurrence)
// Uses std::unordered_set for O(n) lookup; requires std::hash<value_type> to be defined.
template<typename C>
C distinct(const C& container) {
    using T = typename C::value_type;
    std::unordered_set<T> seen;
    C result;
    for (const auto& item : container) {
        if (seen.insert(item).second) result.push_back(item);
    }
    return result;
}

// sum: sum all numeric elements
template<typename C>
auto sum(const C& container) {
    return std::accumulate(container.begin(), container.end(),
                           typename C::value_type{});
}

// sumOf: sum of projected values
template<typename C, typename F>
auto sumOf(const C& container, F selector) {
    using R = std::decay_t<decltype(selector(*container.begin()))>;
    R total{};
    for (const auto& item : container) total += selector(item);
    return total;
}

// fold: accumulate with initial value and binary operation
template<typename C, typename R, typename F>
R fold(const C& container, R initial, F operation) {
    return std::accumulate(container.begin(), container.end(), initial, operation);
}

// reduce: accumulate without initial value (uses first element)
template<typename C, typename F>
typename C::value_type reduce(const C& container, F operation) {
    if (container.empty()) throw std::runtime_error("reduce on empty collection");
    auto it = container.begin();
    typename C::value_type acc = *it++;
    while (it != container.end()) { acc = operation(acc, *it++); }
    return acc;
}

// forEachIndexed: forEach with index
template<typename C, typename F>
void forEachIndexed(const C& container, F block) {
    int32_t index = 0;
    for (const auto& item : container) block(index++, item);
}

// mapIndexed: map with index
template<typename C, typename F>
auto mapIndexed(const C& container, F block) {
    std::vector<std::decay_t<decltype(block(0, *container.begin()))>> result;
    result.reserve(container.size());
    int32_t index = 0;
    for (const auto& item : container) result.push_back(block(index++, item));
    return result;
}

// filterIndexed: filter with index
template<typename C, typename F>
C filterIndexed(const C& container, F predicate) {
    C result;
    int32_t index = 0;
    for (const auto& item : container) {
        if (predicate(index++, item)) result.push_back(item);
    }
    return result;
}

// filterNotNull: removes nullopt values from a container of optional<T>
template<typename C>
auto filterNotNull(const C& container) {
    using T = typename C::value_type::value_type;
    std::vector<T> result;
    for (const auto& item : container) {
        if (item.has_value()) result.emplace_back(*item);
    }
    return result;
}

// mapNotNull: maps each element with block and keeps only non-nullopt results
template<typename C, typename F>
auto mapNotNull(const C& container, F block) {
    using OptT = std::decay_t<decltype(block(*container.begin()))>;
    using T = typename OptT::value_type;
    std::vector<T> result;
    for (const auto& item : container) {
        auto v = block(item);
        if (v.has_value()) result.emplace_back(std::move(*v));
    }
    return result;
}

// groupBy: group elements by key selector
template<typename C, typename F>
auto groupBy(const C& container, F keySelector) {
    using K = std::decay_t<decltype(keySelector(*container.begin()))>;
    using V = typename C::value_type;
    std::unordered_map<K, std::vector<V>> result;
    for (const auto& item : container) result[keySelector(item)].push_back(item);
    return result;
}

// associateBy: create map from key selector
template<typename C, typename F>
auto associateBy(const C& container, F keySelector) {
    using K = std::decay_t<decltype(keySelector(*container.begin()))>;
    using V = typename C::value_type;
    std::unordered_map<K, V> result;
    for (const auto& item : container) result[keySelector(item)] = item;
    return result;
}

// sortedBy / sortedByDescending: sort by a key selector
template<typename C, typename F>
C sortedBy(C container, F selector) {
    std::sort(container.begin(), container.end(),
              [&](const auto& a, const auto& b) { return selector(a) < selector(b); });
    return container;
}

template<typename C, typename F>
C sortedByDescending(C container, F selector) {
    std::sort(container.begin(), container.end(),
              [&](const auto& a, const auto& b) { return selector(a) > selector(b); });
    return container;
}

// minByOrNull / maxByOrNull: find min/max element by key selector
template<typename C, typename F>
auto minByOrNull(const C& container, F selector)
    -> std::optional<typename C::value_type> {
    if (container.empty()) return std::nullopt;
    return *std::min_element(container.begin(), container.end(),
        [&](const auto& a, const auto& b) { return selector(a) < selector(b); });
}

template<typename C, typename F>
auto maxByOrNull(const C& container, F selector)
    -> std::optional<typename C::value_type> {
    if (container.empty()) return std::nullopt;
    return *std::max_element(container.begin(), container.end(),
        [&](const auto& a, const auto& b) { return selector(a) < selector(b); });
}

// toMap: convert vector of pairs to unordered_map
template<typename K, typename V>
std::unordered_map<K, V> toMap(const std::vector<std::pair<K, V>>& pairs) {
    std::unordered_map<K, V> result;
    for (const auto& p : pairs) result[p.first] = p.second;
    return result;
}

// with scope function: execute block with obj, return block result.
// Uses a universal reference (T&&) to avoid copies for lvalues while still accepting rvalues.
// The named parameter `obj` is an lvalue expression inside the function body, so
// the lambda's `auto& self` binds correctly for both lvalue and rvalue receivers.
template<typename T, typename F>
auto with(T&& obj, F block) -> decltype(block(obj)) {
    return block(obj);
}

// Map helpers
template<typename K, typename V>
bool containsValue(const std::unordered_map<K, V>& map, const V& value) {
    for (const auto& p : map) if (p.second == value) return true;
    return false;
}

template<typename K, typename V, typename KP>
V getOrDefault(const std::unordered_map<K, V>& map, const KP& key, const V& defaultValue) {
    auto k = K{key};
    auto it = map.find(k);
    return it != map.end() ? it->second : defaultValue;
}

template<typename K, typename V, typename KP, typename F>
V getOrElse(const std::unordered_map<K, V>& map, const KP& key, F defaultBlock) {
    auto k = K{key};
    auto it = map.find(k);
    return it != map.end() ? it->second : defaultBlock();
}

template<typename K, typename V, typename F>
auto mapValues(const std::unordered_map<K, V>& map, F transform)
    -> std::unordered_map<K, std::decay_t<decltype(transform(std::declval<V>()))>> {
    std::unordered_map<K, std::decay_t<decltype(transform(std::declval<V>()))>> result;
    for (const auto& p : map) result[p.first] = transform(p.second);
    return result;
}

template<typename K, typename V, typename F>
auto mapKeys(const std::unordered_map<K, V>& map, F transform)
    -> std::unordered_map<std::decay_t<decltype(transform(std::declval<K>()))>, V> {
    std::unordered_map<std::decay_t<decltype(transform(std::declval<K>()))>, V> result;
    for (const auto& p : map) result[transform(p.first)] = p.second;
    return result;
}

template<typename K, typename V, typename F>
std::unordered_map<K, V> filterKeys(const std::unordered_map<K, V>& map, F predicate) {
    std::unordered_map<K, V> result;
    for (const auto& p : map) if (predicate(p.first)) result[p.first] = p.second;
    return result;
}

template<typename K, typename V, typename F>
std::unordered_map<K, V> filterValues(const std::unordered_map<K, V>& map, F predicate) {
    std::unordered_map<K, V> result;
    for (const auto& p : map) if (predicate(p.second)) result[p.first] = p.second;
    return result;
}

template<typename K, typename V>
std::vector<K> keys(const std::unordered_map<K, V>& map) {
    std::vector<K> result;
    result.reserve(map.size());
    for (const auto& p : map) result.push_back(p.first);
    return result;
}

template<typename K, typename V>
std::vector<V> values(const std::unordered_map<K, V>& map) {
    std::vector<V> result;
    result.reserve(map.size());
    for (const auto& p : map) result.push_back(p.second);
    return result;
}

// String utilities (additional)
inline bool is_blank(const std::string& s) {
    return std::all_of(s.begin(), s.end(), [](unsigned char c) { return std::isspace(c); });
}

inline std::string pad_start(const std::string& s, int32_t length, char pad = ' ') {
    if (static_cast<int32_t>(s.size()) >= length) return s;
    return std::string(length - s.size(), pad) + s;
}

inline std::string pad_end(const std::string& s, int32_t length, char pad = ' ') {
    if (static_cast<int32_t>(s.size()) >= length) return s;
    return s + std::string(length - s.size(), pad);
}

inline std::string remove_prefix(const std::string& s, const std::string& prefix) {
    if (s.size() >= prefix.size() && s.compare(0, prefix.size(), prefix) == 0)
        return s.substr(prefix.size());
    return s;
}

inline std::string remove_suffix(const std::string& s, const std::string& suffix) {
    if (s.size() >= suffix.size() &&
        s.compare(s.size() - suffix.size(), suffix.size(), suffix) == 0)
        return s.substr(0, s.size() - suffix.size());
    return s;
}

inline std::string str_repeat(const std::string& s, int32_t n) {
    std::string result;
    result.reserve(s.size() * n);
    for (int32_t i = 0; i < n; ++i) result += s;
    return result;
}

// String contains (substring check) — also accepts const char* to avoid generic template mismatch
inline bool contains(const std::string& s, const std::string& sub) {
    return s.find(sub) != std::string::npos;
}

inline bool contains(const std::string& s, const char* sub) {
    return s.find(sub) != std::string::npos;
}

} // namespace ktox
