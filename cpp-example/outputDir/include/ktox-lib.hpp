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

template<typename C>
C reversed(C container) {
    std::reverse(container.begin(), container.end());
    return container;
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

} // namespace ktox
