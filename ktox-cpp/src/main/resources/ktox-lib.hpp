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
T& apply(T& obj, F block) {
    block(obj);
    return obj;
}

// `obj.run { block }` — block receives obj, returns block result
template<typename T, typename F>
inline auto run(T& obj, F block) -> decltype(block(obj)) {
    return block(obj);
}

// Standalone `run { block }` — like Kotlin's `run { }` with no receiver
template<typename F>
inline auto run(F block) -> decltype(block()) {
    return block();
}

} // namespace ktox
