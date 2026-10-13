#pragma once
// ktox-lib.hpp - ktox C++ runtime support library

#include <string>
#include <vector>
#include <array>
#include <deque>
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
#include <initializer_list>
#include <cmath>
#include <bit>
#include <limits>
#include <cstdlib>
#include <cstdio>
#include <cstring>
#include <cctype>
#include <charconv>
#include <iostream>
#include <memory>
#include <concepts>
#include <typeinfo>
#include <any>
#include <exception>
#include <type_traits>
#include <utility>
#include <iterator>
#include <regex>
#include <chrono>

namespace ktox {

// Kotlin's Any: defined at the end of this header, once every kind it may hold has its toString/equality/hash.
class Any;

// The root every REFERENCE shares: a root class (KtObject, below), a reference interface, and so a data class
// implementing one. It holds no data - a data class stays destructurable - and the three virtuals Kotlin's Any gives
// a reference: toString (type@address), equals (identity) and hashCode (the address), each overridden by a class
// that declares its own (a data class, with its structure), so a comparison, a hash or a string reached through an
// interface-typed reference or an Any dispatches to the value's own, as Kotlin's does. Without it an interface-typed
// `==` of two equal data classes was false (identity), and an Any holding one could answer no `is`. Non-const:
// emitted member functions are non-const, and an override must match. A VIRTUAL base everywhere it is derived, so a
// class reaching it through its root and through an interface holds one; derived classes are polymorphic from the
// root down, so dynamic_pointer_cast (Kotlin is/as) works on every reference.
struct KtRoot {
    virtual std::string toString() {
        std::ostringstream oss;
        oss << typeid(*this).name() << "@" << this;
        return oss.str();
    }
    // Defined after Any, whose value the parameter is.
    virtual bool equals(std::optional<Any> other);
    virtual int32_t hashCode() { return static_cast<int32_t>(std::hash<const void*>{}(this) & 0x7fffffffu); }
    virtual ~KtRoot() = default;
};

// The root base every ROOT user class (pointer model) derives: user classes emit as std::shared_ptr references, and
// this base adds what a reference root needs beyond KtRoot's virtuals - enable_shared_from_this, so `this` used as a
// VALUE can rejoin the shared_ptr family.
struct KtObject : public virtual KtRoot, std::enable_shared_from_this<KtObject> {};

// An enum's FACE (ktox-cpp's CppEnumFaceTranspiler): the object that answers the interfaces an enum implements for one
// of its entries, deriving them and this. An entry is a bare enumerator and a value of an interface's type a reference,
// so an entry entering a slot typed by its interface becomes its face, and a check or a cast against the enum on an
// interface-typed reference asks for the box the face is: Kotlin's `scored is Rank` and `scored as? Rank`.
template <typename E>
struct EnumBox {
    E value;
    explicit EnumBox(E v) : value(v) {}
    virtual ~EnumBox() = default;
    // Kotlin's `==` on an entry held as its interface: the same entry of the same enum (defined after Any).
    bool holdsSame(const std::optional<Any>& other) const;
};

// Kotlin `x is E` on a reference, E an enum: whether the object is the face of one of E's entries.
template <typename E, typename U>
bool holdsEnum(const std::shared_ptr<U>& p) {
    return p && std::dynamic_pointer_cast<EnumBox<E>>(p) != nullptr;
}
template <typename E, typename U>
bool holdsEnum(const std::optional<std::shared_ptr<U>>& p) { return p.has_value() && holdsEnum<E>(*p); }

// Kotlin `x as? E` on a reference, E an enum: the entry the face holds, or null.
template <typename E, typename U>
std::optional<E> enumHeldOrNull(const std::shared_ptr<U>& p) {
    auto box = p ? std::dynamic_pointer_cast<EnumBox<E>>(p) : nullptr;
    if (!box) return std::nullopt;
    return box->value;
}
template <typename E, typename U>
std::optional<E> enumHeldOrNull(const std::optional<std::shared_ptr<U>>& p) {
    return p.has_value() ? enumHeldOrNull<E>(*p) : std::nullopt;
}


// RAII scope guard for Kotlin finally blocks.
// Runs the cleanup function when the guard goes out of scope (normal exit or exception).
struct ScopeGuard {
    std::function<void()> cleanup;
    ScopeGuard(std::function<void()> fn) : cleanup(std::move(fn)) {}
    ~ScopeGuard() { if (cleanup) cleanup(); }
    ScopeGuard(const ScopeGuard&) = delete;
    ScopeGuard& operator=(const ScopeGuard&) = delete;
};

// A `return`, `break` or `continue` leaving an inlined lambda: thrown at the jump and caught by the
// function, lambda or loop it leaves, which knows it by the address of its own token. Not a
// std::exception, so no catch clause a program writes takes it.
struct NonLocalExit {
    const char* token;
    int kind; // 0 return, 1 break, 2 continue
    std::any value;
};

// Kotlin's stdlib exception hierarchy, spelled as C++ classes.
//
// Each Kotlin exception used to map onto a C++ STANDARD one, and several mapped onto the SAME target:
// RuntimeException, NullPointerException, ArithmeticException and Error all became std::runtime_error. Two Kotlin
// types that collapse onto one C++ type are one catch clause, so `catch (e: NullPointerException)` took a thrown
// ArithmeticException — output that compiles, runs, and answers the wrong branch. Five more
// (NoSuchElementException, ClassCastException, ConcurrentModificationException and the two IndexOutOfBounds
// siblings) mapped to nothing at all, so naming one in a catch clause emitted an undeclared type.
//
// C++ inheritance models Kotlin's hierarchy directly: each class derives from its Kotlin supertype — the chains
// core keeps in KotlinMetadata.EXCEPTION_SUPERTYPES — so catch-by-reference takes exactly what Kotlin says. A
// supertype clause still takes a subtype (`catch (e: IllegalArgumentException)` takes a NumberFormatException), and
// siblings no longer take each other. Throwable derives std::exception, so these stay catchable as one, and carries
// the message std::exception has no constructor for.
class Throwable : public std::exception {
public:
    Throwable() : message_(), hasMessage_(false) {}
    explicit Throwable(std::string message) : message_(std::move(message)), hasMessage_(true) {}
    // Kotlin's (message, cause): the cause is kept as a Throwable - its message and string form - since the
    // `Throwable?` Kotlin types it as maps to an optional of the base; `e.cause?.message` reads it back.
    Throwable(std::string message, const std::optional<Throwable>& cause) : message_(std::move(message)), hasMessage_(true) {
        if (cause.has_value()) cause_ = std::make_shared<Throwable>(*cause);
    }
    const char* what() const noexcept override { return message_.c_str(); }
    // Kotlin's `message`: a String?, null when the exception was given none - what() is a const char* and read as
    // Kotlin's property it neither took `?:` nor `?.`.
    std::optional<std::string> message() const { return hasMessage_ ? std::optional<std::string>(message_) : std::nullopt; }
    // Kotlin's `cause`: a Throwable?, the one the exception was built with.
    std::optional<Throwable> cause() const { return cause_ ? std::optional<Throwable>(*cause_) : std::nullopt; }

private:
    std::string message_;
    bool hasMessage_;
    std::shared_ptr<Throwable> cause_;
};

class Exception : public Throwable { public: using Throwable::Throwable; };
class Error : public Throwable { public: using Throwable::Throwable; };
// What Kotlin's TODO() throws: an Error, so `catch (e: Exception)` does not take it.
class NotImplementedError : public Error { public: using Error::Error; };
class RuntimeException : public Exception { public: using Exception::Exception; };
class IllegalArgumentException : public RuntimeException { public: using RuntimeException::RuntimeException; };
class NumberFormatException : public IllegalArgumentException { public: using IllegalArgumentException::IllegalArgumentException; };
class IllegalStateException : public RuntimeException { public: using RuntimeException::RuntimeException; };
class UnsupportedOperationException : public RuntimeException { public: using RuntimeException::RuntimeException; };
class IndexOutOfBoundsException : public RuntimeException { public: using RuntimeException::RuntimeException; };
class ArrayIndexOutOfBoundsException : public IndexOutOfBoundsException { public: using IndexOutOfBoundsException::IndexOutOfBoundsException; };
class StringIndexOutOfBoundsException : public IndexOutOfBoundsException { public: using IndexOutOfBoundsException::IndexOutOfBoundsException; };
class NullPointerException : public RuntimeException { public: using RuntimeException::RuntimeException; };
class UninitializedPropertyAccessException : public RuntimeException { public: using RuntimeException::RuntimeException; };
class ArithmeticException : public RuntimeException { public: using RuntimeException::RuntimeException; };
class ClassCastException : public RuntimeException { public: using RuntimeException::RuntimeException; };
class ConcurrentModificationException : public RuntimeException { public: using RuntimeException::RuntimeException; };
class NegativeArraySizeException : public RuntimeException { public: using RuntimeException::RuntimeException; };
class NoSuchElementException : public RuntimeException { public: using RuntimeException::RuntimeException; };
// Kotlin's own throw for a when-EXPRESSION whose subject matches no branch. A RuntimeException there too, so
// `catch (e: Exception)` takes it — the emitted `throw` used to name std::runtime_error, which is not one of these
// at all and would slip past every clause a program writes.
class NoWhenBranchMatchedException : public RuntimeException { public: using RuntimeException::RuntimeException; };

// Kotlin's `!!`: the value inside, or a NullPointerException when there is none. std::optional::value() threw
// std::bad_optional_access, which no Kotlin catch clause names, so `catch (e: NullPointerException)` let it through
// and the program terminated. An lvalue gives the contained value itself, so `x!!.field = v` writes through.
template<typename T>
T& notNull(std::optional<T>& v) {
    if (!v.has_value()) throw NullPointerException("non-null assertion failed");
    return *v;
}
template<typename T>
const T& notNull(const std::optional<T>& v) {
    if (!v.has_value()) throw NullPointerException("non-null assertion failed");
    return *v;
}
template<typename T>
T notNull(std::optional<T>&& v) {
    if (!v.has_value()) throw NullPointerException("non-null assertion failed");
    return std::move(*v);
}

// Range support for Kotlin's .., ..< and downTo operators. A range walks UP by default and DOWN when it was built
// descending (`5 downTo 1`), so every helper that walks one — map, sumOf, contains — answers for either direction.
template<typename T>
struct Range {
    // The element type, spelled as a container spells it: the helpers that name their element (distinct, sum,
    // reduce, minByOrNull, groupBy, zip) read it from the container they were handed.
    using value_type = T;

    T start;
    T end_val;
    bool inclusive;
    bool descending;
    // How far each move goes - Kotlin's `step`; 1 for a plain range.
    T step = 1;

    Range(T s, T e, bool inc = true, bool desc = false)
        : start(s), end_val(e), inclusive(inc), descending(desc) {}

    bool contains(T val) const {
        if (descending) return val <= start && (inclusive ? val >= end_val : val > end_val);
        return val >= start && (inclusive ? val <= end_val : val < end_val);
    }

    // How many values the range yields — Kotlin's count() over it, and what the container helpers reserve by. A
    // range whose end is past its start in the direction it walks yields none, as Kotlin's does.
    std::size_t size() const {
        const T bound = inclusive ? end_val : static_cast<T>(descending ? end_val + 1 : end_val - 1);
        if (descending ? bound > start : bound < start) return 0;
        const T span = descending ? static_cast<T>(start - bound) : static_cast<T>(bound - start);
        return static_cast<std::size_t>(span / step) + 1;
    }

    // Kotlin's IntProgression.first: where the walk starts.
    T first() const { return start; }

    // Kotlin's IntProgression.step, as Kotlin reports it: negative for a walk down, and an Int for a CharProgression
    // (whose elements are chars and whose step is not).
    using Step = std::conditional_t<std::is_same_v<T, char>, int32_t, T>;
    Step stepValue() const { return descending ? static_cast<Step>(-static_cast<Step>(step)) : static_cast<Step>(step); }

    // The last value the walk reaches - Kotlin's IntProgression.last - of a non-empty range: the bound, or the
    // step-th value before it.
    T last() const {
        const T bound = inclusive ? end_val : static_cast<T>(descending ? end_val + 1 : end_val - 1);
        const T span = descending ? static_cast<T>(start - bound) : static_cast<T>(bound - start);
        const T reach = static_cast<T>((span / step) * step);
        return descending ? static_cast<T>(start - reach) : static_cast<T>(start + reach);
    }

    bool empty() const { return size() == 0; }

    // Kotlin's equality of two ranges or progressions: both empty, or the same first, last and step. Two ranges
    // were compared by their fields, so `1..0 == 5..4` (both empty, equal in Kotlin) was false.
    friend bool operator==(const Range& a, const Range& b) {
        if (a.empty() || b.empty()) return a.empty() && b.empty();
        return a.first() == b.first() && a.last() == b.last() && a.stepValue() == b.stepValue();
    }
    friend bool operator!=(const Range& a, const Range& b) { return !(a == b); }

    struct Iterator {
        // An INPUT iterator, spelled out: it answers each value by value, so the standard algorithms and any
        // constructor that takes an iterator pair (ktox::List's, for one) accept a range as a source.
        using iterator_category = std::input_iterator_tag;
        using value_type = T;
        using difference_type = std::ptrdiff_t;
        using pointer = const T*;
        using reference = T;

        T current;
        T end_val;
        bool inclusive;
        bool descending;
        T step;
        // Done once the current value has REACHED the end, not only when it differs from it: a range whose end is
        // before its start (`3..1`) began past its own end, and stepping away from it never made the two equal, so
        // every walk over such a range ran forever. Kotlin answers an empty sequence for it.
        bool operator!=(const Iterator& other) const {
            return descending ? current > other.current : current < other.current;
        }
        bool operator==(const Iterator& other) const { return !(*this != other); }
        T operator*() const { return current; }
        Iterator& operator++() {
            current = descending ? static_cast<T>(current - step) : static_cast<T>(current + step);
            return *this;
        }

        Iterator operator++(int) {
            Iterator before = *this;
            ++(*this);
            return before;
        }
    };
    Iterator begin() const { return {start, end_val, inclusive, descending, step}; }
    // One step past the last value the walk reaches, so a stepped walk lands on it exactly; an empty range ends
    // where it begins.
    Iterator end() const {
        const T sentinel = empty() ? start : (descending ? static_cast<T>(last() - step) : static_cast<T>(last() + step));
        return {sentinel, end_val, inclusive, descending, step};
    }
};

template<typename T>
Range<T> range(T start, T end) { return Range<T>(start, end, true); }

template<typename T>
Range<T> range_until(T start, T end) { return Range<T>(start, end, false); }

// Kotlin's `range step n`: the range, walking n at a time. Kotlin refuses a step that is not positive.
template<typename T, typename S>
Range<T> range_step(Range<T> r, S step) {
    if (step <= 0) throw IllegalArgumentException("Step must be positive, was: " + std::to_string(step) + ".");
    r.step = static_cast<T>(step);
    return r;
}

// Kotlin's `start downTo end`: every value from start down to end, both ends included, and none when end is above
// start. The emitter has always emitted this call; the runtime defined no such function, so a descending range used
// as a VALUE (rather than as a counted for loop) did not compile.
template<typename T>
Range<T> range_down_to(T start, T end) { return Range<T>(start, end, true, true); }

// Whether T is a std::optional / a std::shared_ptr: the helpers below ask before wrapping or casting.
template<typename T> struct IsOptional : std::false_type {};
template<typename T> struct IsOptional<std::optional<T>> : std::true_type {};

// What an `...OrNull` answers for an element of type T: Kotlin's `T?`, which is T itself where T is already nullable.
// `listOf<Any?>(..).firstOrNull()` is an Any? - an optional<optional<Any>> converted to nothing the program declared.
template<typename T> struct OrNullOf { using type = std::optional<T>; };
template<typename T> struct OrNullOf<std::optional<T>> { using type = std::optional<T>; };
template<typename T> using OrNull = typename OrNullOf<std::decay_t<T>>::type;
template<typename T> struct IsSharedPtr : std::false_type {};
template<typename T> struct IsSharedPtr<std::shared_ptr<T>> : std::true_type {};

// Safe optional access helpers. `x?.f()` / `x?.p`: nullopt when x is, else the member - itself an optional when the
// member answers one, never an optional of an optional (a chain `a?.b?.c` nested them, and `__it->c` on the nested
// one did not compile).
template<typename T, typename F>
    requires (!std::is_void_v<decltype(std::declval<F&>()(std::declval<const T&>()))>)
auto safe_call(const std::optional<T>& opt, F func) {
    using R = std::decay_t<decltype(func(*opt))>;
    if constexpr (IsOptional<R>::value) {
        if (!opt.has_value()) return R{};
        return func(*opt);
    } else {
        if (!opt.has_value()) return std::optional<R>{};
        return std::optional<R>{func(*opt)};
    }
}

// A call whose function answers nothing - a statement `x?.let { ... }` - has no value to wrap, and
// std::optional<void> does not exist: this one runs the function when there is a value, and is void.
template<typename T, typename F>
    requires std::is_void_v<decltype(std::declval<F&>()(std::declval<const T&>()))>
void safe_call(const std::optional<T>& opt, F func) {
    if (opt.has_value()) func(*opt);
}

// `x?.f()` on a value no optional holds: a type parameter instantiated with a type that holds no null (`element?.hashCode()`
// in a runtime function over `Array<out T>`, with T an Int). The value is there, so the call is made, in the nullable
// result shape Kotlin gives the expression.
template<typename T, typename F>
    requires (!IsOptional<T>::value && !IsSharedPtr<T>::value && !std::is_void_v<decltype(std::declval<F&>()(std::declval<const T&>()))>)
auto safe_call(const T& value, F func) {
    using R = std::decay_t<decltype(func(value))>;
    if constexpr (IsOptional<R>::value) return func(value); else return std::optional<R>{func(value)};
}
template<typename T, typename F>
    requires (!IsOptional<T>::value && !IsSharedPtr<T>::value && std::is_void_v<decltype(std::declval<F&>()(std::declval<const T&>()))>)
void safe_call(const T& value, F func) { func(value); }

// `x == null` on a value typed by a type parameter (core's NULL_CHECK_OF_TYPE_PARAMETER): whether the value's own shape
// holds a null - an optional's absence, a reference's nullptr; a value of any other type is never null.
template<typename T> bool isNull(const std::optional<T>& value) { return !value.has_value(); }
template<typename T> bool isNull(const std::shared_ptr<T>& value) { return value == nullptr; }
inline bool isNull(std::nullopt_t) { return true; }
template<typename T>
    requires (!IsOptional<T>::value && !IsSharedPtr<T>::value)
bool isNull(const T&) { return false; }

template<typename T, typename F>
auto safe_get(const std::optional<T>& opt, F func) {
    using R = std::decay_t<decltype(func(*opt))>;
    if constexpr (IsOptional<R>::value) {
        if (!opt.has_value()) return R{};
        return func(*opt);
    } else {
        if (!opt.has_value()) return std::optional<R>{};
        return std::optional<R>{func(*opt)};
    }
}

// Kotlin's == on two values (defined below, with the references it dispatches for): declared here so a helper written
// before them compares elements as Kotlin does. A member template - a set's removeAll - binds `ktox::contains` where it
// is written, so this generic one is the one it finds.
template<typename A, typename B> bool eq(const A& a, const B& b);
template<typename A, typename B> bool eq(const std::shared_ptr<A>& a, const std::shared_ptr<B>& b);
template<typename A, typename B> bool eq(const std::optional<A>& a, const std::optional<B>& b);
template<typename A, typename B> bool eq(const std::optional<A>& a, const B& b);
template<typename A, typename B> bool eq(const A& a, const std::optional<B>& b);
template<typename A, typename B, typename C, typename D> bool eq(const std::pair<A, B>& a, const std::pair<C, D>& b);

// Contains helper for collections: an element the value is equal to by Kotlin's == (the value's equals, as the JVM's
// indexOf asks it), which is a data class's structure where std::find compared the references.
template<typename C, typename T>
bool contains(const C& container, const T& value) {
    for (const auto& item : container) {
        if (eq(value, item)) return true;
    }
    return false;
}

// Declared here for the map overload below; the map itself is defined further down, and a template's body is only
// instantiated once its types are complete.
template<typename K, typename V>
class LinkedMap;

template<typename K, typename V, typename T>
bool contains(const LinkedMap<K, V>& map, const T& key) {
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

// enumValues<T>() / enumValueOf<T>(name), through a reified T as for a named enum: what the enum's own emission answers
// (ktox_enum_values / ktox_enum_valueOf, found by ADL from a value of T).
template<typename T>
auto enumValues() { return ktox_enum_values(T{}); }
template<typename T>
T enumValueOf(const std::string& name) { return ktox_enum_valueOf(T{}, name); }

// toString helpers
template<typename T>
std::string toString(const T& value) {
    // An enum prints as its entry's toString (its name, unless the enum declares one): each emitted enum defines
    // ktox_enum_string for itself, found by ADL.
    if constexpr (std::is_enum_v<T>) {
        return ktox_enum_string(value);
    } else if constexpr (requires(T& t) { { t.toString() } -> std::convertible_to<std::string>; }) {
        // A value with a string form of its own (an object, held by value): its own. Streamed, it did not compile.
        // Non-const, as emitted members are (the reference overload's probe).
        return const_cast<T&>(value).toString();
    } else {
        std::ostringstream oss;
        oss << value;
        return oss.str();
    }
}

// Kotlin's Double.toString, which the stream form is not: C++ writes a whole-valued double without a fraction ("1"
// for 1.0) where Kotlin writes "1.0", and switches to exponent form at a different size. C++ keeps the static type,
// so the overloads below pick this for every Double and Float the emitted code converts.
//
// Kotlin's shape (Java's): a NaN is "NaN" and the infinities are "Infinity"/"-Infinity"; zero keeps its sign as
// "0.0"/"-0.0"; a magnitude in [1e-3, 1e7) is written plainly with at least one digit after the point; anything else
// is d.dddEn, the mantissa in [1, 10) with at least one fraction digit. The digits are the SHORTEST that read back as
// the same number - asked for one more digit until it round-trips, in the value's OWN precision, which is what makes
// a Float print "0.1" where the same bits as a double print "0.10000000149011612".
template <typename T>
std::string toStringFloating(T value) {
    if (std::isnan(value)) return "NaN";
    if (std::isinf(value)) return value > 0 ? "Infinity" : "-Infinity";
    std::string sign;
    if (value < 0 || (value == 0 && std::signbit(value))) {
        sign = "-";
        value = -value;
    }
    if (value == 0) return sign + "0.0";
    std::string written;
    char buffer[64];
    for (int precision = 0; precision <= 17; ++precision) {
        std::snprintf(buffer, sizeof(buffer), "%.*e", precision, static_cast<double>(value));
        written = buffer;
        if constexpr (std::is_same_v<T, float>) {
            if (std::strtof(written.c_str(), nullptr) == value) break;
        } else {
            if (std::strtod(written.c_str(), nullptr) == value) break;
        }
    }
    const auto marker = written.find('e');
    std::string digits = written.substr(0, marker);
    const int exponent = std::stoi(written.substr(marker + 1));
    digits.erase(std::remove(digits.begin(), digits.end(), '.'), digits.end());
    while (digits.size() > 1 && digits.back() == '0') digits.pop_back();
    if (exponent >= -3 && exponent < 7) {
        if (exponent >= 0) {
            std::string head = digits.substr(0, static_cast<size_t>(exponent) + 1);
            while (head.size() < static_cast<size_t>(exponent) + 1) head += '0';
            const std::string tail =
                digits.size() > static_cast<size_t>(exponent) + 1 ? digits.substr(static_cast<size_t>(exponent) + 1) : "";
            return sign + head + "." + (tail.empty() ? "0" : tail);
        }
        return sign + "0." + std::string(static_cast<size_t>(-exponent - 1), '0') + digits;
    }
    const std::string lead = digits.substr(0, 1);
    const std::string rest = digits.size() > 1 ? digits.substr(1) : "";
    return sign + lead + "." + (rest.empty() ? "0" : rest) + "E" + std::to_string(exponent);
}

// Every conversion of a Double or a Float goes through it: a template, a `+` with a string, an explicit toString.
inline std::string toString(double value) {
    return toStringFloating(value);
}

inline std::string toString(float value) {
    return toStringFloating(value);
}

// Kotlin's String.toInt / toLong and their OrNull forms. C++'s std::stoi reads a numeric PREFIX and stops, so
// "12abc" answered 12 and " 7" answered 7 where Kotlin throws NumberFormatException for both - silently. std::stol
// is also 32-bit on Windows, which loses a Long past 2^31. These read the WHOLE string, in 64 bits, and refuse
// everything Kotlin refuses: empty, blank, a stray sign, leading or trailing anything.
// Kotlin's radix for toString(radix) and the parses: 2..36, or IllegalArgumentException.
inline void checkRadix(int32_t radix) {
    if (radix < 2 || radix > 36) {
        throw IllegalArgumentException("radix " + std::to_string(radix) + " was not in valid range 2..36");
    }
}

// The value of a digit in [radix], or -1: 0-9, then a-z / A-Z as Kotlin's parses read them.
inline int32_t digitValue(char c, int32_t radix) {
    int32_t value = -1;
    if (c >= '0' && c <= '9') value = c - '0';
    else if (c >= 'a' && c <= 'z') value = c - 'a' + 10;
    else if (c >= 'A' && c <= 'Z') value = c - 'A' + 10;
    return value < radix ? value : -1;
}

inline bool parseWholeNumber(const std::string& text, int64_t& answer, int32_t radix = 10) {
    if (text.empty()) return false;
    size_t index = 0;
    const bool negative = text[0] == '-';
    if (text[0] == '+' || text[0] == '-') index = 1;
    if (index == text.size()) return false;
    uint64_t magnitude = 0;
    // The limit is the magnitude each sign allows: 2^63 - 1 for a positive, 2^63 for a negative.
    const uint64_t limit = negative ? static_cast<uint64_t>(INT64_MAX) + 1 : static_cast<uint64_t>(INT64_MAX);
    const uint64_t base = static_cast<uint64_t>(radix);
    for (; index < text.size(); ++index) {
        const int32_t digit = digitValue(text[index], radix);
        if (digit < 0) return false;
        if (magnitude > (limit - static_cast<uint64_t>(digit)) / base) return false;
        magnitude = magnitude * base + static_cast<uint64_t>(digit);
    }
    answer = negative ? -static_cast<int64_t>(magnitude) : static_cast<int64_t>(magnitude);
    return true;
}

// Kotlin's Int is 32 bits and its arithmetic WRAPS. A C++ int32_t overflow is undefined behaviour - it happened
// to wrap, and an optimizer is free to assume it never happens - so every Int `+ - * /`, negation and step is
// computed in 64 bits and brought back into range arithmetically, which every standard defines. The compound
// forms and the steps take the lvalue by REFERENCE, so `f().x += 1` evaluates `f()` once, as Kotlin does.
inline int32_t wrap32(int64_t v) {
    v &= 0xFFFFFFFFLL;
    return static_cast<int32_t>(v >= 0x80000000LL ? v - 0x100000000LL : v);
}
inline int32_t add32(int32_t a, int32_t b) { return wrap32(static_cast<int64_t>(a) + b); }
inline int32_t sub32(int32_t a, int32_t b) { return wrap32(static_cast<int64_t>(a) - b); }
inline int32_t mul32(int32_t a, int32_t b) { return wrap32(static_cast<int64_t>(a) * b); }
// Kotlin's Int and Long division and remainder throw ArithmeticException on a zero divisor (C++: undefined
// behaviour, a trap under zig); Int.MIN_VALUE / -1 wraps to itself and Int.MIN_VALUE % -1 is 0 (C++: undefined).
inline void checkDivisor(int64_t b) { if (b == 0) throw ArithmeticException("/ by zero"); }
inline int32_t div32(int32_t a, int32_t b) { checkDivisor(b); return wrap32(static_cast<int64_t>(a) / b); }
inline int32_t rem32(int32_t a, int32_t b) { checkDivisor(b); return wrap32(static_cast<int64_t>(a) % b); }
inline int64_t div64(int64_t a, int64_t b) {
    checkDivisor(b);
    if (b == -1) return static_cast<int64_t>(0ULL - static_cast<uint64_t>(a));
    return a / b;
}
inline int64_t rem64(int64_t a, int64_t b) {
    checkDivisor(b);
    if (b == -1) return 0;
    return a % b;
}
inline int32_t neg32(int32_t a) { return wrap32(-static_cast<int64_t>(a)); }
// Kotlin's Int shifts: the count's low five bits, 32-bit wide, shifted unsigned so no signed overflow is reached.
// Kotlin's named infix `and`, `or` and `xor`: a Boolean's answer a Boolean (both sides evaluated), an integer's its bits.
// C++ promotes two bools to an int, so `true or false` printed 1 where Kotlin prints true.
template<typename A, typename B>
auto infixAnd(const A& a, const B& b) {
    if constexpr (std::is_same_v<A, bool> && std::is_same_v<B, bool>) return static_cast<bool>(a & b); else return a & b;
}
template<typename A, typename B>
auto infixOr(const A& a, const B& b) {
    if constexpr (std::is_same_v<A, bool> && std::is_same_v<B, bool>) return static_cast<bool>(a | b); else return a | b;
}
template<typename A, typename B>
auto infixXor(const A& a, const B& b) {
    if constexpr (std::is_same_v<A, bool> && std::is_same_v<B, bool>) return static_cast<bool>(a ^ b); else return a ^ b;
}

inline int32_t shl32(int32_t a, int32_t n) { return static_cast<int32_t>(static_cast<uint32_t>(a) << (n & 31)); }
inline int32_t shr32(int32_t a, int32_t n) { return static_cast<int32_t>(a >> (n & 31)); }
inline int32_t ushr32(int32_t a, int32_t n) { return static_cast<int32_t>(static_cast<uint32_t>(a) >> (n & 31)); }
// A Long's: its 64 bits, by the count's low six.
inline int64_t shl64(int64_t a, int32_t n) { return static_cast<int64_t>(static_cast<uint64_t>(a) << (n & 63)); }
inline int64_t shr64(int64_t a, int32_t n) { return a >> (n & 63); }
inline int64_t ushr64(int64_t a, int32_t n) { return static_cast<int64_t>(static_cast<uint64_t>(a) >> (n & 63)); }
// Kotlin's Double.toInt()/toLong(): truncation toward zero, SATURATED at the bounds, NaN to 0 - a static_cast out
// of range is undefined behaviour.
inline int32_t toInt32(double v) {
    if (v != v) return 0;
    if (v >= 2147483647.0) return 2147483647;
    if (v <= -2147483648.0) return -2147483647 - 1;
    return static_cast<int32_t>(v);
}
inline int64_t toInt64(double v) {
    if (v != v) return 0;
    if (v >= 9223372036854775807.0) return 9223372036854775807LL;
    if (v <= -9223372036854775808.0) return -9223372036854775807LL - 1;
    return static_cast<int64_t>(v);
}
// Kotlin's roundToInt()/roundToLong(): half UP (2.5 is 3, -2.5 is -2), saturated; NaN throws IllegalArgumentException.
inline int32_t roundToInt32(double v) {
    if (v != v) throw IllegalArgumentException("Cannot round NaN value.");
    return toInt32(std::floor(v + 0.5));
}
inline int64_t roundToInt64(double v) {
    if (v != v) throw IllegalArgumentException("Cannot round NaN value.");
    return toInt64(std::floor(v + 0.5));
}
inline int32_t& addAssign32(int32_t& l, int32_t r) { return l = add32(l, r); }
inline int32_t& subAssign32(int32_t& l, int32_t r) { return l = sub32(l, r); }
inline int32_t& mulAssign32(int32_t& l, int32_t r) { return l = mul32(l, r); }
inline int32_t& divAssign32(int32_t& l, int32_t r) { return l = div32(l, r); }
inline int32_t& remAssign32(int32_t& l, int32_t r) { return l = rem32(l, r); }
inline int64_t& divAssign64(int64_t& l, int64_t r) { return l = div64(l, r); }
inline int64_t& remAssign64(int64_t& l, int64_t r) { return l = rem64(l, r); }
inline int32_t preInc32(int32_t& x) { return x = add32(x, 1); }
inline int32_t preDec32(int32_t& x) { return x = sub32(x, 1); }
inline int32_t postInc32(int32_t& x) { const int32_t was = x; x = add32(x, 1); return was; }
inline int32_t postDec32(int32_t& x) { const int32_t was = x; x = sub32(x, 1); return was; }

inline int32_t toInt(const std::string& text, int32_t radix = 10) {
    checkRadix(radix);
    int64_t answer = 0;
    if (!parseWholeNumber(text, answer, radix) || answer < INT32_MIN || answer > INT32_MAX) {
        throw NumberFormatException("For input string: \"" + text + "\"");
    }
    return static_cast<int32_t>(answer);
}

inline int64_t toLong(const std::string& text, int32_t radix = 10) {
    checkRadix(radix);
    int64_t answer = 0;
    if (!parseWholeNumber(text, answer, radix)) throw NumberFormatException("For input string: \"" + text + "\"");
    return answer;
}

inline std::optional<int32_t> toIntOrNull(const std::string& text, int32_t radix = 10) {
    checkRadix(radix);
    int64_t answer = 0;
    if (!parseWholeNumber(text, answer, radix) || answer < INT32_MIN || answer > INT32_MAX) return std::nullopt;
    return static_cast<int32_t>(answer);
}

// Kotlin's toDoubleOrNull: the whole text as a double, or nullopt.
inline std::optional<double> toDoubleOrNull(const std::string& text) {
    if (text.empty()) return std::nullopt;
    char* end = nullptr;
    const double value = std::strtod(text.c_str(), &end);
    if (end == text.c_str() || *end != '\0') return std::nullopt;
    return value;
}

// Kotlin's commonPrefixWith: the longest prefix both strings share.
inline std::string commonPrefixWith(const std::string& a, const std::string& b) {
    size_t n = 0;
    while (n < a.size() && n < b.size() && a[n] == b[n]) ++n;
    return a.substr(0, n);
}

inline std::optional<int64_t> toLongOrNull(const std::string& text, int32_t radix = 10) {
    checkRadix(radix);
    int64_t answer = 0;
    if (!parseWholeNumber(text, answer, radix)) return std::nullopt;
    return answer;
}

// A Kotlin Byte is a NUMBER, and C++ spells an 8-bit integer as a character type, so the stream form printed the
// CHARACTER with that code: `"" + Byte.MAX_VALUE` answered DEL where Kotlin answers 127, silently. Both signed and
// unsigned 8-bit values widen to an int before they are written.
inline std::string toString(int8_t value) {
    return std::to_string(static_cast<int32_t>(value));
}

// Kotlin's toString(radix) on an integral number: digits 0-9a-z, a leading minus, radix 2..36.
inline std::string toString(int64_t value, int32_t radix) {
    checkRadix(radix);
    if (value == 0) return "0";
    const bool negative = value < 0;
    uint64_t magnitude = negative ? (0ULL - static_cast<uint64_t>(value)) : static_cast<uint64_t>(value);
    std::string out;
    while (magnitude > 0) {
        out.insert(out.begin(), "0123456789abcdefghijklmnopqrstuvwxyz"[magnitude % static_cast<uint64_t>(radix)]);
        magnitude /= static_cast<uint64_t>(radix);
    }
    return negative ? "-" + out : out;
}
inline std::string toString(int32_t value, int32_t radix) { return toString(static_cast<int64_t>(value), radix); }

inline std::string toString(uint8_t value) {
    return std::to_string(static_cast<uint32_t>(value));
}

// Kotlin's Nothing?: the type of a `null` alone, a subtype of every nullable type. An optional<Null> is always
// disengaged, so Null itself is never made; its conversion to any T is what lets an optional<Null> initialize an
// optional<T> (`val s: String? = n`), and is never run.
struct Null {
    template<typename T>
    operator T() const { return T(); }
};
// Two Nulls are equal (`Pair(null, 1) == Pair(null, 1)`): each converts to anything, so `==` matched every built-in
// comparison and named none.
inline bool operator==(const Null&, const Null&) { return true; }
// And it hashes as Kotlin's null does (a `Triple("a", null, 'c')` held as Any): `hashCode` matched an overload for every
// type it converts to.
inline int32_t hashCode(const Null&) { return 0; }

// unwrap: the value of a reference Kotlin SMART-CAST from nullable to non-null - an optional's payload, and anything
// else (a pointer, a function value, a value already) as it is.
template<typename T>
T& unwrap(std::optional<T>& value) { return *value; }
template<typename T>
const T& unwrap(const std::optional<T>& value) { return *value; }
template<typename T>
T unwrap(T&& value) { return std::forward<T>(value); }

// lateinit: a lateinit property's value out of its optional slot, or Kotlin's UninitializedPropertyAccessException (with
// Kotlin's message) for a read before the property's first assignment. A reference held outside a slot is checked
// against null; a plain value outside one has nothing to be unset, and is answered as it is.
template<typename T>
T& lateinit(std::optional<T>& slot, const char* name) {
    if (!slot.has_value()) throw UninitializedPropertyAccessException(std::string("lateinit property ") + name + " has not been initialized");
    return *slot;
}
template<typename T>
const T& lateinit(const std::optional<T>& slot, const char* name) {
    if (!slot.has_value()) throw UninitializedPropertyAccessException(std::string("lateinit property ") + name + " has not been initialized");
    return *slot;
}
template<typename T>
std::shared_ptr<T>& lateinit(std::shared_ptr<T>& value, const char* name) {
    if (!value) throw UninitializedPropertyAccessException(std::string("lateinit property ") + name + " has not been initialized");
    return value;
}
template<typename T>
const std::shared_ptr<T>& lateinit(const std::shared_ptr<T>& value, const char* name) {
    if (!value) throw UninitializedPropertyAccessException(std::string("lateinit property ") + name + " has not been initialized");
    return value;
}
template<typename T>
T& lateinit(T& value, const char*) { return value; }

// deref: the object behind a reference, or a value as it is - what a destructuring reads its components off.
template<typename T> T& deref(T& value) { return value; }
template<typename T> const T& deref(const T& value) { return value; }
template<typename T> T& deref(const std::shared_ptr<T>& pointer) { return *pointer; }
inline std::string toString(const Null&) { return "null"; }

// Kotlin stringification where the generic ostream form answers wrong: a Boolean is the word
// ("true"/"false", not 1/0), and a nullable prints its value or "null" — std::optional has no
// operator<< at all, so without these a stringified nullable was a COMPILE error.
inline std::string toString(bool value) {
    return value ? "true" : "false";
}

inline std::string toString(std::nullopt_t) {
    return "null";
}

// A Kotlin object REFERENCE (user classes emit as std::shared_ptr): null prints "null", a
// pointee with a toString() answers it, and anything else identifies itself by type and
// address — Kotlin's Any.toString shape. Without this overload a '$dog' template would print
// a raw address with exit 0, which is exactly the silent-wrong output the reference model
// exists to prevent. Declared BEFORE the std::optional overload so a nullable reference
// (optional<shared_ptr<T>>) finds it at template-definition lookup.
template<typename T>
std::string toString(const std::shared_ptr<T>& p) {
    if (!p) return "null";
    // Non-const probe: emitted member functions (KtRoot::toString included) are non-const.
    if constexpr (requires(T& t) { { t.toString() } -> std::convertible_to<std::string>; }) {
        return p->toString();
    } else {
        std::ostringstream oss;
        oss << typeid(*p).name() << "@" << p.get();
        return oss.str();
    }
}

// Kotlin's toString of a range or progression: `1..4`, `1..9 step 4`, `10 downTo 1 step 3` (an IntRange's last is its
// inclusive bound, so `1 until 5` prints `1..4`).
template<typename T>
struct Range;
template<typename T>
std::string toString(const Range<T>& r);

template<typename T>
std::string toString(const std::optional<T>& value) {
    return value.has_value() ? toString(*value) : "null";
}

// Kotlin's toString for the collections and tuples the generic ostream form cannot print: a list or a set as
// "[1, 2]", a map as "{a=1}", a Pair as "(a, 1)" and a Triple as "(a, 1, true)". Declared together before any is
// defined, so each finds the others for its elements whatever their nesting.
template<typename T>
class List;
template<typename T>
class LinkedSet;
template<typename T>
class Collection;
template<typename A, typename B>
std::string toString(const std::pair<A, B>& p);
template<typename... Ts>
std::string toString(const std::tuple<Ts...>& t);
template<typename T>
std::string toString(const List<T>& xs);
template<typename T>
std::string toString(const LinkedSet<T>& xs);
template<typename K, typename V>
std::string toString(const LinkedMap<K, V>& m);

template<typename A, typename B>
std::string toString(const std::pair<A, B>& p) {
    return "(" + toString(p.first) + ", " + toString(p.second) + ")";
}

// Kotlin's Triple: first, second and third by name, as a Pair's are (a std::tuple has no such members, and
// `t.third` did not compile).
template<typename A, typename B, typename C>
struct Triple {
    A first;
    B second;
    C third;
    // Kotlin's equality of each value (a data class's own equals, where `==` on its reference compared identities).
    bool operator==(const Triple& other) const { return eq(first, other.first) && eq(second, other.second) && eq(third, other.third); }
    bool operator!=(const Triple& other) const { return !(*this == other); }
};
template<typename A, typename B, typename C>
Triple<std::decay_t<A>, std::decay_t<B>, std::decay_t<C>> makeTriple(A&& a, B&& b, C&& c) {
    return Triple<std::decay_t<A>, std::decay_t<B>, std::decay_t<C>>{std::forward<A>(a), std::forward<B>(b), std::forward<C>(c)};
}
template<typename A, typename B, typename C>
std::string toString(const Triple<A, B, C>& t) {
    return "(" + toString(t.first) + ", " + toString(t.second) + ", " + toString(t.third) + ")";
}

template<typename... Ts>
std::string toString(const std::tuple<Ts...>& t) {
    std::string out = "(";
    bool first = true;
    std::apply(
        [&](const auto&... parts) {
            ((out += (first ? "" : ", ") + toString(parts), first = false), ...);
        },
        t);
    return out + ")";
}

template<typename C>
std::string elementsToString(const C& xs) {
    std::string out = "[";
    bool first = true;
    for (const auto& x : xs) {
        if (!first) out += ", ";
        out += toString(x);
        first = false;
    }
    return out + "]";
}

template<typename T>
std::string toString(const List<T>& xs) {
    return elementsToString(xs);
}

template<typename T>
std::string toString(const LinkedSet<T>& xs) {
    return elementsToString(xs);
}

template<typename K, typename V>
std::string toString(const LinkedMap<K, V>& m) {
    std::string out = "{";
    bool first = true;
    for (const auto& entry : m) {
        if (!first) out += ", ";
        out += toString(entry.first) + "=" + toString(entry.second);
        first = false;
    }
    return out + "}";
}

// println/print for references route through toString — std::ostream has no operator<< for
// shared_ptr pointees, and printing the pointer's address would be silently wrong anyway.
template<typename T>
void println(const std::shared_ptr<T>& value) {
    std::cout << toString(value) << '\n';
}

template<typename T>
void print(const std::shared_ptr<T>& value) {
    std::cout << toString(value);
}

// ---------------------------------------------------------------------------
// Reference equality and ordering — Kotlin's ==/!= and </<=/>/>= on objects.
//
// Kotlin `a == b` is `a?.equals(b) ?: (b === null)`: structural when the class declares an
// equals, identity (Any.equals) otherwise. The shared_ptr overload mirrors that split:
// a declared `equals` member (its emitted face takes the reference) wins, then a pointee
// operator== (the emitted face of a value class's equality), then pointer identity.
// The generic overload keeps plain values (numbers, strings, data-class values) on their
// native operator== when only one operand side of a comparison classifies as a reference.
// ---------------------------------------------------------------------------

template<typename A, typename B>
bool eq(const A& a, const B& b) {
    // Values of types C++ cannot compare are values of unrelated types, which Kotlin's `==` answers false for (a set
    // beside an Int in a List<Any>).
    if constexpr (requires { a == b; }) {
        return a == b;
    } else {
        return false;
    }
}

template<typename A, typename B>
bool eq(const std::shared_ptr<A>& a, const std::shared_ptr<B>& b) {
    if (!a || !b) return !a && !b;
    if constexpr (requires { { a->equals(b) } -> std::convertible_to<bool>; }) {
        return a->equals(b);
    } else if constexpr (!std::is_abstract_v<A> && !std::is_abstract_v<B> && requires { { *a == *b } -> std::convertible_to<bool>; }) {
        // (An ABSTRACT pointee - an interface - has no == of its own: the one found was the conversion of both sides to
        // Any, which copies the pointee and cannot copy an abstract one. It compares by identity below.)
        return *a == *b;
    } else {
        return a.get() == b.get();
    }
}

// An entry beside a reference typed by an interface its enum implements (`labelled == Suit.HEARTS`): the reference is
// the entry's face (EnumBox), or another object. The generic overload found no == and answered false.
template<typename A, typename E>
    requires std::is_enum_v<E>
bool eq(const std::shared_ptr<A>& a, E e) {
    auto held = enumHeldOrNull<E>(a);
    return held.has_value() && *held == e;
}
template<typename E, typename B>
    requires std::is_enum_v<E>
bool eq(E e, const std::shared_ptr<B>& b) { return eq(b, e); }

template<typename A, typename B>
bool eq(const std::optional<A>& a, const std::optional<B>& b) {
    if (!a.has_value() || !b.has_value()) return a.has_value() == b.has_value();
    return eq(*a, *b);
}

template<typename A, typename B>
bool eq(const std::optional<A>& a, const B& b) {
    return a.has_value() && eq(*a, b);
}

template<typename A, typename B>
bool eq(const A& a, const std::optional<B>& b) {
    return b.has_value() && eq(a, *b);
}

// A Pair's equality is its values' (a data class's own equals, where std::pair's == compared their references).
template<typename A, typename B, typename C, typename D>
bool eq(const std::pair<A, B>& a, const std::pair<C, D>& b) {
    return eq(a.first, b.first) && eq(a.second, b.second);
}

template<typename A, typename B>
bool neq(const A& a, const B& b) {
    return !eq(a, b);
}

// ---------------------------------------------------------------------------
// Kotlin's List, MutableList, ArrayList and Array: a REFERENCE to a list, as every Kotlin collection is. Passing,
// assigning, storing or returning one shares the one list, so a change made through any name is seen through all
// of them. A std::vector is a value: every one of those copied it, and a list a function filled came back empty.
//
// Copying a List copies the reference, and so does moving one, so no name is ever left referring to nothing. A
// const List is a constant reference to a list that stays mutable, which is Kotlin's `val`, so the members that
// change the list are const members, as std::shared_ptr's operator-> is. A new list comes only from a constructor:
// the empty one, an initializer list, an iterator range, or a std::vector the list takes over.
//
// The elements live in a std::vector, except a Boolean list's. std::vector<bool> is the one specialization that does
// not hold its element type: it packs the elements into bits and answers a PROXY for each, so a read was not a value.
// `val first = flags[0]` kept a live view of the slot and changed when the slot was written, `toString(flags[0])`
// printed 1, and `for (f in flags)` did not compile, the proxy being a temporary no reference binds to. std::deque has
// no such specialization, so a Boolean list reads real bools and hands out a real `bool&`, as every other list does.
// ---------------------------------------------------------------------------
template<typename T>
struct ListStore {
    using type = std::vector<T>;
};

template<>
struct ListStore<bool> {
    using type = std::deque<bool>;
};

template<typename T>
class List {
    using Store = typename ListStore<T>::type;

public:
    using value_type = T;
    using size_type = std::size_t;
    using difference_type = std::ptrdiff_t;
    using reference = typename Store::reference;
    using const_reference = typename Store::const_reference;
    using iterator = typename Store::iterator;
    using const_iterator = iterator;
    using reverse_iterator = typename Store::reverse_iterator;

    List() : items_(std::make_shared<Store>()) {}

    List(std::initializer_list<T> elements) : items_(std::make_shared<Store>(elements)) {}

    template<std::input_iterator It>
    List(It first, It last) : items_(std::make_shared<Store>(first, last)) {}

    List(std::vector<T> items) : items_(adopt(std::move(items))) {}

    // Kotlin's read-only Collection / Iterable, viewing a SET: the set's own elements, SHARED, so the view answers
    // what the set holds as the set changes (a read-only interface never changes it). A Boolean list keeps its
    // elements in a deque where a set keeps a vector, and takes a copy.
    List(const LinkedSet<T>& set)
        requires(!std::is_same_v<T, bool>)
        : items_(set.sharedStore()) {}
    List(const LinkedSet<T>& set)
        requires(std::is_same_v<T, bool>)
        : items_(std::make_shared<Store>(set.begin(), set.end())) {}
    // And viewing a range: its values, which never change.
    List(const Range<T>& range) : items_(std::make_shared<Store>(range.begin(), range.end())) {}
    // And a map's entries read as an Iterable (Kotlin's Map.maxBy is `entries.maxBy`): each entry in order, a copy.
    template<typename K, typename V>
        requires(std::is_same_v<T, std::pair<K, V>>)
    List(const LinkedMap<K, V>& map) : items_(std::make_shared<Store>(map.begin(), map.end())) {}

    // Kotlin's List is covariant (`List<out E>`): a List of a subtype's references stands where a List of the
    // supertype's is declared, as a copy of the references.
    template<typename U>
        requires(!std::is_same_v<U, T> && std::is_convertible_v<const U&, T>)
    List(const List<U>& other) : items_(std::make_shared<Store>(other.begin(), other.end())) {}
    // And a List of an ENUM's entries where a List of an interface the enum implements is declared (the frontend types
    // `listOf(Suit.HEARTS, Suit.SPADES)` as the entries' own list): each entry as its face for the interface
    // (ktox_enum_face, which the enum's emission defines per interface, found by ADL).
    template<typename U>
        requires(std::is_enum_v<U> && IsSharedPtr<T>::value && requires(U u) { { ktox_enum_face(u, static_cast<typename T::element_type*>(nullptr)) } -> std::convertible_to<T>; })
    List(const List<U>& other) : items_(std::make_shared<Store>()) {
        for (const auto& entry : other) items_->push_back(ktox_enum_face(entry, static_cast<typename T::element_type*>(nullptr)));
    }

    List(const List&) = default;
    List(List&& other) noexcept : items_(other.items_) {}
    List& operator=(const List&) = default;
    List& operator=(List&& other) noexcept {
        items_ = other.items_;
        return *this;
    }

    iterator begin() const { return items_->begin(); }
    iterator end() const { return items_->end(); }
    reverse_iterator rbegin() const { return items_->rbegin(); }
    reverse_iterator rend() const { return items_->rend(); }
    size_type size() const { return items_->size(); }
    bool empty() const { return items_->empty(); }
    reference operator[](size_type index) const { return (*items_)[index]; }
    // Kotlin's `get(i)` by name: the bound-checked read, which throws IndexOutOfBoundsException past the end (the
    // bracket spelling is std::vector's, undefined there; see known-limitations).
    reference get(int32_t index) const {
        if (index < 0 || index >= static_cast<int32_t>(items_->size())) {
            throw IndexOutOfBoundsException("Index " + std::to_string(index) + " out of bounds for length " + std::to_string(items_->size()));
        }
        return (*items_)[static_cast<size_type>(index)];
    }
    // Kotlin's first()/last() throw NoSuchElementException on an empty list; std::vector's front() is undefined there.
    reference front() const {
        if (items_->empty()) throw NoSuchElementException("List is empty.");
        return items_->front();
    }
    reference back() const {
        if (items_->empty()) throw NoSuchElementException("List is empty.");
        return items_->back();
    }

    void push_back(const T& element) const { items_->push_back(element); }
    // Kotlin's add: a list takes every element, and answers that it changed.
    bool add(const T& element) const {
        items_->push_back(element);
        return true;
    }

    // A MutableList's (and ArrayDeque's) ends, Kotlin's: removeFirst / removeLast throw on an empty list, their OrNull
    // forms answer null.
    void addFirst(const T& element) const { items_->insert(items_->begin(), element); }
    void addLast(const T& element) const { items_->push_back(element); }
    T removeFirst() const {
        if (items_->empty()) throw NoSuchElementException("List is empty.");
        T element = items_->front();
        items_->erase(items_->begin());
        return element;
    }
    T removeLast() const {
        if (items_->empty()) throw NoSuchElementException("List is empty.");
        T element = items_->back();
        items_->pop_back();
        return element;
    }
    std::optional<T> removeFirstOrNull() const { return items_->empty() ? std::nullopt : std::optional<T>(removeFirst()); }
    std::optional<T> removeLastOrNull() const { return items_->empty() ? std::nullopt : std::optional<T>(removeLast()); }

    // Kotlin's addAll: appends every element, and answers whether any was. The range is read ONCE, and copied out first
    // so that appending a list to itself is defined; the emitted call used to spell its argument twice, which for a
    // temporary built one list per spelling and ran the range from one list's begin to another's end.
    template<typename C>
    bool addAll(const C& elements) const {
        std::vector<T> incoming(elements.begin(), elements.end());
        items_->insert(items_->end(), incoming.begin(), incoming.end());
        return !incoming.empty();
    }
    // addAll(index, elements): every element inserted at the index, in order; whether any was.
    template<typename C>
    bool addAll(int32_t index, const C& elements) const {
        if (index < 0 || static_cast<size_type>(index) > items_->size()) {
            throw IndexOutOfBoundsException("Index: " + std::to_string(index) + ", Size: " + std::to_string(items_->size()));
        }
        std::vector<T> incoming(elements.begin(), elements.end());
        items_->insert(items_->begin() + index, incoming.begin(), incoming.end());
        return !incoming.empty();
    }

    template<typename... Args>
    reference emplace_back(Args&&... args) const { return items_->emplace_back(std::forward<Args>(args)...); }

    // A deque reserves nothing: its storage grows in blocks and never moves an element.
    void reserve(size_type capacity) const {
        if constexpr (requires(Store& s) { s.reserve(capacity); }) items_->reserve(capacity);
    }
    void clear() const { items_->clear(); }
    iterator insert(iterator position, const T& element) const { return items_->insert(position, element); }

    // The range is copied out first: it may be this list's own, as in Kotlin's `xs.addAll(xs)`, and a vector
    // inserting from itself is undefined.
    template<std::input_iterator It>
    iterator insert(iterator position, It first, It last) const {
        std::vector<T> elements(first, last);
        return items_->insert(position, elements.begin(), elements.end());
    }

    // IN PLACE, as Kotlin's MutableList has them: the list every name holding it sees changes.
    void sort() const { std::stable_sort(items_->begin(), items_->end()); }
    void sortDescending() const { std::stable_sort(items_->begin(), items_->end(), [](const T& a, const T& b) { return b < a; }); }
    template<typename F>
    void sortBy(F key) const { std::stable_sort(items_->begin(), items_->end(), [&](const T& a, const T& b) { return key(a) < key(b); }); }
    template<typename F>
    void sortByDescending(F key) const { std::stable_sort(items_->begin(), items_->end(), [&](const T& a, const T& b) { return key(b) < key(a); }); }
    template<typename Cmp>
    void sortWith(Cmp compare) const { std::stable_sort(items_->begin(), items_->end(), [&](const T& a, const T& b) { return compare(a, b) < 0; }); }
    void reverse() const { std::reverse(items_->begin(), items_->end()); }
    // Kotlin's MutableList.fill: every element the value. An array's takes a range too, `fromIndex` (0-based) up to
    // `toIndex` (exclusive), which had no overload here.
    void fill(const T& value) const { std::fill(items_->begin(), items_->end(), value); }
    void fill(const T& value, int32_t fromIndex, int32_t toIndex) const {
        if (fromIndex < 0 || toIndex > static_cast<int32_t>(items_->size()) || fromIndex > toIndex) {
            throw IndexOutOfBoundsException("fromIndex: " + std::to_string(fromIndex) + ", toIndex: " +
                std::to_string(toIndex) + ", size: " + std::to_string(items_->size()));
        }
        std::fill(items_->begin() + fromIndex, items_->begin() + toIndex, value);
    }
    void fill(const T& value, int32_t fromIndex) const { fill(value, fromIndex, static_cast<int32_t>(items_->size())); }
    // removeAll by a predicate, or by a COLLECTION (Kotlin's removeAll(elements), what `xs -= ys` is).
    template<typename A>
    bool removeAll(const A& drop) const {
        const auto before = items_->size();
        if constexpr (std::is_invocable_v<A, T>) {
            items_->erase(std::remove_if(items_->begin(), items_->end(), drop), items_->end());
        } else {
            items_->erase(std::remove_if(items_->begin(), items_->end(), [&](const T& v) { return ktox::contains(drop, v); }), items_->end());
        }
        return items_->size() != before;
    }
    // retainAll by a predicate, or by a COLLECTION (Kotlin's retainAll(elements): keep what it contains).
    template<typename A>
    bool retainAll(const A& keep) const {
        const auto before = items_->size();
        if constexpr (std::is_invocable_v<A, T>) {
            items_->erase(std::remove_if(items_->begin(), items_->end(), [&](const T& v) { return !keep(v); }), items_->end());
        } else {
            items_->erase(std::remove_if(items_->begin(), items_->end(), [&](const T& v) { return !ktox::contains(keep, v); }), items_->end());
        }
        return items_->size() != before;
    }
    // The JVM's own names for these, which a Kotlin program on the JVM calls too: removeIf (a predicate's removeAll) and
    // replaceAll (each element replaced by what the operator answers for it).
    template<typename F>
    bool removeIf(F predicate) const { return removeAll(predicate); }
    template<typename F>
    void replaceAll(F op) const {
        for (auto& v : *items_) v = op(v);
    }
    iterator erase(iterator position) const { return items_->erase(position); }
    iterator erase(iterator first, iterator last) const { return items_->erase(first, last); }

    // Kotlin's add(index, element).
    void add(int32_t index, const T& element) const { items_->insert(items_->begin() + index, element); }

    // Kotlin's List equality: the same elements in the same order, each pair compared with Kotlin's `==`, so a
    // data-class element compares by value. std::vector's == compared shared_ptr elements by address.
    friend bool operator==(const List& a, const List& b) {
        if (a.size() != b.size()) return false;
        for (size_type i = 0; i < a.size(); ++i) {
            if (!eq(a[i], b[i])) return false;
        }
        return true;
    }

private:
    // A std::vector the list takes over: moved in when that is the store, copied element by element when it is not.
    static std::shared_ptr<Store> adopt(std::vector<T>&& items) {
        if constexpr (std::is_same_v<Store, std::vector<T>>) {
            return std::make_shared<Store>(std::move(items));
        } else {
            return std::make_shared<Store>(items.begin(), items.end());
        }
    }

    std::shared_ptr<Store> items_;
};

// ---------------------------------------------------------------------------
// Kotlin's Set: one of each element, iterated in the order each was first added. setOf, mutableSetOf and
// linkedSetOf build a LinkedHashSet, and a HashSet's iteration order is unspecified, so insertion order is
// a faithful answer for every Kotlin Set. Membership is Kotlin's `==`, through eq: a data class compares by
// value and any other class by identity, as Kotlin's Set does. That is a linear search, correct for every
// element type; a hashed index for types whose std::hash agrees with eq is an optimisation for later.
//
// push_back is add under the name the container helpers append with (filter, plus, minus), so what they
// build from a set stays a set.
//
// A LinkedSet is a reference, as List is: every copy, and every move, shares the one set, so a set a function fills
// is the caller's set, and the members that change it are const members. Its elements stay read-only in place:
// reassigning one could make two of them equal.
// ---------------------------------------------------------------------------
template<typename T>
class LinkedSet {
public:
    using value_type = T;
    using const_iterator = typename std::vector<T>::const_iterator;
    using iterator = const_iterator;
    using size_type = std::size_t;

    LinkedSet() = default;

    LinkedSet(std::initializer_list<T> elements) {
        for (const auto& element : elements) push_back(element);
    }

    template<std::input_iterator It>
    LinkedSet(It first, It last) {
        for (; first != last; ++first) push_back(*first);
    }

    LinkedSet(const LinkedSet&) = default;
    LinkedSet(LinkedSet&& other) noexcept : items_(other.items_), order_(other.order_) {}
    // Kotlin's Set is covariant (`Set<out E>`): a Set of a subtype's references, or of the non-null elements, stands
    // where a Set of the supertype's or of the nullable ones is declared, as a copy (as a List does).
    template<typename U>
        requires(!std::is_same_v<U, T> && std::is_convertible_v<const U&, T>)
    LinkedSet(const LinkedSet<U>& other) {
        for (const auto& element : other) add(element);
    }
    // And a Set of an enum's entries where one of an interface the enum implements is declared: each as its face (as a
    // List does).
    template<typename U>
        requires(std::is_enum_v<U> && IsSharedPtr<T>::value && requires(U u) { { ktox_enum_face(u, static_cast<typename T::element_type*>(nullptr)) } -> std::convertible_to<T>; })
    LinkedSet(const LinkedSet<U>& other) {
        for (const auto& entry : other) add(ktox_enum_face(entry, static_cast<typename T::element_type*>(nullptr)));
    }
    LinkedSet& operator=(const LinkedSet&) = default;
    LinkedSet& operator=(LinkedSet&& other) noexcept {
        items_ = other.items_;
        order_ = other.order_;
        return *this;
    }

    // Kotlin's add: false, and no change, when an equal element is already there.
    bool add(const T& element) const { return push_back(element); }

    // Kotlin's addAll: true when any element was new.
    template<typename C>
    bool addAll(const C& elements) const {
        bool changed = false;
        for (const auto& element : elements) changed = push_back(element) || changed;
        return changed;
    }

    bool push_back(const T& element) const {
        if (!order_) {
            if (contains(element)) return false;
            items_->push_back(element);
            return true;
        }
        // A SORTED set: the element goes after every element its comparer puts below it, and one the comparer
        // cannot tell from it is already there (Kotlin's TreeSet holds one of what its comparator calls equal).
        auto at = std::lower_bound(items_->begin(), items_->end(), element, [&](const T& a, const T& b) { return (*order_)(a, b) < 0; });
        if (at != items_->end() && (*order_)(*at, element) == 0) return false;
        items_->insert(at, element);
        return true;
    }

    bool remove(const T& element) const {
        for (auto it = items_->begin(); it != items_->end(); ++it) {
            if (same(*it, element)) {
                items_->erase(it);
                return true;
            }
        }
        return false;
    }

    // The JVM's removeIf: a predicate's removeAll.
    template<typename F>
    bool removeIf(F predicate) const { return removeAll(predicate); }
    // removeAll / retainAll by a predicate, or by a COLLECTION, as Kotlin's MutableSet has them.
    template<typename A>
    bool removeAll(const A& drop) const {
        const auto before = items_->size();
        if constexpr (std::is_invocable_v<A, T>) {
            items_->erase(std::remove_if(items_->begin(), items_->end(), [&](const T& v) { return drop(v); }), items_->end());
        } else {
            items_->erase(std::remove_if(items_->begin(), items_->end(), [&](const T& v) { return ktox::contains(drop, v); }), items_->end());
        }
        return items_->size() != before;
    }
    template<typename A>
    bool retainAll(const A& keep) const {
        const auto before = items_->size();
        if constexpr (std::is_invocable_v<A, T>) {
            items_->erase(std::remove_if(items_->begin(), items_->end(), [&](const T& v) { return !keep(v); }), items_->end());
        } else {
            items_->erase(std::remove_if(items_->begin(), items_->end(), [&](const T& v) { return !ktox::contains(keep, v); }), items_->end());
        }
        return items_->size() != before;
    }

    bool contains(const T& element) const {
        for (const auto& item : *items_) {
            if (same(item, element)) return true;
        }
        return false;
    }

    size_type size() const { return items_->size(); }
    bool empty() const { return items_->empty(); }
    void clear() const { items_->clear(); }
    const_iterator begin() const { return items_->cbegin(); }
    const_iterator end() const { return items_->cend(); }
    const T& front() const {
        if (items_->empty()) throw NoSuchElementException("List is empty.");
        return items_->front();
    }
    const T& back() const {
        if (items_->empty()) throw NoSuchElementException("List is empty.");
        return items_->back();
    }

    // Kotlin's Set equality: the same elements, in any order.
    friend bool operator==(const LinkedSet& a, const LinkedSet& b) {
        if (a.size() != b.size()) return false;
        for (const auto& item : a) {
            if (!b.contains(item)) return false;
        }
        return true;
    }

    // The elements themselves, for a read-only Collection's view of the set (List's constructor from a set).
    const std::shared_ptr<std::vector<T>>& sharedStore() const { return items_; }

    // Kotlin's SortedSet / TreeSet (sortedSetOf, toSortedSet, TreeSet(...)): this set, kept in the order [comparator]
    // gives its elements - on every add, for the set's whole life, as lua's and JS's runtimes keep theirs. It is the
    // same type as every other set, so every helper takes it; a copy made of it (`+`, `-`, toSet, toMutableSet) starts
    // a store of its own with no ordering: Kotlin's LinkedHashSet copy, in the sorted order of the moment. Ordered when
    // empty, by the factories below.
    template<typename F>
    LinkedSet& orderBy(F comparator) {
        order_ = std::make_shared<const std::function<int32_t(const T&, const T&)>>(std::move(comparator));
        return *this;
    }

    /** Whether this set is sorted, and by what: the comparer on its shared store, or none. */
    const std::shared_ptr<const std::function<int32_t(const T&, const T&)>>& order() const { return order_; }

private:
    /** Membership's equality: the comparer's 0 in a sorted set, Kotlin's `==` otherwise. */
    bool same(const T& a, const T& b) const { return order_ ? (*order_)(a, b) == 0 : eq(a, b); }

    // Every constructor but a copy or a move starts a new, empty set.
    std::shared_ptr<std::vector<T>> items_ = std::make_shared<std::vector<T>>();
    // A sorted set's ordering, shared with its copies as the elements are; none for an insertion-ordered set.
    std::shared_ptr<const std::function<int32_t(const T&, const T&)>> order_;
};

template<typename It>
LinkedSet(It, It) -> LinkedSet<std::remove_cvref_t<decltype(*std::declval<It>())>>;

// compareValues (defined with the comparator factories, below): natural order, which a sorted set or map made with no
// comparer of its own keeps its elements in. Declared ahead for the factories here; the call in them is resolved where
// they are instantiated.
template<typename T>
int32_t compareValues(const T& a, const T& b);

// Kotlin's sortedSetOf / toSortedSet / TreeSet(...): a LinkedSet ordered by the comparator given, or naturally.
template<typename T>
LinkedSet<T> sortedSet() {
    return LinkedSet<T>().orderBy([](const T& a, const T& b) -> int32_t { return compareValues(a, b); });
}

template<typename T, typename F>
LinkedSet<T> sortedSet(F comparator) {
    return LinkedSet<T>().orderBy(std::move(comparator));
}

template<typename T>
LinkedSet<T> sortedSetOf(std::initializer_list<T> elements) {
    LinkedSet<T> set = sortedSet<T>();
    for (const auto& element : elements) set.add(element);
    return set;
}

template<typename T, typename F>
LinkedSet<T> sortedSetOf(F comparator, std::initializer_list<T> elements) {
    LinkedSet<T> set = sortedSet<T>(std::move(comparator));
    for (const auto& element : elements) set.add(element);
    return set;
}

template<typename C>
auto toSortedSet(const C& elements) {
    using T = std::remove_cvref_t<decltype(*elements.begin())>;
    LinkedSet<T> set = sortedSet<T>();
    for (const auto& element : elements) set.add(element);
    return set;
}

template<typename C, typename F>
auto toSortedSetWith(const C& elements, F comparator) {
    using T = std::remove_cvref_t<decltype(*elements.begin())>;
    LinkedSet<T> set = sortedSet<T>(std::move(comparator));
    for (const auto& element : elements) set.add(element);
    return set;
}

// `TreeSet(sortedSource)`: the copy keeps the source's comparer; of a set that has none, natural order.
template<typename T>
LinkedSet<T> sortedCopyOfSet(const LinkedSet<T>& source) {
    LinkedSet<T> set = sortedSet<T>();
    if (source.order()) {
        auto order = source.order();
        set.orderBy([order](const T& a, const T& b) -> int32_t { return (*order)(a, b); });
    }
    for (const auto& element : source) set.add(element);
    return set;
}

template<typename T, typename U>
bool contains(const LinkedSet<T>& set, const U& element) {
    return set.contains(element);
}

// A Kotlin Comparator answers an INT — negative when a comes first, 0 when the two tie — while std::sort wants a
// strict-weak "is a less than b". Handed the comparator itself, the sort read every non-zero answer as "less",
// including the 1 that says a comes SECOND, and ordered by neither: `listOf(5, 1, 4).sortedWith { a, b -> a.compareTo(b) }`
// answered 4, 1, 5. (A predicate that says both a < b and b < a is also not a strict weak ordering, which std::sort
// requires of what it is given.)
template<typename F>
auto asLess(F comparator) {
    return [comparator](const auto& a, const auto& b) { return comparator(a, b) < 0; };
}

// Kotlin's sorted and sortedWith on a Set answer a List.
template<typename T>
List<T> sorted(const LinkedSet<T>& set) {
    List<T> items(set.begin(), set.end());
    std::stable_sort(items.begin(), items.end());
    return items;
}

template<typename T, typename F>
List<T> sortedWith(const LinkedSet<T>& set, F comparator) {
    List<T> items(set.begin(), set.end());
    std::stable_sort(items.begin(), items.end(), asLess(comparator));
    return items;
}

// Kotlin's toSet, toMutableSet and toHashSet: the first of each element, in encounter order. The container
// arrives once. An emitted `LinkedSet(receiver.begin(), receiver.end())` spelled a temporary receiver twice,
// which built two containers and walked from the first one's begin to the second one's end.
template<typename C>
auto toSet(const C& elements) {
    using T = std::remove_cvref_t<decltype(*elements.begin())>;
    return LinkedSet<T>(elements.begin(), elements.end());
}

// ---------------------------------------------------------------------------
// Kotlin's Map, MutableMap, HashMap and LinkedHashMap: a REFERENCE to one map whose entries iterate in the order
// their keys were first put. mapOf, mutableMapOf and linkedMapOf build a LinkedHashMap, and a HashMap's order is
// unspecified, so insertion order is a faithful answer for every Kotlin Map. Copies and moves share the one map, as
// List's do, and the members that change it are const members. Keys are found through eq, Kotlin's `==`: a
// data-class key compares by value and any other class by identity. That is a linear search, correct for every key
// type, as LinkedSet's is.
// ---------------------------------------------------------------------------
template<typename K, typename V>
class LinkedMap {
public:
    using key_type = K;
    using mapped_type = V;
    using value_type = std::pair<K, V>;
    using size_type = std::size_t;
    using iterator = typename std::vector<value_type>::iterator;
    using const_iterator = iterator;

    LinkedMap() = default;

    LinkedMap(std::initializer_list<value_type> entries) {
        for (const auto& entry : entries) push_back(entry);
    }

    template<std::input_iterator It>
    LinkedMap(It first, It last) {
        for (; first != last; ++first) push_back(*first);
    }

    LinkedMap(const LinkedMap&) = default;
    LinkedMap(LinkedMap&& other) noexcept : entries_(other.entries_), order_(other.order_) {}
    LinkedMap& operator=(const LinkedMap&) = default;
    LinkedMap& operator=(LinkedMap&& other) noexcept {
        entries_ = other.entries_;
        return *this;
    }

    iterator begin() const { return entries_->begin(); }
    iterator end() const { return entries_->end(); }
    // `entries.first()` / `entries.last()`: the first and the last entry in insertion order, or Kotlin's
    // NoSuchElementException when there is none.
    const value_type& front() const {
        if (entries_->empty()) throw NoSuchElementException("Collection is empty.");
        return entries_->front();
    }
    const value_type& back() const {
        if (entries_->empty()) throw NoSuchElementException("Collection is empty.");
        return entries_->back();
    }
    size_type size() const { return entries_->size(); }
    bool empty() const { return entries_->empty(); }
    void clear() const { entries_->clear(); }

    template<typename Key>
    iterator find(const Key& key) const {
        for (auto it = entries_->begin(); it != entries_->end(); ++it) {
            if (same(it->first, key)) return it;
        }
        return entries_->end();
    }

    template<typename Key>
    size_type count(const Key& key) const { return find(key) == end() ? 0 : 1; }

    // The value under key, first put as a default V when the key is new: the face `m[k] = v` writes through.
    template<typename Key>
    V& operator[](const Key& key) const {
        auto it = find(key);
        if (it != end()) return it->second;
        auto at = entries_->emplace(place(K(key)), K(key), V{});
        return at->second;
    }

    // Puts each entry whose key is new and keeps the value of a key already there, as std::unordered_map's insert
    // does. The entries are copied out first, since they may be this map's own.
    template<std::input_iterator It>
    void insert(It first, It last) const {
        std::vector<value_type> incoming(first, last);
        for (const auto& entry : incoming) {
            if (find(entry.first) == end()) entries_->insert(place(entry.first), entry);
        }
    }

    // Kotlin's putAll: puts every entry, REPLACING the value of a key the map already holds (and keeping that key's
    // place). std::unordered_map's insert keeps the existing value instead, which is the answer this used to give.
    // The entries are read ONCE, copied out first, since they may be this map's own.
    template<typename M>
    void putAll(const M& entries) const {
        std::vector<value_type> incoming(entries.begin(), entries.end());
        for (const auto& entry : incoming) push_back(entry);
    }

    // Kotlin's put: the value the key held before, or null when the key is new - which then takes the last place. The
    // `m[k] = v` face answered the value it put.
    template<typename Key, typename Value>
    OrNull<V> put(const Key& key, const Value& value) const {
        auto it = find(key);
        if (it != end()) {
            OrNull<V> previous = it->second;
            it->second = value;
            return previous;
        }
        entries_->emplace(place(K(key)), K(key), V(value));
        return std::nullopt;
    }

    // Puts the entry, replacing the value of a key already there: how the container helpers add to a map.
    void push_back(const value_type& entry) const {
        auto it = find(entry.first);
        if (it != end()) {
            it->second = entry.second;
        } else {
            entries_->insert(place(entry.first), entry);
        }
    }

    template<typename Key>
    size_type erase(const Key& key) const {
        auto it = find(key);
        if (it == end()) return 0;
        entries_->erase(it);
        return 1;
    }

    // Kotlin's Map equality: the same keys, each with an equal value, in any order.
    friend bool operator==(const LinkedMap& a, const LinkedMap& b) {
        if (a.size() != b.size()) return false;
        for (const auto& [key, value] : a) {
            auto it = b.find(key);
            if (it == b.end() || !eq(it->second, value)) return false;
        }
        return true;
    }

    // Kotlin's SortedMap / TreeMap (sortedMapOf, toSortedMap, TreeMap(...)): this map, its keys kept in the order
    // [comparator] gives them on every put, and a key the comparer cannot tell from one held is that key. The same type
    // as every other map, so every helper takes it; a copy of it (`+`, `-`, toMap, toMutableMap) starts a store with
    // no ordering: Kotlin's LinkedHashMap copy, in the sorted order of the moment. Ordered when empty, by the factories.
    template<typename F>
    LinkedMap& orderBy(F comparator) {
        order_ = std::make_shared<const std::function<int32_t(const K&, const K&)>>(std::move(comparator));
        return *this;
    }

    /** Whether this map is sorted, and by what: the comparer over keys on its shared store, or none. */
    const std::shared_ptr<const std::function<int32_t(const K&, const K&)>>& order() const { return order_; }

private:
    /** A key lookup's equality: the comparer's 0 in a sorted map, Kotlin's `==` otherwise. */
    template<typename Key>
    bool same(const K& held, const Key& key) const { return order_ ? (*order_)(held, K(key)) == 0 : eq(held, key); }

    /** Where a NEW key's entry goes: after every key the comparer puts below it in a sorted map, last otherwise. */
    iterator place(const K& key) const {
        if (!order_) return entries_->end();
        return std::lower_bound(entries_->begin(), entries_->end(), key, [&](const value_type& entry, const K& k) { return (*order_)(entry.first, k) < 0; });
    }

    // Every constructor but a copy or a move starts a new, empty map.
    std::shared_ptr<std::vector<value_type>> entries_ = std::make_shared<std::vector<value_type>>();
    // A sorted map's ordering over its keys, shared with its copies as the entries are; none for an insertion-ordered map.
    std::shared_ptr<const std::function<int32_t(const K&, const K&)>> order_;
};

template<typename K, typename V>
LinkedMap(std::initializer_list<std::pair<K, V>>) -> LinkedMap<K, V>;

// Kotlin's sortedMapOf / toSortedMap / TreeMap(...): a LinkedMap ordered over its keys by the comparator given, or naturally.
template<typename K, typename V>
LinkedMap<K, V> sortedMap() {
    return LinkedMap<K, V>().orderBy([](const K& a, const K& b) -> int32_t { return compareValues(a, b); });
}

template<typename K, typename V, typename F>
LinkedMap<K, V> sortedMap(F comparator) {
    return LinkedMap<K, V>().orderBy(std::move(comparator));
}

template<typename K, typename V>
LinkedMap<K, V> sortedMapOf(std::initializer_list<std::pair<K, V>> entries) {
    LinkedMap<K, V> map = sortedMap<K, V>();
    for (const auto& entry : entries) map.push_back(entry);
    return map;
}

template<typename K, typename V, typename F>
LinkedMap<K, V> sortedMapOf(F comparator, std::initializer_list<std::pair<K, V>> entries) {
    LinkedMap<K, V> map = sortedMap<K, V>(std::move(comparator));
    for (const auto& entry : entries) map.push_back(entry);
    return map;
}

template<typename M>
auto toSortedMap(const M& source) {
    using K = std::remove_cvref_t<decltype(source.begin()->first)>;
    using V = std::remove_cvref_t<decltype(source.begin()->second)>;
    LinkedMap<K, V> map = sortedMap<K, V>();
    for (const auto& entry : source) map.push_back(entry);
    return map;
}

template<typename M, typename F>
auto toSortedMapWith(const M& source, F comparator) {
    using K = std::remove_cvref_t<decltype(source.begin()->first)>;
    using V = std::remove_cvref_t<decltype(source.begin()->second)>;
    LinkedMap<K, V> map = sortedMap<K, V>(std::move(comparator));
    for (const auto& entry : source) map.push_back(entry);
    return map;
}

// `TreeMap(sortedSource)`: the copy keeps the source's comparer; of a map that has none, natural order.
template<typename K, typename V>
LinkedMap<K, V> sortedCopyOfMap(const LinkedMap<K, V>& source) {
    LinkedMap<K, V> map = sortedMap<K, V>();
    if (source.order()) {
        auto order = source.order();
        map.orderBy([order](const K& a, const K& b) -> int32_t { return (*order)(a, b); });
    }
    for (const auto& entry : source) map.push_back(entry);
    return map;
}

// Kotlin's `m[k]` and `m.get(k)`: the value under the key, or null when the map does not hold it. operator[] PUTS a
// default under a missing key and answers that (std::unordered_map's does the same), which is a read that changes
// the map and answers 0 where Kotlin answers null. The WRITE faces (`m[k] = v`, `m[k] += 1`) keep operator[].
template<typename T>
struct isOptional : std::false_type {};
template<typename T>
struct isOptional<std::optional<T>> : std::true_type {};

// Kotlin's Map<K, V>.get: the value, or null for an absent key. For a NULLABLE value type the answer is V? itself -
// one null for an absent key and for a stored null, as Kotlin has one - where a nested optional told the two apart
// and `m["a"] == null` was false for the null the map held.
template<typename K, typename V, typename Key>
auto get(const LinkedMap<K, V>& map, const Key& key) {
    auto it = map.find(key);
    if constexpr (isOptional<V>::value) {
        if (it == map.end()) return V(std::nullopt);
        return it->second;
    } else {
        if (it == map.end()) return std::optional<V>(std::nullopt);
        return std::optional<V>(it->second);
    }
}

// Kotlin's MutableMap.remove(key): takes the entry out and answers the value it held, or null when the map held no
// such key. erase() alone answers how many entries went, which is not what the call reads.
template<typename K, typename V, typename Key>
std::optional<V> removeKey(const LinkedMap<K, V>& map, const Key& key) {
    auto it = map.find(key);
    if (it == map.end()) return std::nullopt;
    V held = it->second;
    map.erase(key);
    return held;
}

// Kotlin's getOrPut: the value under the key, or the block's value PUT under it and answered. The miss is written
// through push_back, the map's own writer — operator[] would first insert a default V just to read it, and the block
// must not run for a key the map already holds.
template<typename K, typename V, typename Key, typename F>
V getOrPut(const LinkedMap<K, V>& map, const Key& key, F defaultBlock) {
    auto it = map.find(key);
    if (it != map.end()) return it->second;
    V computed = defaultBlock();
    map.push_back(typename LinkedMap<K, V>::value_type(K(key), computed));
    return computed;
}

// Kotlin's MutableMap.putIfAbsent: writes only when the key is absent, answering the PREVIOUS value — null when it
// wrote. The value a key already holds is kept, so this is not push_back, which replaces it.
template<typename K, typename V, typename Key>
std::optional<V> putIfAbsent(const LinkedMap<K, V>& map, const Key& key, const V& value) {
    auto it = map.find(key);
    if (it != map.end()) return it->second;
    map.push_back(typename LinkedMap<K, V>::value_type(K(key), value));
    return std::nullopt;
}

// Kotlin's Map.getValue: the value under the key, and LOUD when the map holds no such key (Kotlin throws
// NoSuchElementException). `ktox::get` answers null there — a different call, and the wrong answer for this one.
template<typename K, typename V, typename Key>
V getValue(const LinkedMap<K, V>& map, const Key& key) {
    auto it = map.find(key);
    if (it == map.end()) throw NoSuchElementException("Key is missing in the map.");
    return it->second;
}

// Kotlin's set algebra: union, intersect and subtract. All three answer a SET — deduped, in the RECEIVER's encounter
// order — so a concat would answer four elements where Kotlin answers three. LinkedSet::add already drops an element
// equal (through eq) to one it holds, so the dedupe is the set's own. Named `setUnion` and friends because `union` is
// a C++ keyword: spelling the emission `union(a, b)` did not even parse.
template<typename C, typename D>
auto setUnion(const C& a, const D& b) {
    LinkedSet<typename C::value_type> result;
    for (const auto& element : a) result.add(element);
    for (const auto& element : b) result.add(element);
    return result;
}

// The receiver's elements that the other collection also holds, each once.
template<typename C, typename D>
auto setIntersect(const C& a, const D& b) {
    LinkedSet<typename C::value_type> result;
    for (const auto& element : a) {
        if (contains(b, element)) result.add(element);
    }
    return result;
}

// The receiver's elements that the other collection does NOT hold, each once.
template<typename C, typename D>
auto setSubtract(const C& a, const D& b) {
    LinkedSet<typename C::value_type> result;
    for (const auto& element : a) {
        if (!contains(b, element)) result.add(element);
    }
    return result;
}

// Kotlin's containsAll: every element of the argument is present in the receiver. Equality is Kotlin's, through the
// eq that `contains` walks with, so a data-class element is found by value rather than by address.
template<typename C, typename D>
bool containsAll(const C& container, const D& elements) {
    for (const auto& element : elements) {
        if (!contains(container, element)) return false;
    }
    return true;
}

// Kotlin </<=/>/>= on objects dereference: a declared compareTo (its emitted face takes the
// reference) decides, else the pointee's operator<. There is NO identity fallback — ordering
// by address is never Kotlin, so a class without compareTo fails the C++ compile loudly here.
template<typename A, typename B>
bool lt(const std::shared_ptr<A>& a, const std::shared_ptr<B>& b) {
    if constexpr (requires { { a->compareTo(b) } -> std::convertible_to<int32_t>; }) {
        return a->compareTo(b) < 0;
    } else {
        return *a < *b;
    }
}

template<typename A, typename B>
bool le(const std::shared_ptr<A>& a, const std::shared_ptr<B>& b) {
    if constexpr (requires { { a->compareTo(b) } -> std::convertible_to<int32_t>; }) {
        return a->compareTo(b) <= 0;
    } else {
        return *a <= *b;
    }
}

template<typename A, typename B>
bool gt(const std::shared_ptr<A>& a, const std::shared_ptr<B>& b) {
    return lt(b, a);
}

template<typename A, typename B>
bool ge(const std::shared_ptr<A>& a, const std::shared_ptr<B>& b) {
    return le(b, a);
}

// ---------------------------------------------------------------------------
// Reference casts — Kotlin is / as / as? on objects.
// ---------------------------------------------------------------------------

// Kotlin `x is T` on a reference: a null reference is never an instance.
template<typename T, typename U>
bool isInstance(const std::shared_ptr<U>& p) {
    return p && std::dynamic_pointer_cast<T>(p) != nullptr;
}

// Kotlin `x as T` on a reference: checked, throwing like Kotlin's ClassCastException.
// (std::static_pointer_cast would answer a well-typed pointer to the WRONG object with
// exit 0 — the checked form is the only sound rendering.)
template<typename T, typename U>
std::shared_ptr<T> cast(const std::shared_ptr<U>& p) {
    if (!p) throw NullPointerException("null cannot be cast to a non-null type");
    auto r = std::dynamic_pointer_cast<T>(p);
    if (!r) throw ClassCastException("the value is not of the requested type");
    return r;
}

// Kotlin `x as? T` on a reference: null (std::nullopt) instead of throwing.
template<typename T, typename U>
std::optional<std::shared_ptr<T>> safeCast(const std::shared_ptr<U>& p) {
    auto r = p ? std::dynamic_pointer_cast<T>(p) : nullptr;
    if (!r) return std::nullopt;
    return std::optional<std::shared_ptr<T>>{std::move(r)};
}

// Kotlin `x as E` on a reference, E an enum: the entry, or Kotlin's exception (the box: EnumBox, declared with the roots).
template <typename E, typename U>
E enumHeld(const std::shared_ptr<U>& p) {
    if (!p) throw NullPointerException("null cannot be cast to a non-null type");
    auto box = std::dynamic_pointer_cast<EnumBox<E>>(p);
    if (!box) throw ClassCastException("the value is not of the requested type");
    return box->value;
}
template <typename E, typename U>
E enumHeld(const std::optional<std::shared_ptr<U>>& p) {
    if (!p.has_value()) throw NullPointerException("null cannot be cast to a non-null type");
    return enumHeld<E>(*p);
}

struct NumberCheck;  // the Number check's tag, declared with the boxes below

// `filterIsInstance<T>()`: the elements that ARE a T. A reference element by dynamic cast (a null is none); a value
// element by its type, which is fixed for the whole list.
template<typename T, typename C>
auto filterIsInstance(const C& container) {
    using E = std::decay_t<decltype(*container.begin())>;
    if constexpr (IsSharedPtr<E>::value) {
        if constexpr (std::is_enum_v<T>) {
            // The entries of the enum T among references typed by an interface the enum implements: each by its face.
            List<T> result;
            for (const auto& element : container) {
                if (auto held = enumHeldOrNull<T>(element)) result.push_back(*held);
            }
            return result;
        } else {
            List<std::shared_ptr<T>> result;
            for (const auto& element : container) {
                if (auto cast = std::dynamic_pointer_cast<T>(element)) result.push_back(cast);
            }
            return result;
        }
    } else {
        if constexpr ((std::is_same_v<E, Any> || std::is_same_v<E, std::optional<Any>>) && std::is_same_v<T, NumberCheck>) {
            // The boxed elements that hold a Number, kept as the boxes they are (a `List<Number>` holds Any here).
            List<Any> result;
            for (const auto& element : container) {
                if (isA<NumberCheck>(element)) result.push_back(unwrap(element));
            }
            return result;
        } else {
            List<T> result;
            if constexpr (std::is_same_v<E, T>) {
                for (const auto& element : container) result.push_back(element);
            } else if constexpr (std::is_same_v<E, Any> || std::is_same_v<E, std::optional<Any>>) {
                // A boxed element (a List<Any>): the ones that hold a T, taken out of the box.
                for (const auto& element : container) {
                    if (isA<T>(element)) result.push_back(anyAs<T>(element));
                }
            }
            return result;
        }
    }
}

// Kotlin's MutableListIterator over a List's shared storage: a cursor between elements, walked both ways, that sets,
// removes or adds at the element last answered, as `xs.listIterator()` / `listIterator(index)` do. Its state is shared,
// as a List's is: a `val it = xs.listIterator()` is a const handle here, and every step mutates through it.
template<typename T>
class ListIterator {
    struct State {
        List<T> list;
        int32_t cursor;
        int32_t last;
    };

public:
    ListIterator(List<T> list, int32_t index) : s_(std::make_shared<State>(State{std::move(list), index, -1})) {}
    bool hasNext() const { return s_->cursor < static_cast<int32_t>(s_->list.size()); }
    bool hasPrevious() const { return s_->cursor > 0; }
    int32_t nextIndex() const { return s_->cursor; }
    int32_t previousIndex() const { return s_->cursor - 1; }
    T next() const {
        if (!hasNext()) throw NoSuchElementException("the iterator has no next element");
        s_->last = s_->cursor;
        return s_->list[static_cast<std::size_t>(s_->cursor++)];
    }
    T previous() const {
        if (!hasPrevious()) throw NoSuchElementException("the iterator has no previous element");
        s_->last = --s_->cursor;
        return s_->list[static_cast<std::size_t>(s_->cursor)];
    }
    void set(const T& value) const {
        if (s_->last < 0) throw IllegalStateException("set after next or previous, before another remove or add");
        s_->list[static_cast<std::size_t>(s_->last)] = value;
    }
    void remove() const {
        if (s_->last < 0) throw IllegalStateException("remove after next or previous, before another remove or add");
        removeAt(s_->list, s_->last);
        if (s_->last < s_->cursor) s_->cursor -= 1;
        s_->last = -1;
    }
    void add(const T& value) const {
        s_->list.add(s_->cursor, value);
        s_->cursor += 1;
        s_->last = -1;
    }

private:
    std::shared_ptr<State> s_;
};

template<typename T>
ListIterator<T> listIterator(const List<T>& list, int32_t index = 0) {
    if (index < 0 || index > static_cast<int32_t>(list.size())) {
        throw IndexOutOfBoundsException("Index: " + std::to_string(index) + ", Size: " + std::to_string(list.size()));
    }
    return ListIterator<T>(list, index);
}

// `filterIsInstanceTo<T>(destination)`: the elements that ARE a T added to the destination, which is answered - the
// same handle, as Kotlin's `..To` functions answer the collection they were given.
template<typename T, typename C, typename D>
D filterIsInstanceTo(const C& container, D destination) {
    for (auto&& element : filterIsInstance<T>(container)) destination.add(element);
    return destination;
}

// ---------------------------------------------------------------------------
// Equality-aware container faces for REFERENCE elements: Kotlin's contains/distinct/minus/
// remove/sorted compare elements by equals/compareTo, and the generic helpers' shared_ptr
// ==/< would silently answer identity/address-order instead. Each overload is more
// specialized than its generic twin, so plain-value containers keep their fast paths.
// ---------------------------------------------------------------------------

template<typename T, typename U>
bool contains(const List<std::shared_ptr<T>>& c, const U& value) {
    for (const auto& item : c) {
        if (eq(item, value)) return true;
    }
    return false;
}

template<typename T>
List<std::shared_ptr<T>> distinct(const List<std::shared_ptr<T>>& c) {
    List<std::shared_ptr<T>> result;
    for (const auto& item : c) {
        if (!contains(result, item)) result.push_back(item);
    }
    return result;
}

template<typename T, typename U>
List<std::shared_ptr<T>> minus(
    const List<std::shared_ptr<T>>& a,
    const std::shared_ptr<U>& element) {
    List<std::shared_ptr<T>> result;
    bool removed = false;
    for (const auto& item : a) {
        if (!removed && eq(item, element)) {
            removed = true;
            continue;
        }
        result.push_back(item);
    }
    return result;
}

template<typename T>
List<std::shared_ptr<T>> minus(
    const List<std::shared_ptr<T>>& a,
    const List<std::shared_ptr<T>>& b) {
    List<std::shared_ptr<T>> result;
    for (const auto& item : a) {
        if (!contains(b, item)) result.push_back(item);
    }
    return result;
}

// Kotlin's `get(i)` by name on a list, an array or a string: the bound-checked read, which throws
// IndexOutOfBoundsException past the end (a StringIndexOutOfBoundsException for a string, as Kotlin's).
template<typename T>
T getAt(const List<T>& c, int32_t index) { return c.get(index); }
inline char getAt(const std::string& s, int32_t index) {
    if (index < 0 || index >= static_cast<int32_t>(s.size())) {
        throw StringIndexOutOfBoundsException("index: " + std::to_string(index) + ", length: " + std::to_string(s.size()));
    }
    return s[static_cast<size_t>(index)];
}

// Kotlin's `set(i, v)` by name on a list or an array: the element at i replaced, and the one it replaced answered, or
// IndexOutOfBoundsException past the end. Written `xs[i, v]` it was C++'s comma operator - `xs[v]`, a read past the end
// that set nothing and answered whatever memory held. On a map, `set(k, v)` puts.
template<typename T, typename V>
T setAt(const List<T>& c, int32_t index, const V& value) {
    if (index < 0 || index >= static_cast<int32_t>(c.size())) {
        throw IndexOutOfBoundsException("Index " + std::to_string(index) + " out of bounds for length " + std::to_string(c.size()));
    }
    auto it = c.begin() + index;
    T replaced = *it;
    *it = value;
    return replaced;
}
template<typename K, typename V, typename W>
void setAt(const LinkedMap<K, V>& map, const K& key, const W& value) { map[key] = value; }

// Kotlin MutableList.removeAt(index): take the element at that index out, and answer IT. erase() answers the
// iterator that followed it, which is not a value any Kotlin program reads.
template<typename T>
T removeAt(const List<T>& c, int32_t index) {
    if (index < 0 || index >= static_cast<int32_t>(c.size())) {
        throw IndexOutOfBoundsException("Index out of bounds: " + std::to_string(index));
    }
    auto it = c.begin() + index;
    T removed = *it;
    c.erase(it);
    return removed;
}

// Kotlin's indexOf / lastIndexOf on a list: where the element is, or -1. Equality is Kotlin's, through eq, so a
// data-class element is found by value; `.find(x)` (the emission this replaces) is not a member a list has at all.
template<typename C, typename U>
int32_t indexOfElement(const C& container, const U& value) {
    int32_t index = 0;
    for (const auto& item : container) {
        if (eq(item, value)) return index;
        ++index;
    }
    return -1;
}

template<typename T>
std::string toString(const Range<T>& r) {
    const T step = r.stepValue();
    const T last = r.empty() ? (r.inclusive ? r.end_val : static_cast<T>(r.descending ? r.end_val + 1 : r.end_val - 1)) : r.last();
    if (step == 1) return toString(r.first()) + ".." + toString(last);
    if (step > 0) return toString(r.first()) + ".." + toString(last) + " step " + toString(step);
    return toString(r.first()) + " downTo " + toString(last) + " step " + toString(static_cast<T>(-step));
}

// Kotlin's binarySearch over a sorted list: the key's index, else -(insertion point) - 1; fromIndex / toIndex bound it.
template<typename C, typename U>
int32_t binarySearch(const C& container, const U& key, int32_t fromIndex = 0, int32_t toIndex = -1) {
    int32_t lo = fromIndex;
    int32_t hi = (toIndex < 0 ? static_cast<int32_t>(container.size()) : toIndex) - 1;
    while (lo <= hi) {
        int32_t mid = static_cast<int32_t>((static_cast<uint32_t>(lo) + static_cast<uint32_t>(hi)) >> 1);
        const auto& v = container[mid];
        if (v < key) lo = mid + 1;
        else if (key < v) hi = mid - 1;
        else return mid;
    }
    return -(lo + 1);
}

// Kotlin's binarySearch { comparison }: the comparison answers each element's order against the sought one.
template<typename C, typename F>
int32_t binarySearchBy(const C& container, F comparison, int32_t fromIndex = 0, int32_t toIndex = -1) {
    int32_t lo = fromIndex;
    int32_t hi = (toIndex < 0 ? static_cast<int32_t>(container.size()) : toIndex) - 1;
    while (lo <= hi) {
        int32_t mid = static_cast<int32_t>((static_cast<uint32_t>(lo) + static_cast<uint32_t>(hi)) >> 1);
        const int32_t c = comparison(container[mid]);
        if (c < 0) lo = mid + 1;
        else if (c > 0) hi = mid - 1;
        else return mid;
    }
    return -(lo + 1);
}

template<typename C, typename U>
int32_t lastIndexOfElement(const C& container, const U& value) {
    int32_t index = 0, found = -1;
    for (const auto& item : container) {
        if (eq(item, value)) found = index;
        ++index;
    }
    return found;
}

// The STRING faces of the same call: Kotlin's `"abcde".indexOf("cde")` searches for a SUBSTRING, where the generic
// form above walks elements and compares each char with the whole needle. Overloads rather than a receiver test in
// the emitter, which is how `contains` already splits the two — one emitted name, the right body chosen here.
inline int32_t indexOfElement(const std::string& s, const std::string& sub) {
    const auto at = s.find(sub);
    return at == std::string::npos ? -1 : static_cast<int32_t>(at);
}

// Kotlin's indexOf(string, startIndex): the first occurrence at or after the index, or -1.
inline int32_t indexOfElement(const std::string& s, const std::string& sub, int32_t from) {
    if (from < 0) from = 0;
    if (static_cast<size_t>(from) > s.size()) return -1;
    auto at = s.find(sub, static_cast<size_t>(from));
    return at == std::string::npos ? -1 : static_cast<int32_t>(at);
}
inline int32_t indexOfElement(const std::string& s, const char* sub, int32_t from) { return indexOfElement(s, std::string(sub), from); }
inline int32_t indexOfElement(const std::string& s, const char* sub) {
    return indexOfElement(s, std::string(sub));
}

inline int32_t indexOfElement(const std::string& s, char c) {
    const auto at = s.find(c);
    return at == std::string::npos ? -1 : static_cast<int32_t>(at);
}

inline int32_t lastIndexOfElement(const std::string& s, const std::string& sub) {
    const auto at = s.rfind(sub);
    return at == std::string::npos ? -1 : static_cast<int32_t>(at);
}

inline int32_t lastIndexOfElement(const std::string& s, const char* sub) {
    return lastIndexOfElement(s, std::string(sub));
}

inline int32_t lastIndexOfElement(const std::string& s, char c) {
    const auto at = s.rfind(c);
    return at == std::string::npos ? -1 : static_cast<int32_t>(at);
}

// Kotlin MutableList.remove(element): erase the FIRST element equal to it, and answer whether it was there. The
// emission this replaces, `erase(std::remove(begin, end, value), end)`, removed EVERY equal element and answered an
// iterator. Equality is Kotlin's, through eq, so a data-class element compares by value and any other class by
// identity.
template<typename T, typename U>
bool removeElement(const List<T>& c, const U& value) {
    for (auto it = c.begin(); it != c.end(); ++it) {
        if (eq(*it, value)) {
            c.erase(it);
            return true;
        }
    }
    return false;
}

// Kotlin's MutableCollection<T> held as a VALUE - a parameter or a local typed MutableCollection<T>: a list or a set,
// changed THROUGH it as the one it is. An add to a set keeps one of each and an add to a list appends; a remove takes
// the first equal element out of either. It reads as the elements it holds, through a list that SHARES a set's own
// store, so a change made through either face is seen through both.
template<typename T>
class MutableCollection {
public:
    using value_type = T;
    using iterator = typename List<T>::iterator;
    using const_iterator = iterator;

    MutableCollection(const List<T>& list) : view_(list) {}
    MutableCollection(const LinkedSet<T>& set) : view_(set), set_(set) {
        // A Boolean list keeps its own store (a deque), which no set shares.
        static_assert(!std::is_same_v<T, bool>, "a MutableCollection<Boolean> holding a set is not supported");
    }

    bool add(const T& element) const {
        if (set_) return set_->add(element);
        view_.push_back(element);
        return true;
    }
    bool push_back(const T& element) const { return add(element); }
    template<typename C>
    bool addAll(const C& elements) const {
        bool changed = false;
        for (const auto& element : elements) changed = add(element) || changed;
        return changed;
    }
    bool remove(const T& element) const { return set_ ? set_->remove(element) : removeElement(view_, element); }
    template<typename A>
    bool removeAll(const A& drop) const { return set_ ? set_->removeAll(drop) : view_.removeAll(drop); }
    template<typename A>
    bool retainAll(const A& keep) const { return set_ ? set_->retainAll(keep) : view_.retainAll(keep); }
    template<typename F>
    bool removeIf(F predicate) const { return removeAll(predicate); }
    // The element at [index] out of the list or the set itself - its iterator's remove(), which takes the element it
    // walked to and not an earlier equal one.
    void eraseAt(size_t index) const {
        if (set_) {
            set_->remove(*(set_->begin() + index));
        } else {
            view_.erase(view_.begin() + index);
        }
    }
    void clear() const {
        if (set_) {
            set_->clear();
        } else {
            view_.clear();
        }
    }
    std::size_t size() const { return view_.size(); }
    bool empty() const { return view_.empty(); }
    iterator begin() const { return view_.begin(); }
    iterator end() const { return view_.end(); }
    // Seen as a read-only Collection or Iterable: the elements it holds.
    operator List<T>() const { return view_; }
    /** The set this changes, when it holds one. */
    const std::optional<LinkedSet<T>>& heldSet() const { return set_; }

private:
    List<T> view_;
    std::optional<LinkedSet<T>> set_;
};

// Kotlin's read-only Collection<T> / Iterable<T> held as a VALUE - a parameter, a local or a property typed so: a List's
// face over whatever was given (a list; a set, its elements SHARED, so the face answers what the set holds as the set
// changes; a range's values; a map's entries) that still knows a set when it holds one. Kotlin compares and hashes the
// value as what it is: `xs == listOf(3, 1, 2)` is false for a set held as a Collection, its hashCode a set's, and an
// Any that holds it holds the set - a plain List face answered a list's for all three. Deriving List, every function
// over a `const List<T>&` takes it as it took the List.
template<typename T>
class Collection : public List<T> {
public:
    // A List's constructors too: a function answering its argument's own type (`C minus(const C&, ..)`) builds one.
    using List<T>::List;
    Collection() = default;
    Collection(const List<T>& list) : List<T>(list) {}
    Collection(const LinkedSet<T>& set) : List<T>(set), set_(set) {}
    Collection(const Range<T>& range) : List<T>(range) {}
    Collection(std::initializer_list<T> elements) : List<T>(elements) {}
    template<typename K, typename V>
        requires(std::is_same_v<T, std::pair<K, V>>)
    Collection(const LinkedMap<K, V>& map) : List<T>(map) {}
    Collection(const MutableCollection<T>& c) : List<T>(static_cast<List<T>>(c)), set_(c.heldSet()) {}
    /** The set this is a face of, when it is one. */
    const std::optional<LinkedSet<T>>& heldSet() const { return set_; }
    /** The elements as the list face. */
    const List<T>& asList() const { return *this; }
private:
    std::optional<LinkedSet<T>> set_;
};
template <typename T> struct IsKtoxCollection : std::false_type {};
template <typename E> struct IsKtoxCollection<Collection<E>> : std::true_type {};

// Equality and hashing by what the face holds: a set's as a set (never equal to a list), a list's as a list.
template<typename T, typename B>
bool eq(const Collection<T>& a, const B& b) { return a.heldSet() ? eq(*a.heldSet(), b) : eq(a.asList(), b); }
template<typename A, typename T>
bool eq(const A& a, const Collection<T>& b) { return b.heldSet() ? eq(a, *b.heldSet()) : eq(a, b.asList()); }
template<typename T, typename U>
bool eq(const Collection<T>& a, const Collection<U>& b) { return a.heldSet() ? eq(*a.heldSet(), b) : eq(a.asList(), b); }
template<typename T>
int32_t hashCode(const Collection<T>& c) { return c.heldSet() ? hashCode(*c.heldSet()) : hashCode(c.asList()); }
// Printed as its elements (a set prints as a list does); without this the catch-all streamed the face.
template<typename T>
std::string toString(const Collection<T>& c) { return elementsToString(c); }
// `==` written out (an emission that compares the values directly) answers as eq does: through the List base it
// compared a set-backed face as a list. And a set is never equal to a list, whichever side it stands on: a List is
// constructible from a set, so the List's own `==` took the set as a list and answered true.
template<typename T, typename U>
bool operator==(const Collection<T>& a, const List<U>& b) { return eq(a, b); }
template<typename T, typename U>
bool operator==(const List<T>& a, const Collection<U>& b) { return eq(a, b); }
template<typename T, typename U>
bool operator==(const Collection<T>& a, const LinkedSet<U>& b) { return eq(a, b); }
template<typename T, typename U>
bool operator==(const LinkedSet<T>& a, const Collection<U>& b) { return eq(a, b); }
template<typename T, typename U>
bool operator==(const Collection<T>& a, const Collection<U>& b) { return eq(a, b); }
template<typename T, typename U>
bool operator==(const LinkedSet<T>& a, const List<U>& b) { return false; }
template<typename T, typename U>
bool operator==(const List<T>& a, const LinkedSet<U>& b) { return false; }
template<typename T, typename U>
bool operator!=(const Collection<T>& a, const List<U>& b) { return !eq(a, b); }
template<typename T, typename U>
bool operator!=(const List<T>& a, const Collection<U>& b) { return !eq(a, b); }
template<typename T, typename U>
bool operator!=(const Collection<T>& a, const LinkedSet<U>& b) { return !eq(a, b); }
template<typename T, typename U>
bool operator!=(const LinkedSet<T>& a, const Collection<U>& b) { return !eq(a, b); }
template<typename T, typename U>
bool operator!=(const Collection<T>& a, const Collection<U>& b) { return !eq(a, b); }
template<typename T, typename U>
bool operator!=(const LinkedSet<T>& a, const List<U>& b) { return true; }
template<typename T, typename U>
bool operator!=(const List<T>& a, const LinkedSet<U>& b) { return true; }
template<typename T, typename U>
bool removeElement(const MutableCollection<T>& c, const U& value) { return c.remove(value); }
template<typename T>
std::string toString(const MutableCollection<T>& c) { return elementsToString(c); }

// A new list, sorted; the list it reads stays as it was.
template<typename T>
List<std::shared_ptr<T>> sorted(const List<std::shared_ptr<T>>& c) {
    List<std::shared_ptr<T>> result(c.begin(), c.end());
    std::stable_sort(result.begin(), result.end(), [](const auto& a, const auto& b) { return lt(a, b); });
    return result;
}

template<typename T>
List<std::shared_ptr<T>> sortedDescending(const List<std::shared_ptr<T>>& c) {
    List<std::shared_ptr<T>> result(c.begin(), c.end());
    std::stable_sort(result.begin(), result.end(), [](const auto& a, const auto& b) { return lt(b, a); });
    return result;
}

// The NULLABLE-reference faces (optional<shared_ptr<U>>): Kotlin's null is never an instance,
// `as` on null throws (NullPointerException shape), `as?` answers null.
template<typename T, typename U>
bool isInstance(const std::optional<U>& p) {
    return p.has_value() && isInstance<T>(*p);
}

template<typename T, typename U>
std::shared_ptr<T> cast(const std::optional<U>& p) {
    if (!p.has_value()) throw NullPointerException("null cannot be cast to a non-null type");
    return cast<T>(*p);
}

template<typename T, typename U>
std::optional<std::shared_ptr<T>> safeCast(const std::optional<U>& p) {
    if (!p.has_value()) return std::nullopt;
    return safeCast<T>(*p);
}

// Kotlin evaluates a string template's parts LEFT TO RIGHT; a C++ `+` chain's operands are
// unsequenced (MSVC ran a template's trailing part before the reads beside it), so a template
// with side-effectful parts concatenates through a braced init-list, whose elements ARE
// sequenced ([dcl.init.list]/4).
inline std::string concat(std::initializer_list<std::string> parts) {
    std::string result;
    for (const auto& part : parts) result += part;
    return result;
}

// Scope functions. The receiver is a forwarding reference: a temporary (`G(3).let { ... }`, `listOf(1).apply { ... }`)
// binds as well as a variable, which `T&` refused. also/apply return T, which is a reference to a variable receiver
// and the moved value of a temporary one, so nothing refers to a temporary after its full expression.
template<typename T, typename F>
T also(T&& obj, F block) {
    block(obj);
    return std::forward<T>(obj);
}

template<typename T, typename F>
auto let(T&& obj, F block) -> decltype(block(obj)) {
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
T apply(T&& obj, F block) {
    block(obj);
    return std::forward<T>(obj);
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

// map helper — returns a new list with block applied to each element
// count { }: the elements the predicate takes, over a container named ONCE.
template<typename C, typename F>
int32_t count(const C& container, F predicate) {
    return static_cast<int32_t>(std::count_if(container.begin(), container.end(), predicate));
}

// A String's map: over its chars, answering a list.
template<typename F>
auto map(const std::string& s, F block) -> List<std::decay_t<decltype(block(s[0]))>> {
    List<std::decay_t<decltype(block(s[0]))>> result;
    result.reserve(s.size());
    for (const char c : s) result.push_back(block(c));
    return result;
}

template<typename C, typename F>
auto map(const C& container, F block) -> List<std::decay_t<decltype(block(*container.begin()))>> {
    List<std::decay_t<decltype(block(*container.begin()))>> result;
    result.reserve(container.size());
    for (const auto& item : container) result.push_back(block(item));
    return result;
}

// WHAT an operation that answers a Kotlin List builds, for the container it read: a list reading a list, and a list
// reading a range or a set too — Kotlin's filter, take, drop, distinct, reversed and sorted all answer a List,
// whatever they read. A range cannot be built empty and appended to at all, and a set would DROP an element the
// answer is meant to keep. (`+` and `-` are not in this family: there Kotlin answers the receiver's own kind.)
template<typename C>
struct ListResultOf {
    using type = C;
};

template<typename T>
struct ListResultOf<Range<T>> {
    using type = List<T>;
};

template<typename T>
struct ListResultOf<LinkedSet<T>> {
    using type = List<T>;
};

// What a Collection or an Iterable value's functions answer is a List (Kotlin's `filter`, `map`, `take` on one).
template<typename T>
struct ListResultOf<Collection<T>> {
    using type = List<T>;
};

template<typename T>
class KtoxSequence;
template<typename T>
struct ListResultOf<KtoxSequence<T>> {
    using type = List<T>;
};

template<typename C>
using ListResult = typename ListResultOf<C>::type;

// filter helper — returns a new container with elements matching predicate
template<typename C, typename F>
ListResult<C> filter(const C& container, F predicate) {
    ListResult<C> result;
    std::copy_if(container.begin(), container.end(), std::back_inserter(result), predicate);
    return result;
}

// any_of / all_of / none_of wrappers
template<typename C, typename F>
bool any(const C& container, F predicate) {
    return std::any_of(container.begin(), container.end(), predicate);
}
// any() without a predicate: whether there is an element at all.
template<typename C>
bool any(const C& container) {
    return container.begin() != container.end();
}

template<typename C, typename F>
bool all(const C& container, F predicate) {
    return std::all_of(container.begin(), container.end(), predicate);
}

template<typename C, typename F>
bool none(const C& container, F predicate) {
    return std::none_of(container.begin(), container.end(), predicate);
}

// sorted / sortedWith / reversed answer a NEW container, copied out before it is reordered: a ktox::List taken by
// value shares the caller's list, so reordering the parameter would reorder the list the call only reads.
template<typename C>
ListResult<C> sorted(const C& container) {
    ListResult<C> result(container.begin(), container.end());
    std::stable_sort(result.begin(), result.end());
    return result;
}

// sortedDescending (and sortedArrayDescending): Kotlin sorts with the reversed natural order, stably, so equal
// elements keep the order they had.
template<typename C>
ListResult<C> sortedDescending(const C& container) {
    ListResult<C> result(container.begin(), container.end());
    std::stable_sort(result.begin(), result.end(), [](const auto& a, const auto& b) { return b < a; });
    return result;
}

template<typename C, typename F>
ListResult<C> sortedWith(const C& container, F comparator) {
    ListResult<C> result(container.begin(), container.end());
    std::stable_sort(result.begin(), result.end(), asLess(comparator));
    return result;
}

// sortWith: Kotlin sorts the list ITSELF, where sortedWith answers a new one. Stable, as Kotlin's is.
template<typename C, typename F>
void sortWith(C& container, F comparator) {
    std::stable_sort(container.begin(), container.end(), asLess(comparator));
}

// maxWith / minWith: the element the comparator puts last or first, keeping the FIRST of equals, as Kotlin does.
// Both throw on an empty container, which is what Kotlin's non-null forms do; the OrNull forms answer null.
template<typename C, typename F>
auto maxWith(const C& container, F comparator) {
    if (container.begin() == container.end()) throw NoSuchElementException("List is empty.");
    return *std::max_element(container.begin(), container.end(), asLess(comparator));
}

template<typename C, typename F>
auto minWith(const C& container, F comparator) {
    if (container.begin() == container.end()) throw NoSuchElementException("List is empty.");
    return *std::min_element(container.begin(), container.end(), asLess(comparator));
}

// Kotlin's `T?` of a nullable T is that T: the extremes over nullable elements answer the element's own type (OrNull),
// where an optional of the optional element read a null element as a value, and `maxWithOrNull(c) == null` as false.
template<typename C, typename F>
auto maxWithOrNull(const C& container, F comparator) {
    using T = std::remove_cvref_t<decltype(*container.begin())>;
    if (container.begin() == container.end()) return OrNull<T>{};
    return OrNull<T>{*std::max_element(container.begin(), container.end(), asLess(comparator))};
}

template<typename C, typename F>
auto minWithOrNull(const C& container, F comparator) {
    using T = std::remove_cvref_t<decltype(*container.begin())>;
    if (container.begin() == container.end()) return OrNull<T>{};
    return OrNull<T>{*std::min_element(container.begin(), container.end(), asLess(comparator))};
}

template<typename C>
ListResult<C> reversed(const C& container) {
    ListResult<C> result(container.begin(), container.end());
    std::reverse(result.begin(), result.end());
    return result;
}

// reversed specialization for std::string (needed because std::string isn't sequence-copyable via template above)
inline std::string reversed(std::string s) {
    std::reverse(s.begin(), s.end());
    return s;
}

// joinToString: Kotlin's takes a separator, a prefix and a postfix, and may take a TRANSFORM for each element -
// which is how a list of anything the target does not print by itself (an enum, whose entry name only Kotlin knows)
// reaches its Kotlin form. The stream form is the default for everything else, so `toString` overloads still decide.
template<typename C>
std::string joinToString(
    const C& container,
    const std::string& separator = ", ",
    const std::string& prefix = "",
    const std::string& postfix = ""
) {
    std::ostringstream oss;
    oss << prefix;
    bool first = true;
    for (const auto& item : container) {
        if (!first) oss << separator;
        oss << toString(item);
        first = false;
    }
    oss << postfix;
    return oss.str();
}

template<typename C, typename F>
std::string joinToString(
    const C& container,
    const std::string& separator,
    const std::string& prefix,
    const std::string& postfix,
    F transform
) {
    std::ostringstream oss;
    oss << prefix;
    bool first = true;
    for (const auto& item : container) {
        if (!first) oss << separator;
        oss << transform(item);
        first = false;
    }
    oss << postfix;
    return oss.str();
}

// joinToString with Kotlin's LIMIT: at most `limit` elements (a negative limit is none), then `truncated`.
template<typename C, typename F>
std::string joinToString(
    const C& container,
    const std::string& separator,
    const std::string& prefix,
    const std::string& postfix,
    int32_t limit,
    const std::string& truncated,
    F transform
) {
    std::ostringstream oss;
    oss << prefix;
    int32_t count = 0;
    for (const auto& item : container) {
        if (++count > 1) oss << separator;
        if (limit >= 0 && count > limit) {
            oss << truncated;
            break;
        }
        oss << transform(item);
    }
    oss << postfix;
    return oss.str();
}

template<typename C>
std::string joinToString(
    const C& container,
    const std::string& separator,
    const std::string& prefix,
    const std::string& postfix,
    int32_t limit,
    const std::string& truncated
) {
    return joinToString(container, separator, prefix, postfix, limit, truncated, [](const auto& item) { return toString(item); });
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

// A Char's uppercase()/lowercase() answer a String, as Kotlin's do: `replaceFirstChar { it.uppercase() }` did not
// compile against the std::string overloads.
inline std::string to_upper(char c) { return std::string(1, static_cast<char>(std::toupper(static_cast<unsigned char>(c)))); }
inline std::string to_lower(char c) { return std::string(1, static_cast<char>(std::tolower(static_cast<unsigned char>(c)))); }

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

// Kotlin's trim(vararg chars); the no-argument overloads above are the whitespace form.
inline std::string trim(std::string s, const std::string& chars) {
    s.erase(0, s.find_first_not_of(chars));
    const auto last = s.find_last_not_of(chars);
    s.erase(last == std::string::npos ? 0 : last + 1);
    return s;
}

inline std::string ltrim(std::string s, const std::string& chars) {
    s.erase(0, s.find_first_not_of(chars));
    return s;
}

inline std::string rtrim(std::string s, const std::string& chars) {
    const auto last = s.find_last_not_of(chars);
    s.erase(last == std::string::npos ? 0 : last + 1);
    return s;
}

// The chars as the List a `*spread` among them builds (`trim(*chars)`).
inline std::string trim(std::string s, const List<char>& chars) { return trim(std::move(s), std::string(chars.begin(), chars.end())); }
inline std::string ltrim(std::string s, const List<char>& chars) { return ltrim(std::move(s), std::string(chars.begin(), chars.end())); }
inline std::string rtrim(std::string s, const List<char>& chars) { return rtrim(std::move(s), std::string(chars.begin(), chars.end())); }

inline bool starts_with(const std::string& s, const std::string& prefix) {
    return s.size() >= prefix.size() && s.compare(0, prefix.size(), prefix) == 0;
}

inline bool ends_with(const std::string& s, const std::string& suffix) {
    return s.size() >= suffix.size() && s.compare(s.size() - suffix.size(), suffix.size(), suffix) == 0;
}

// Kotlin's Char predicates and conversions, for the ASCII range a char holds (a Kotlin Char is UTF-16; a
// std::string's char is a byte, which is the target's own limit).
inline bool isDigit(char c) { return c >= '0' && c <= '9'; }
inline bool isLetter(char c) { return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z'); }
inline bool isLetterOrDigit(char c) { return isLetter(c) || isDigit(c); }
inline bool isUpperCase(char c) { return c >= 'A' && c <= 'Z'; }
inline bool isLowerCase(char c) { return c >= 'a' && c <= 'z'; }
inline bool isWhitespace(char c) { return c == ' ' || c == '\t' || c == '\n' || c == '\r' || c == '\f' || c == '\v'; }
inline char uppercaseChar(char c) { return isLowerCase(c) ? static_cast<char>(c - 'a' + 'A') : c; }
inline char lowercaseChar(char c) { return isUpperCase(c) ? static_cast<char>(c - 'A' + 'a') : c; }
inline std::string uppercase(char c) { return std::string(1, uppercaseChar(c)); }
inline std::string lowercase(char c) { return std::string(1, lowercaseChar(c)); }
inline std::optional<int32_t> digitToIntOrNull(char c) {
    if (!isDigit(c)) return std::nullopt;
    return c - '0';
}
inline int32_t digitToInt(char c) {
    if (!isDigit(c)) throw IllegalArgumentException(std::string("Char ") + c + " is not a decimal digit");
    return c - '0';
}

// Kotlin's String.compareTo: the difference of the first chars that differ, else of the lengths (the JVM's contract,
// which `"a".compareTo("B")` answering 31 is).
inline int32_t compareTo(const std::string& a, const std::string& b) {
    const size_t n = std::min(a.size(), b.size());
    for (size_t i = 0; i < n; ++i) {
        if (a[i] != b[i]) return static_cast<int32_t>(static_cast<unsigned char>(a[i])) - static_cast<int32_t>(static_cast<unsigned char>(b[i]));
    }
    return static_cast<int32_t>(a.size()) - static_cast<int32_t>(b.size());
}

// equals / startsWith / endsWith with ignoreCase.
inline bool equals(const std::string& a, const std::string& b, bool ignoreCase) {
    if (!ignoreCase) return a == b;
    if (a.size() != b.size()) return false;
    for (size_t i = 0; i < a.size(); ++i) {
        if (lowercaseChar(a[i]) != lowercaseChar(b[i])) return false;
    }
    return true;
}
inline bool starts_with(const std::string& s, const std::string& prefix, bool ignoreCase) {
    if (!ignoreCase) return starts_with(s, prefix);
    return s.size() >= prefix.size() && equals(s.substr(0, prefix.size()), prefix, true);
}
inline bool ends_with(const std::string& s, const std::string& suffix, bool ignoreCase) {
    if (!ignoreCase) return ends_with(s, suffix);
    return s.size() >= suffix.size() && equals(s.substr(s.size() - suffix.size()), suffix, true);
}

// replaceFirstChar: the first char through the transform (a Char, or a String to put in its place).
template<typename F>
std::string replaceFirstChar(const std::string& s, F transform) {
    if (s.empty()) return s;
    using Rt = std::decay_t<decltype(transform(s[0]))>;
    if constexpr (std::is_same_v<Rt, char>) {
        std::string out = s;
        out[0] = transform(s[0]);
        return out;
    } else {
        return std::string(transform(s[0])) + s.substr(1);
    }
}

inline std::string replace_all(std::string s, const std::string& from, const std::string& to) {
    size_t pos = 0;
    while ((pos = s.find(from, pos)) != std::string::npos) {
        s.replace(pos, from.size(), to);
        pos += to.size();
    }
    return s;
}

// Kotlin's `replace(oldValue, newValue, ignoreCase)`: the occurrences found without regard to case, each put in
// its place as written. There was no overload for the third argument.
inline std::string replace_all(const std::string& s, const std::string& from, const std::string& to, bool ignoreCase) {
    if (!ignoreCase) return replace_all(s, from, to);
    if (from.empty()) return replace_all(s, from, to);
    std::string out;
    size_t pos = 0;
    while (pos < s.size()) {
        if (pos + from.size() <= s.size() && equals(s.substr(pos, from.size()), from, true)) {
            out += to;
            pos += from.size();
        } else {
            out += s[pos++];
        }
    }
    return out;
}

inline List<std::string> split(const std::string& s, const std::string& delimiter) {
    List<std::string> result;
    size_t start = 0, pos = 0;
    while ((pos = s.find(delimiter, start)) != std::string::npos) {
        result.push_back(s.substr(start, pos - start));
        start = pos + delimiter.size();
    }
    result.push_back(s.substr(start));
    return result;
}

// split with Kotlin's LIMIT: at most `limit` pieces, the last one holding the rest of the string.
inline List<std::string> split(const std::string& s, const std::string& delimiter, int32_t limit) {
    if (limit <= 0) return split(s, delimiter);
    List<std::string> result;
    size_t start = 0, pos = 0;
    while (static_cast<int32_t>(result.size()) < limit - 1 && (pos = s.find(delimiter, start)) != std::string::npos) {
        result.push_back(s.substr(start, pos - start));
        start = pos + delimiter.size();
    }
    result.push_back(s.substr(start));
    return result;
}

// split on SEVERAL delimiters: at each position the earliest occurrence of any of them cuts, as Kotlin's does.
inline List<std::string> splitAny(const std::string& s, const std::vector<std::string>& delimiters) {
    List<std::string> result;
    size_t start = 0;
    while (true) {
        size_t bestPos = std::string::npos;
        size_t bestLen = 0;
        for (const auto& d : delimiters) {
            if (d.empty()) continue;
            const size_t pos = s.find(d, start);
            if (pos != std::string::npos && (pos < bestPos || (pos == bestPos && d.size() > bestLen))) {
                bestPos = pos;
                bestLen = d.size();
            }
        }
        if (bestPos == std::string::npos) break;
        result.push_back(s.substr(start, bestPos - start));
        start = bestPos + bestLen;
    }
    result.push_back(s.substr(start));
    return result;
}
template<typename... D>
List<std::string> split(const std::string& s, const std::string& first, const std::string& second, const D&... more) {
    return splitAny(s, std::vector<std::string>{first, second, std::string(more)...});
}

// repeat: call block n times
template<typename F>
void repeat(int32_t n, F block) {
    for (int32_t __i = 0; __i < n; ++__i) block(__i);
}

// concat: a NEW collection holding a's elements, then b's. Appending to `a` itself would change the caller's
// list, which a ktox::List parameter shares.
template<typename C>
C concat(const C& a, const C& b) {
    C result(a.begin(), a.end());
    for (const auto& item : b) result.push_back(item);
    return result;
}

// indexOfFirst / indexOfLast: index of the first/last element matching the predicate, or -1.
template<typename C, typename F>
int32_t indexOfFirst(const C& container, F predicate) {
    int32_t index = 0;
    for (const auto& item : container) {
        if (predicate(item)) return index;
        ++index;
    }
    return -1;
}

template<typename C, typename F>
int32_t indexOfLast(const C& container, F predicate) {
    int32_t index = 0, found = -1;
    for (const auto& item : container) {
        if (predicate(item)) found = index;
        ++index;
    }
    return found;
}

// subList: the [from, to) slice.
//
// Kotlin REPORTS a range the list does not hold; this clamped to the container's bounds instead, so
// `xs.subList(0, 9)` on a three-element list answered the whole list and `xs.subList(-1, 2)` answered from the
// front — a plausible slice where Kotlin throws. The lua runtime already throws here, and its comment records the
// same clamping bug being fixed there.
//
// The two faces are different exceptions, as Kotlin's are: an endpoint outside the list is an
// IndexOutOfBoundsException, while a start past the end of the range is an IllegalArgumentException.
template<typename C>
ListResult<C> subList(const C& container, int32_t from, int32_t to) {
    const int32_t n = static_cast<int32_t>(container.size());
    if (from < 0 || to > n) {
        throw IndexOutOfBoundsException(
            "fromIndex: " + std::to_string(from) + ", toIndex: " + std::to_string(to) +
            ", size: " + std::to_string(n));
    }
    if (from > to) {
        throw IllegalArgumentException(
            "fromIndex: " + std::to_string(from) + " > toIndex: " + std::to_string(to));
    }
    ListResult<C> result;
    for (int32_t i = from; i < to; ++i) result.push_back(container[i]);
    return result;
}

// Kotlin's array copies. An array is a ktox::List, so each answers a NEW list: a write to the copy must not reach the
// array it was copied from.
//
// copyOf(newSize): the first newSize elements, the rest filled with the element type's default — 0, false, '\0', or
// null in the nullable array an `Array<T>` copies into. R is the array type Kotlin gives the result, which the call
// site names. A negative size is the NegativeArraySizeException Kotlin/JVM throws.
template<typename R, typename C>
R copyOf(const C& source, int32_t newSize) {
    if (newSize < 0) throw NegativeArraySizeException(std::to_string(newSize));
    using E = typename R::value_type;
    const auto n = static_cast<int32_t>(source.size());
    R result;
    result.reserve(static_cast<std::size_t>(newSize));
    for (int32_t i = 0; i < newSize; ++i) result.push_back(i < n ? E(source[i]) : E{});
    return result;
}

// copyOfRange(from, to). Kotlin/JVM checks the END first (IndexOutOfBoundsException), then the ORDER
// (IllegalArgumentException), and only then a negative START, as an ArrayIndexOutOfBoundsException. That is neither
// subList's order nor its type, so `copyOfRange(-1, -2)` is the IllegalArgumentException here, not the other one.
template<typename C>
ListResult<C> copyOfRange(const C& source, int32_t from, int32_t to) {
    const auto n = static_cast<int32_t>(source.size());
    if (to > n) {
        throw IndexOutOfBoundsException(
            "toIndex (" + std::to_string(to) + ") is greater than size (" + std::to_string(n) + ").");
    }
    if (from > to) {
        throw IllegalArgumentException(std::to_string(from) + " > " + std::to_string(to));
    }
    if (from < 0) {
        throw ArrayIndexOutOfBoundsException(
            "Index " + std::to_string(from) + " out of bounds for length " + std::to_string(n));
    }
    ListResult<C> result;
    for (int32_t i = from; i < to; ++i) result.push_back(source[i]);
    return result;
}

// The exception a negative size raises, with the message Kotlin/JVM gives it.
template<typename X>
[[noreturn]] void throwNegativeSize(int32_t n) {
    if (std::is_same_v<X, IllegalArgumentException>) throw X("Illegal Capacity: " + std::to_string(n));
    throw X(std::to_string(n));
}

// Kotlin's sized factories: `IntArray(n)`, `IntArray(n) { … }`, `Array(n) { … }`, `List(n) { … }`,
// `MutableList(n) { … }` and `arrayOfNulls<T>(n)`. R is the list type Kotlin gives the result, which the call site
// names. Without an initializer every element is R's element default (0, false, null); with one, the initializer is
// called with each index in order. X is the exception a negative size raises, which the call site also names, because
// it is not the same for every factory.
template<typename R, typename X>
R sizedList(int32_t n) {
    if (n < 0) throwNegativeSize<X>(n);
    R result;
    result.reserve(static_cast<std::size_t>(n));
    for (int32_t i = 0; i < n; ++i) result.push_back(typename R::value_type{});
    return result;
}

template<typename R, typename X, typename F>
R sizedList(int32_t n, F init) {
    if (n < 0) throwNegativeSize<X>(n);
    R result;
    result.reserve(static_cast<std::size_t>(n));
    for (int32_t i = 0; i < n; ++i) result.push_back(typename R::value_type(init(i)));
    return result;
}

// plus: Kotlin's `+` on a collection. The container overload appends every element (and is the
// same operation as `concat`); the element overload appends one. Both build a NEW collection, since Kotlin's
// `plus` changes neither operand.
template<typename C>
C plus(const C& a, const C& b) {
    return concat(a, b);
}

template<typename C, typename T>
C plus(const C& a, const T& element) {
    C result(a.begin(), a.end());
    result.push_back(element);
    return result;
}

// minus: Kotlin's `-` on a collection. A container right-hand side removes EVERY occurrence of
// each of its elements; a single element removes only the FIRST occurrence.
template<typename C>
C minus(const C& a, const C& b) {
    C result;
    for (const auto& item : a) {
        if (std::find(b.begin(), b.end(), item) == b.end()) result.push_back(item);
    }
    return result;
}

template<typename C, typename T>
C minus(const C& a, const T& element) {
    C result;
    bool removed = false;
    for (const auto& item : a) {
        if (!removed && item == element) {
            removed = true;
            continue;
        }
        result.push_back(item);
    }
    return result;
}

// `+` and `-` as the overload the frontend bound (core's OPERATOR_OPERAND): the ELEMENTS of any collection, or ONE
// element - even one that is itself a collection. The answer is the receiver's kind: a set stays a set, a list or a
// range's values a list. `-` with elements drops every element equal to one of them, with one element the first equal
// one, Kotlin's equality deciding (a data class by its equals).
template<typename C>
struct SameKindOf {
    using type = C;
};
template<typename T>
struct SameKindOf<Range<T>> {
    using type = List<T>;
};
template<typename C, typename D>
typename SameKindOf<C>::type plusAll(const C& a, const D& elements) {
    typename SameKindOf<C>::type result(a.begin(), a.end());
    for (const auto& item : elements) result.push_back(item);
    return result;
}
template<typename C, typename T>
typename SameKindOf<C>::type plusElement(const C& a, const T& element) {
    typename SameKindOf<C>::type result(a.begin(), a.end());
    result.push_back(element);
    return result;
}
template<typename C, typename D>
typename SameKindOf<C>::type minusAll(const C& a, const D& elements) {
    typename SameKindOf<C>::type result;
    for (const auto& item : a) {
        bool dropped = false;
        for (const auto& other : elements) {
            if (eq(item, other)) {
                dropped = true;
                break;
            }
        }
        if (!dropped) result.push_back(item);
    }
    return result;
}
template<typename C, typename T>
typename SameKindOf<C>::type minusElement(const C& a, const T& element) {
    typename SameKindOf<C>::type result;
    bool removed = false;
    for (const auto& item : a) {
        if (!removed && eq(item, element)) {
            removed = true;
            continue;
        }
        result.push_back(item);
    }
    return result;
}

// The same four where Kotlin WIDENED the element type (core's OPERATOR_RESULT_TYPE): the answer is R, each element
// converted to R's - an Any boxing a set or an Int alike.
template<typename R, typename C, typename D>
R plusAllAs(const C& a, const D& elements) {
    R result;
    for (const auto& item : a) result.push_back(typename R::value_type(item));
    for (const auto& item : elements) result.push_back(typename R::value_type(item));
    return result;
}
template<typename R, typename C, typename T>
R plusElementAs(const C& a, const T& element) {
    R result;
    for (const auto& item : a) result.push_back(typename R::value_type(item));
    result.push_back(typename R::value_type(element));
    return result;
}
template<typename R, typename C, typename D>
R minusAllAs(const C& a, const D& elements) {
    R result;
    for (const auto& item : minusAll(a, elements)) result.push_back(typename R::value_type(item));
    return result;
}
template<typename R, typename C, typename T>
R minusElementAs(const C& a, const T& element) {
    R result;
    for (const auto& item : minusElement(a, element)) result.push_back(typename R::value_type(item));
    return result;
}

// ---------------------------------------------------------------------------
// Kotlin's `+=` and `-=` on a MUTABLE collection: plusAssign and minusAssign, which add to and remove from THAT
// collection, so every name holding it sees the change. (A read-only receiver binds `plus`/`minus` and an
// assignment instead, which the emitter still renders that way.)
// ---------------------------------------------------------------------------

template<typename T, typename U>
void plusAssign(const List<T>& target, const List<U>& elements) {
    target.addAll(elements);
}

template<typename T, typename U>
void plusAssign(const List<T>& target, const U& element) {
    target.push_back(element);
}

template<typename T, typename U>
void minusAssign(const List<T>& target, const List<U>& elements) {
    std::vector<U> outgoing(elements.begin(), elements.end());
    for (const auto& element : outgoing) removeElement(target, element);
}

template<typename T, typename U>
void minusAssign(const List<T>& target, const U& element) {
    removeElement(target, element);
}

template<typename T, typename U>
void plusAssign(const LinkedSet<T>& target, const LinkedSet<U>& elements) {
    target.addAll(elements);
}

template<typename T, typename U>
void plusAssign(const LinkedSet<T>& target, const U& element) {
    target.add(element);
}

template<typename T, typename U>
void minusAssign(const LinkedSet<T>& target, const U& element) {
    target.remove(element);
}

template<typename K, typename V, typename K2, typename V2>
void plusAssign(const LinkedMap<K, V>& target, const LinkedMap<K2, V2>& entries) {
    target.putAll(entries);
}

template<typename K, typename V, typename K2, typename V2>
void plusAssign(const LinkedMap<K, V>& target, const std::pair<K2, V2>& entry) {
    target[entry.first] = entry.second;
}

template<typename K, typename V, typename Key>
void minusAssign(const LinkedMap<K, V>& target, const Key& key) {
    target.erase(key);
}

// A COLLECTION on the right - a list, a set, an array (a List here) or a sequence - is its elements, each added or
// removed (a map's: its entries added, its keys removed), as Kotlin's overloads taking an Iterable, an Array and a
// Sequence do. Without these a key list matched the one-key form and `m -= listOf(1, 2)` removed nothing. The right
// side is copied first where it could be the target itself (`s -= s`).
template<typename T, typename U>
void plusAssign(const List<T>& target, const LinkedSet<U>& elements) {
    target.addAll(elements);
}

template<typename T, typename U>
void plusAssign(const List<T>& target, const KtoxSequence<U>& elements) {
    for (const auto& element : elements.toVector()) target.push_back(element);
}

template<typename T, typename U>
void minusAssign(const List<T>& target, const LinkedSet<U>& elements) {
    std::vector<U> outgoing(elements.begin(), elements.end());
    for (const auto& element : outgoing) removeElement(target, element);
}

template<typename T, typename U>
void minusAssign(const List<T>& target, const KtoxSequence<U>& elements) {
    for (const auto& element : elements.toVector()) removeElement(target, element);
}

template<typename T, typename U>
void plusAssign(const LinkedSet<T>& target, const List<U>& elements) {
    target.addAll(elements);
}

template<typename T, typename U>
void plusAssign(const LinkedSet<T>& target, const KtoxSequence<U>& elements) {
    for (const auto& element : elements.toVector()) target.add(element);
}

template<typename T, typename U>
void minusAssign(const LinkedSet<T>& target, const List<U>& elements) {
    std::vector<U> outgoing(elements.begin(), elements.end());
    for (const auto& element : outgoing) target.remove(element);
}

template<typename T, typename U>
void minusAssign(const LinkedSet<T>& target, const LinkedSet<U>& elements) {
    std::vector<U> outgoing(elements.begin(), elements.end());
    for (const auto& element : outgoing) target.remove(element);
}

template<typename T, typename U>
void minusAssign(const LinkedSet<T>& target, const KtoxSequence<U>& elements) {
    for (const auto& element : elements.toVector()) target.remove(element);
}

template<typename K, typename V, typename K2, typename V2>
void plusAssign(const LinkedMap<K, V>& target, const List<std::pair<K2, V2>>& entries) {
    std::vector<std::pair<K2, V2>> incoming(entries.begin(), entries.end());
    for (const auto& entry : incoming) target[entry.first] = entry.second;
}

template<typename K, typename V, typename K2, typename V2>
void plusAssign(const LinkedMap<K, V>& target, const KtoxSequence<std::pair<K2, V2>>& entries) {
    for (const auto& entry : entries.toVector()) target[entry.first] = entry.second;
}

template<typename K, typename V, typename Key>
void minusAssign(const LinkedMap<K, V>& target, const List<Key>& keys) {
    std::vector<Key> outgoing(keys.begin(), keys.end());
    for (const auto& key : outgoing) target.erase(key);
}

template<typename K, typename V, typename Key>
void minusAssign(const LinkedMap<K, V>& target, const LinkedSet<Key>& keys) {
    std::vector<Key> outgoing(keys.begin(), keys.end());
    for (const auto& key : outgoing) target.erase(key);
}

template<typename K, typename V, typename Key>
void minusAssign(const LinkedMap<K, V>& target, const KtoxSequence<Key>& keys) {
    for (const auto& key : keys.toVector()) target.erase(key);
}

// mapPlus: Kotlin's `+` on a Map. A duplicate key from the right-hand side WINS, matching
// Kotlin — hence the assignment rather than `insert` (which keeps the existing entry).
// Each builds a NEW map: a ktox::LinkedMap argument shares the caller's map, so putting into it would change the
// map the call only reads.
template<typename M>
M mapPlus(const M& a, const M& b) {
    M result(a.begin(), a.end());
    for (const auto& [k, v] : b) result[k] = v;
    return result;
}

template<typename M, typename K, typename V>
M mapPlus(const M& a, const std::pair<K, V>& entry) {
    M result(a.begin(), a.end());
    result[entry.first] = entry.second;
    return result;
}
// A map's `+` with a list of pairs: each put in order, a later key replacing the value.
template<typename M, typename K, typename V>
M mapPlus(const M& a, const List<std::pair<K, V>>& entries) {
    M result(a.begin(), a.end());
    for (const auto& entry : entries) result[entry.first] = entry.second;
    return result;
}

// mapMinus: Kotlin's `-` on a Map, dropping the given key, or every key a list or a set of keys holds.
template<typename M, typename K>
M mapMinus(const M& a, const K& key) {
    M result(a.begin(), a.end());
    result.erase(key);
    return result;
}

template<typename M, typename K>
M mapMinus(const M& a, const List<K>& keys) {
    M result(a.begin(), a.end());
    for (const auto& key : keys) result.erase(key);
    return result;
}

template<typename M, typename K>
M mapMinus(const M& a, const LinkedSet<K>& keys) {
    M result(a.begin(), a.end());
    for (const auto& key : keys) result.erase(key);
    return result;
}

// Kotlin's flatMap: the elements of whatever Iterable each element answers - a list, a SET, a map's keys -
// concatenated into a List. The result was typed after the answer, so a set answer made a set result, which has
// no `insert` at an end: it did not compile.
template<typename C, typename F>
auto flatMap(const C& container, F block) {
    using Inner = std::decay_t<decltype(block(*container.begin()))>;
    using E = std::decay_t<decltype(*std::declval<Inner>().begin())>;
    std::vector<E> out;
    for (const auto& item : container) {
        for (const auto& e : block(item)) out.push_back(e);
    }
    return List<E>(std::move(out));
}

// flatten: a list of lists into one new list
template<typename T>
List<T> flatten(const List<List<T>>& container) {
    List<T> result;
    for (const auto& inner : container) {
        result.insert(result.end(), inner.begin(), inner.end());
    }
    return result;
}
// flatten over any collection of collections - a list of sets, a set of lists: each one's elements, in order.
template<typename C>
auto flatten(const C& container) {
    using Inner = std::decay_t<decltype(*container.begin())>;
    using T = std::decay_t<decltype(*std::declval<const Inner&>().begin())>;
    List<T> result;
    for (const auto& inner : container) {
        for (const auto& element : inner) result.push_back(element);
    }
    return result;
}

// Kotlin's Iterator: `list.iterator()`, and what a program's `operator fun iterator()` answers with. A value holding
// its implementation, so `it.hasNext()` / `it.next()` / `it.remove()` read as members whatever built it; a `for` over
// a program's own iterator is lowered to the first two calls.
template<typename T>
class KtoxSequence;

template<typename T>
class Iterator {
public:
    struct Impl {
        virtual bool hasNext() = 0;
        virtual T next() = 0;
        // A MutableIterator's: takes the element `next` last answered out of the collection. An iterator over
        // anything but a program's own collection has nothing to remove from.
        virtual void remove() { throw UnsupportedOperationException("remove() on a read-only iterator"); }
        virtual ~Impl() = default;
    };
    std::shared_ptr<Impl> impl;
    bool hasNext() const { return impl->hasNext(); }
    T next() const { return impl->next(); }
    void remove() const { impl->remove(); }
    // Kotlin's Iterator.asSequence(): the values it has left, walked once (defined beside KtoxSequence).
    KtoxSequence<T> asSequence() const;
};

// Kotlin's Result: what runCatching answers - the value, or the exception the block threw, kept as an exception_ptr
// so getOrThrow rethrows the very type and onFailure / exceptionOrNull / fold see it as the Throwable it is.
// Kotlin's Unit (defined below), named by Result's getOrElse.
struct Unit;

template<typename T>
class Result {
public:
    std::optional<T> value;
    std::exception_ptr failure;
    bool isSuccess = false;
    bool isFailure = false;

    static Result success(T v) {
        Result r;
        r.value = std::move(v);
        r.isSuccess = true;
        return r;
    }
    static Result failed(std::exception_ptr e) {
        Result r;
        r.failure = e;
        r.isFailure = true;
        return r;
    }
    // The failure as a Throwable: the exception rethrown and caught as the base it derives from.
    template<typename F>
    auto withFailure(F f) const {
        try {
            std::rethrow_exception(failure);
        } catch (const Throwable& t) {
            return f(t);
        } catch (const std::exception& e) {
            return f(Throwable(e.what()));
        }
    }
    std::optional<T> getOrNull() const { return value; }
    T getOrThrow() const {
        if (failure) std::rethrow_exception(failure);
        return *value;
    }
    T getOrDefault(T d) const { return failure ? d : *value; }
    template<typename F>
    auto getOrElse(F f) const {
        using R = std::decay_t<decltype(f(std::declval<const Throwable&>()))>;
        if constexpr (std::is_same_v<T, Unit> && !std::is_same_v<R, Unit>) {
            // A block that never answers (`runCatching { error("..") }`, a Result of Nothing): only the failure's value
            // exists, and it is the onFailure block's.
            if (!failure) throw IllegalStateException("a Result of a block that never returns has no value");
            return withFailure([&](const Throwable& t) -> R { return f(t); });
        } else {
            return failure ? withFailure([&](const Throwable& t) -> T { return f(t); }) : *value;
        }
    }
    std::optional<Throwable> exceptionOrNull() const {
        if (!failure) return std::nullopt;
        return withFailure([](const Throwable& t) -> std::optional<Throwable> { return Throwable(t); });
    }
    template<typename F>
    auto map(F f) const -> Result<std::decay_t<decltype(f(*value))>> {
        using R = std::decay_t<decltype(f(*value))>;
        if (failure) return Result<R>::failed(failure);
        return Result<R>::success(f(*value));
    }
    template<typename F>
    auto mapCatching(F f) const -> Result<std::decay_t<decltype(f(*value))>> {
        using R = std::decay_t<decltype(f(*value))>;
        if (failure) return Result<R>::failed(failure);
        try {
            return Result<R>::success(f(*value));
        } catch (...) {
            return Result<R>::failed(std::current_exception());
        }
    }
    template<typename F>
    const Result& onSuccess(F f) const {
        if (!failure) f(*value);
        return *this;
    }
    template<typename F>
    const Result& onFailure(F f) const {
        if (failure) withFailure([&](const Throwable& t) { f(t); return 0; });
        return *this;
    }
    template<typename S, typename F>
    auto fold(S onSuccess, F onFailure) const -> std::decay_t<decltype(onSuccess(*value))> {
        using R = std::decay_t<decltype(onSuccess(*value))>;
        if (failure) return withFailure([&](const Throwable& t) -> R { return onFailure(t); });
        return onSuccess(*value);
    }
    template<typename F>
    Result recover(F f) const {
        if (!failure) return *this;
        return withFailure([&](const Throwable& t) { return Result::success(f(t)); });
    }
    std::string toString() const {
        if (failure) return "Failure(" + withFailure([](const Throwable& t) { return t.message().value_or("null"); }) + ")";
        return "Success(" + ktox::toString(*value) + ")";
    }
};

// `runCatching { }`: the block's value as a Result, or the exception it threw. A block answering Unit answers a
// Result over a placeholder. It is Kotlin's Unit object too, where a program reads one as a value: it prints as
// Kotlin prints it, and is equal to itself.
// Kotlin's Nothing, where a name has to carry it (`val n = try { error("x") } finally { .. }`): nothing is ever of it.
struct Never {
    std::string toString() const { return "kotlin.Nothing"; }
};
inline std::string toString(const Never&) { return "kotlin.Nothing"; }

// kotlin.math's receiver extensions over the integers (core's MATH_EXTENSION): Kotlin's answers over the unsigned bits.
template<typename I>
int32_t countOneBits(I value) { return std::popcount(static_cast<std::make_unsigned_t<I>>(value)); }
template<typename I>
int32_t countLeadingZeroBits(I value) { return std::countl_zero(static_cast<std::make_unsigned_t<I>>(value)); }
template<typename I>
int32_t countTrailingZeroBits(I value) { return std::countr_zero(static_cast<std::make_unsigned_t<I>>(value)); }
template<typename I>
I takeHighestOneBit(I value) {
    using U = std::make_unsigned_t<I>;
    const U bits = static_cast<U>(value);
    return bits == 0 ? I(0) : static_cast<I>(std::bit_floor(bits));
}
template<typename I>
I takeLowestOneBit(I value) {
    using U = std::make_unsigned_t<I>;
    const U bits = static_cast<U>(value);
    return static_cast<I>(bits & (U(0) - bits));
}
template<typename I>
I rotateLeft(I value, int32_t bits) { return static_cast<I>(std::rotl(static_cast<std::make_unsigned_t<I>>(value), bits)); }
template<typename I>
I rotateRight(I value, int32_t bits) { return static_cast<I>(std::rotr(static_cast<std::make_unsigned_t<I>>(value), bits)); }
// Kotlin's ulp: the distance to the next double away from zero (Math.ulp); NaN stays, an infinity is positive infinity.
inline double ulp(double x) {
    if (std::isnan(x)) return x;
    if (std::isinf(x)) return std::numeric_limits<double>::infinity();
    const double magnitude = std::fabs(x);
    return std::nextafter(magnitude, std::numeric_limits<double>::infinity()) - magnitude;
}
inline float ulp(float x) {
    if (std::isnan(x)) return x;
    if (std::isinf(x)) return std::numeric_limits<float>::infinity();
    const float magnitude = std::fabs(x);
    return std::nextafter(magnitude, std::numeric_limits<float>::infinity()) - magnitude;
}

struct Unit {
    bool operator==(const Unit&) const = default;
};
inline std::string toString(const Unit&) { return "kotlin.Unit"; }
template<typename F>
auto runCatching(F f) {
    using R = std::decay_t<decltype(f())>;
    if constexpr (std::is_void_v<R>) {
        try {
            f();
            return Result<Unit>::success(Unit{});
        } catch (...) {
            return Result<Unit>::failed(std::current_exception());
        }
    } else {
        try {
            return Result<R>::success(f());
        } catch (...) {
            return Result<R>::failed(std::current_exception());
        }
    }
}

// Over a snapshot: what a range or any other one-pass source answers, with nothing to remove from.
template<typename T>
struct ListIteratorImpl : Iterator<T>::Impl {
    List<T> items;
    size_t index = 0;
    explicit ListIteratorImpl(List<T> values) : items(std::move(values)) {}
    bool hasNext() override { return index < items.size(); }
    T next() override {
        if (index >= items.size()) throw NoSuchElementException("the iterator has no next element");
        return items[index++];
    }
};

// Over a program's own List, LinkedSet or LinkedMap: a copy of the value SHARES its storage, so `remove` reaches the
// collection the program holds, as Kotlin's MutableIterator does.
template<typename T>
inline void eraseAt(const List<T>& items, size_t index) { items.erase(items.begin() + index); }
template<typename T>
inline void eraseAt(const LinkedSet<T>& items, size_t index) { items.remove(*(items.begin() + index)); }
template<typename K, typename V>
inline void eraseAt(const LinkedMap<K, V>& items, size_t index) { items.erase((items.begin() + index)->first); }
template<typename T>
inline void eraseAt(const MutableCollection<T>& items, size_t index) { items.eraseAt(index); }

template<typename C>
struct CollectionIteratorImpl : Iterator<std::decay_t<decltype(*std::declval<C>().begin())>>::Impl {
    using T = std::decay_t<decltype(*std::declval<C>().begin())>;
    C items;
    size_t index = 0;
    bool removable = false;
    explicit CollectionIteratorImpl(C values) : items(std::move(values)) {}
    bool hasNext() override { return index < items.size(); }
    T next() override {
        if (index >= items.size()) throw NoSuchElementException("the iterator has no next element");
        removable = true;
        return *(items.begin() + index++);
    }
    void remove() override {
        if (!removable) throw IllegalStateException("remove() needs a next() before it");
        removable = false;
        --index;
        eraseAt(items, index);
    }
};

template<typename T>
Iterator<T> iterator(const List<T>& list) {
    return Iterator<T>{std::make_shared<CollectionIteratorImpl<List<T>>>(list)};
}
template<typename T>
Iterator<T> iterator(const LinkedSet<T>& set) {
    return Iterator<T>{std::make_shared<CollectionIteratorImpl<LinkedSet<T>>>(set)};
}
template<typename K, typename V>
Iterator<std::pair<K, V>> iterator(const LinkedMap<K, V>& map) {
    return Iterator<std::pair<K, V>>{std::make_shared<CollectionIteratorImpl<LinkedMap<K, V>>>(map)};
}
// A MutableCollection's iterator removes from the list or the set it holds, as Kotlin's MutableIterator does.
template<typename T>
Iterator<T> iterator(const MutableCollection<T>& collection) {
    return Iterator<T>{std::make_shared<CollectionIteratorImpl<MutableCollection<T>>>(collection)};
}
template<typename C>
auto iterator(const C& container) {
    using T = std::decay_t<decltype(*container.begin())>;
    return Iterator<T>{std::make_shared<ListIteratorImpl<T>>(List<T>(container.begin(), container.end()))};
}


// zip: combine two collections into a list of pairs
template<typename C1, typename C2>
auto zip(const C1& c1, const C2& c2) {
    using T1 = typename C1::value_type;
    using T2 = typename C2::value_type;
    List<std::pair<T1, T2>> result;
    auto it1 = c1.begin();
    auto it2 = c2.begin();
    while (it1 != c1.end() && it2 != c2.end()) {
        result.push_back({*it1++, *it2++});
    }
    return result;
}

// zip with a transform: the transform's value for each pair of elements, as many as the shorter has.
template<typename C1, typename C2, typename F>
auto zip(const C1& c1, const C2& c2, F transform) -> List<std::decay_t<decltype(transform(*c1.begin(), *c2.begin()))>> {
    List<std::decay_t<decltype(transform(*c1.begin(), *c2.begin()))>> result;
    auto it1 = c1.begin();
    auto it2 = c2.begin();
    while (it1 != c1.end() && it2 != c2.end()) result.push_back(transform(*it1++, *it2++));
    return result;
}

// getOrNull: the element at an index, or nullopt past the ends.
template<typename C>
auto getOrNull(const C& container, int32_t index) -> OrNull<std::decay_t<decltype(*container.begin())>> {
    if (index < 0 || static_cast<size_t>(index) >= container.size()) return std::nullopt;
    return *(container.begin() + index);
}

// average: the mean of a number list as a double (NaN for an empty one, as Kotlin's).
template<typename C>
double average(const C& container) {
    if (container.size() == 0) return std::numeric_limits<double>::quiet_NaN();
    double sum = 0;
    for (const auto& item : container) sum += static_cast<double>(item);
    return sum / static_cast<double>(container.size());
}

// toCharArray: a String's chars as a list.
inline List<char> toCharArray(const std::string& s) { return List<char>(s.begin(), s.end()); }
// A Collection<Char>'s toCharArray: a NEW CharArray of its characters, in order. It reached the String's only, and a
// list of chars converts to no String.
template<typename C, typename = std::enable_if_t<!std::is_convertible_v<const C&, std::string>>>
List<char> toCharArray(const C& chars) { return List<char>(chars.begin(), chars.end()); }

// Kotlin's take, drop and their ends refuse a negative count, as the standard library requires.
inline void requireElementCount(std::ptrdiff_t n) {
    if (n < 0) throw IllegalArgumentException("Requested element count " + std::to_string(n) + " is less than zero.");
}

// take: first n elements
template<typename C>
ListResult<C> take(const C& container, std::ptrdiff_t n) {
    requireElementCount(n);
    ListResult<C> result;
    auto it = container.begin();
    for (std::ptrdiff_t i = 0; i < n && it != container.end(); ++i, ++it)
        result.push_back(*it);
    return result;
}

// partition { }: the elements the predicate takes, and the rest, as Kotlin's Pair of lists.
template<typename C, typename F>
std::pair<ListResult<C>, ListResult<C>> partition(const C& container, F predicate) {
    ListResult<C> yes;
    ListResult<C> no;
    for (const auto& item : container) (predicate(item) ? yes : no).push_back(item);
    return std::make_pair(yes, no);
}

// takeLast: the last n elements (a String's last n characters), all of them when n is larger.
template<typename C>
ListResult<C> takeLast(const C& container, std::ptrdiff_t n) {
    requireElementCount(n);
    ListResult<C> result;
    auto size = static_cast<std::ptrdiff_t>(container.size());
    auto it = container.begin();
    std::advance(it, size - std::min(std::max(n, static_cast<std::ptrdiff_t>(0)), size));
    while (it != container.end()) result.push_back(*it++);
    return result;
}

// windowed(size, step = 1, partialWindows = false) and chunked(size): the windows, as Kotlin lists them - a partial
// window at the end only when asked for, which chunked always does.
template<typename C>
List<ListResult<C>> windowed(const C& container, int32_t size, int32_t step = 1, bool partialWindows = false) {
    if (size <= 0 || step <= 0) {
        throw IllegalArgumentException(
            size != step ? "Both size " + std::to_string(size) + " and step " + std::to_string(step) + " must be greater than zero."
                         : "size " + std::to_string(size) + " must be greater than zero.");
    }
    List<ListResult<C>> result;
    auto n = static_cast<std::ptrdiff_t>(container.size());
    for (std::ptrdiff_t start = 0; start < n; start += step) {
        auto end = std::min(start + size, n);
        if (end - start < size && !partialWindows) break;
        ListResult<C> window;
        auto it = container.begin();
        std::advance(it, start);
        for (std::ptrdiff_t i = start; i < end; ++i, ++it) window.push_back(*it);
        result.push_back(window);
    }
    return result;
}
template<typename C>
List<ListResult<C>> chunked(const C& container, int32_t size) { return windowed(container, size, size, true); }
// windowed(size, step, partialWindows) { transform }: each window's transform, in order (the transform was dropped).
template<typename C, typename F>
auto windowedWith(const C& container, F transform, int32_t size, int32_t step = 1, bool partialWindows = false) {
    using R = std::decay_t<decltype(transform(std::declval<const ListResult<C>&>()))>;
    List<R> result;
    for (const auto& window : windowed(container, size, step, partialWindows)) result.push_back(transform(window));
    return result;
}
// chunked(size) { transform }: each chunk's transform, in order (the transform was dropped).
template<typename C, typename F>
auto chunked(const C& container, int32_t size, F transform) {
    using R = std::decay_t<decltype(transform(std::declval<const ListResult<C>&>()))>;
    List<R> result;
    for (const auto& chunk : windowed(container, size, size, true)) result.push_back(transform(chunk));
    return result;
}

// Kotlin's Grouping (`xs.groupingBy { key }`): the source and its key selector, answered per key in first-seen order,
// keys compared as the map compares them (a data class by value).
// Kotlin's KClass: a class's identity and its names. `Focus::class` is `ktox::classOf<Focus>("Focus", "demo.Focus")`. The
// identity is the address of a tag the class's own instantiation owns, so a class the header declares later has one too
// (typeid would need the class complete).
template<typename T>
struct ClassTag {
    static inline const char id = 0;
};
struct KClass {
    const void* id = nullptr;
    std::optional<std::string> simpleName;
    std::optional<std::string> qualifiedName;
    bool operator==(const KClass& other) const { return id == other.id; }
    bool operator!=(const KClass& other) const { return id != other.id; }
    bool operator<(const KClass& other) const { return std::less<const void*>()(id, other.id); }
};
template<typename T>
KClass classOf(const char* simple, const char* qualified) {
    return KClass{&ClassTag<T>::id, std::string(simple), std::string(qualified)};
}
// As Kotlin prints one: `class demo.Focus`.
inline std::string toString(const KClass& k) { return "class " + k.qualifiedName.value_or(k.simpleName.value_or("?")); }

// The accumulator a Grouping's aggregate hands its operation: the value as a nullable (an already nullable one as it is).
template<typename T>
struct GroupingAccumulator {
    using type = std::optional<T>;
};
template<typename T>
struct GroupingAccumulator<std::optional<T>> {
    using type = std::optional<T>;
};

// A Grouping's elements, read at each operation: a container's own, a sequence's as it answers them then.
template<typename T>
class KtoxSequence;
template<typename C>
const C& groupingElements(const C& source) { return source; }
template<typename T>
List<T> groupingElements(const KtoxSequence<T>& source);

template<typename C, typename F>
struct Grouping {
    C source;
    F key;
    using E = std::decay_t<decltype(*groupingElements(std::declval<const C&>()).begin())>;
    using K = std::decay_t<decltype(std::declval<F&>()(std::declval<const E&>()))>;

    // Each element's key found ONCE in dest (a LinkedMap searches linearly): `step(k, e, held)` answers the key's entry,
    // `held` pointing at its value, or null while the key has none. A new key's entry is appended as it is, so the value
    // needs no default constructor.
    template<typename M, typename Step>
    M eachInto(M dest, Step step) const {
        using V = typename M::mapped_type;
        for (const auto& e : groupingElements(source)) {
            const auto k = key(e);
            auto it = dest.find(k);
            if (it == dest.end()) {
                dest.push_back(typename M::value_type(k, step(k, e, static_cast<const V*>(nullptr))));
            } else {
                it->second = step(k, e, static_cast<const V*>(&it->second));
            }
        }
        return dest;
    }

    LinkedMap<K, int32_t> eachCount() const {
        LinkedMap<K, int32_t> result;
        return eachCountTo(result);
    }
    template<typename M>
    M eachCountTo(M dest) const {
        using V = typename M::mapped_type;
        return eachInto(dest, [](const K&, const E&, const V* held) -> V { return held ? *held + 1 : 1; });
    }
    // fold(initialValue) { acc, e -> } and fold({ key, e -> initial }) { key, acc, e -> }.
    template<typename I, typename Op>
    auto fold(I initial, Op op) const {
        if constexpr (std::is_invocable_v<I, const K&, const E&>) {
            using R = std::decay_t<decltype(initial(std::declval<const K&>(), std::declval<const E&>()))>;
            LinkedMap<K, R> result;
            return foldTo(result, initial, op);
        } else {
            using R = std::decay_t<I>;
            LinkedMap<K, R> result;
            return foldTo(result, initial, op);
        }
    }
    template<typename M, typename I, typename Op>
    M foldTo(M dest, I initial, Op op) const {
        using V = typename M::mapped_type;
        return eachInto(dest, [&](const K& k, const E& e, const V* held) -> V {
            if constexpr (std::is_invocable_v<I, const K&, const E&>) {
                return held ? op(k, *held, e) : op(k, initial(k, e), e);
            } else {
                return held ? op(*held, e) : op(initial, e);
            }
        });
    }
    // reduce { key, acc, e -> }: the first element of each key is its accumulator.
    template<typename Op>
    LinkedMap<K, E> reduce(Op op) const {
        LinkedMap<K, E> result;
        return reduceTo(result, op);
    }
    template<typename M, typename Op>
    M reduceTo(M dest, Op op) const {
        using V = typename M::mapped_type;
        return eachInto(dest, [&](const K& k, const E& e, const V* held) -> V {
            if (held) return op(k, *held, e);
            return e;
        });
    }
    // aggregate { key, acc, e, first -> }: M is the map Kotlin answers (core names it), its value the accumulator the
    // operation gets as a nullable - empty when the key has no entry yet, which is when `first` holds.
    template<typename M, typename Op>
    M aggregate(Op op) const {
        M result;
        return aggregateTo(result, op);
    }
    template<typename M, typename Op>
    M aggregateTo(M dest, Op op) const {
        using V = typename M::mapped_type;
        using A = typename GroupingAccumulator<V>::type;
        return eachInto(dest, [&](const K& k, const E& e, const V* held) -> V {
            return op(k, held ? A(*held) : A(), e, held == nullptr);
        });
    }
};
template<typename C, typename F>
Grouping<C, F> groupingBy(const C& source, F key) { return Grouping<C, F>{source, key}; }

// Kotlin's associate { Pair }: each element's pair, as a map in first-seen key order (a later value wins).
template<typename C, typename F>
auto associate(const C& container, F transform) {
    using P = std::decay_t<decltype(transform(*container.begin()))>;
    LinkedMap<std::decay_t<typename P::first_type>, std::decay_t<typename P::second_type>> result;
    for (const auto& item : container) {
        auto p = transform(item);
        result[p.first] = p.second;
    }
    return result;
}

// kotlin.properties' delegate interfaces and kotlin.reflect's KProperty as a delegate sees it (its name). A delegate
// class is called through its own type, so the interfaces declare nothing to override.
template<typename T>
struct KProperty {
    std::string name;
    KProperty(const char* n) : name(n) {}
    KProperty(std::string n) : name(std::move(n)) {}
};
template<typename T, typename V>
struct ReadWriteProperty {
    virtual ~ReadWriteProperty() = default;
};
template<typename T, typename V>
struct ReadOnlyProperty {
    virtual ~ReadOnlyProperty() = default;
};

// drop: skip first n elements
template<typename C>
ListResult<C> drop(const C& container, std::ptrdiff_t n) {
    requireElementCount(n);
    ListResult<C> result;
    auto it = container.begin();
    std::advance(it, std::min(n, static_cast<std::ptrdiff_t>(container.size())));
    while (it != container.end()) result.push_back(*it++);
    return result;
}

// takeWhile: take elements while predicate is true
template<typename C, typename F>
ListResult<C> take_while(const C& container, F predicate) {
    ListResult<C> result;
    for (const auto& item : container) {
        if (!predicate(item)) break;
        result.push_back(item);
    }
    return result;
}

// dropWhile: drop elements while predicate is true
template<typename C, typename F>
ListResult<C> drop_while(const C& container, F predicate) {
    ListResult<C> result;
    auto it = container.begin();
    while (it != container.end() && predicate(*it)) ++it;
    while (it != container.end()) result.push_back(*it++);
    return result;
}

// distinct: remove duplicate elements (preserves first occurrence)
// Whether std::hash knows T. distinct keeps a hash set of what it has seen where it can, and scans by equality
// where it cannot - a pair, a triple, a list, a data class - since Kotlin's distinct is by equals and
// an element with no hash was a compile error.
template<typename T, typename = void>
struct isHashable : std::false_type {};
template<typename T>
struct isHashable<T, std::void_t<decltype(std::declval<std::hash<T>>()(std::declval<const T&>()))>> : std::true_type {};

template<typename C>
ListResult<C> distinct(const C& container) {
    using T = typename C::value_type;
    ListResult<C> result;
    if constexpr (isHashable<T>::value) {
        std::unordered_set<T> seen;
        for (const auto& item : container) {
            if (seen.insert(item).second) result.push_back(item);
        }
    } else {
        for (const auto& item : container) {
            bool seen = false;
            for (const auto& kept : result) {
                if (kept == item) { seen = true; break; }
            }
            if (!seen) result.push_back(item);
        }
    }
    return result;
}

// sum: sum all numeric elements. An Int sum wraps at 32 bits as each Kotlin Int addition does
// (`listOf(Int.MAX_VALUE, 1).sum()` is Int.MIN_VALUE); accumulated in 64 bits, since an int32_t overflow is undefined.
template<typename C>
auto sum(const C& container) {
    using V = typename C::value_type;
    if constexpr (std::is_same_v<V, int32_t>) {
        int64_t total = 0;
        for (const auto& v : container) total = wrap32(total + v);
        return static_cast<int32_t>(total);
    } else {
        return std::accumulate(container.begin(), container.end(), V{});
    }
}

// firstOrNull / lastOrNull / minOrNull / maxOrNull: a value, or nothing.
//
// Written out at the call site as `c.empty() ? std::nullopt : std::optional{c.front()}` these did not compile at
// all - the two branches of a ternary must share a type, and nullopt_t is not an optional<T> - and they named the
// container TWICE, so a receiver with a side effect had it twice and a literal one was rebuilt. A function takes it
// once, by reference, and says what it answers.
template<typename C>
auto firstOrNull(const C& container) -> OrNull<std::decay_t<decltype(*container.begin())>> {
    if (container.begin() == container.end()) return std::nullopt;
    return *container.begin();
}

// elementAt / elementAtOrNull / elementAtOrElse: the element at an index, and Kotlin's three answers past the end -
// an IndexOutOfBoundsException, nothing, or the fallback's answer for that index.
template<typename C>
auto elementAt(const C& container, int32_t index) -> std::decay_t<decltype(*container.begin())> {
    const int32_t n = static_cast<int32_t>(container.size());
    if (index < 0 || index >= n) {
        throw IndexOutOfBoundsException(
            "Index " + std::to_string(index) + " out of bounds for length " + std::to_string(n));
    }
    auto it = container.begin();
    std::advance(it, index);
    return *it;
}

template<typename C>
auto elementAtOrNull(const C& container, int32_t index) -> OrNull<std::decay_t<decltype(*container.begin())>> {
    if (index < 0 || index >= static_cast<int32_t>(container.size())) return std::nullopt;
    auto it = container.begin();
    std::advance(it, index);
    return *it;
}

template<typename C, typename F>
auto elementAtOrElse(const C& container, int32_t index, F fallback) -> std::decay_t<decltype(*container.begin())> {
    if (index < 0 || index >= static_cast<int32_t>(container.size())) return fallback(index);
    auto it = container.begin();
    std::advance(it, index);
    return *it;
}

// withIndex: each element with its index - Kotlin's IndexedValue, destructurable (`for ((i, v) in ...)`) and read by
// member (`iv.index`, `iv.value`).
template<typename T>
struct IndexedValue {
    int32_t index;
    T value;
};
// Kotlin's IndexedValue is a data class: printed as one - `IndexedValue(index=0, value=a)` - and equal by its two
// properties. Neither was answered: printing one did not compile.
template<typename T>
std::string toString(const IndexedValue<T>& v) {
    return "IndexedValue(index=" + std::to_string(v.index) + ", value=" + toString(v.value) + ")";
}
template<typename T>
bool operator==(const IndexedValue<T>& a, const IndexedValue<T>& b) { return a.index == b.index && eq(a.value, b.value); }
template<typename T>
bool operator!=(const IndexedValue<T>& a, const IndexedValue<T>& b) { return !(a == b); }

// A destructured LIST, as a structured binding takes it: its first N elements by position, as Kotlin's
// component1..componentN read them, and a list shorter than that throws as they do.
template<size_t N, typename T>
std::array<T, N> destructure(const List<T>& list) {
    std::array<T, N> first{};
    for (size_t i = 0; i < N; ++i) {
        if (i >= list.size()) {
            throw IndexOutOfBoundsException("Index " + std::to_string(i) + " out of bounds for length " + std::to_string(list.size()));
        }
        first[i] = list[static_cast<int32_t>(i)];
    }
    return first;
}

template<typename C>
auto withIndex(const C& container) {
    using T = std::decay_t<decltype(*container.begin())>;
    List<IndexedValue<T>> out;
    int32_t index = 0;
    for (const auto& value : container) out.push_back(IndexedValue<T>{index++, value});
    return out;
}

// hashCode: Kotlin's (Java's) hash of a value. An Int is itself; a Long the xor of its halves; a Boolean 1231/1237;
// a Char its code; a Double/Float the xor of the halves of its IEEE bits (a NaN canonical); a String Java's
// 31-polynomial over its units (bytes here); a List the 31-polynomial from 1; a Set the sum of its members; a Map
// the sum of key xor value; a Pair/Triple Kotlin's generated one; a reference its own hashCode (a data class's) or
// an identity hash; an optional its value's or 0; an enum its ordinal.
inline int32_t hashCode(int32_t value) { return value; }
inline int32_t hashCode(int64_t value) {
    const auto bits = static_cast<uint64_t>(value);
    return static_cast<int32_t>(static_cast<uint32_t>(bits ^ (bits >> 32)));
}
inline int32_t hashCode(bool value) { return value ? 1231 : 1237; }
inline int32_t hashCode(char value) { return static_cast<unsigned char>(value); }
inline int32_t hashCode(double value) {
    const uint64_t bits = value != value ? 0x7ff8000000000000ULL : std::bit_cast<uint64_t>(value);
    return static_cast<int32_t>(static_cast<uint32_t>(bits ^ (bits >> 32)));
}
inline int32_t hashCode(float value) { return value != value ? 0x7fc00000 : static_cast<int32_t>(std::bit_cast<uint32_t>(value)); }
inline int32_t hashCode(const std::string& value) {
    uint32_t h = 0;
    for (const unsigned char c : value) h = h * 31u + c;
    return static_cast<int32_t>(h);
}
inline int32_t hashCode(const char* value) { return hashCode(std::string(value)); }
// The hashes of what a container may hold, declared ahead of every template that hashes an element: a std::pair brings
// no ktox function with it by argument-dependent lookup, so a list of pairs found no hash at all.
template<typename T>
int32_t hashCode(const std::optional<T>& value);
template<typename T>
int32_t hashCode(const List<T>& list);
template<typename T>
int32_t hashCode(const LinkedSet<T>& set);
template<typename K, typename V>
int32_t hashCode(const LinkedMap<K, V>& map);
template<typename A, typename B>
int32_t hashCode(const std::pair<A, B>& pair);
template<typename A, typename B, typename C>
int32_t hashCode(const Triple<A, B, C>& triple);
template<typename T>
int32_t hashCode(const IndexedValue<T>& value);
inline int32_t hashCode(const Any& any);
template<typename E>
    requires std::is_enum_v<E>
int32_t hashCode(E value) { return static_cast<int32_t>(value); }
template<typename T>
int32_t hashCode(const std::optional<T>& value) { return value ? hashCode(*value) : 0; }
template<typename T>
int32_t hashCode(const std::shared_ptr<T>& reference) {
    if (!reference) return 0;
    if constexpr (requires { { reference->hashCode() } -> std::convertible_to<int32_t>; }) {
        return reference->hashCode();
    } else {
        return static_cast<int32_t>(std::hash<const void*>{}(reference.get()) & 0x7fffffffu);
    }
}
template<typename T>
int32_t hashCode(const List<T>& list) {
    uint32_t h = 1;
    for (const auto& element : list) h = h * 31u + static_cast<uint32_t>(hashCode(element));
    return static_cast<int32_t>(h);
}
template<typename T>
int32_t hashCode(const LinkedSet<T>& set) {
    uint32_t h = 0;
    for (const auto& element : set) h += static_cast<uint32_t>(hashCode(element));
    return static_cast<int32_t>(h);
}
template<typename K, typename V>
int32_t hashCode(const LinkedMap<K, V>& map) {
    uint32_t h = 0;
    for (const auto& entry : map) h += static_cast<uint32_t>(hashCode(entry.first)) ^ static_cast<uint32_t>(hashCode(entry.second));
    return static_cast<int32_t>(h);
}
template<typename A, typename B>
int32_t hashCode(const std::pair<A, B>& pair) {
    return static_cast<int32_t>(static_cast<uint32_t>(hashCode(pair.first)) * 31u + static_cast<uint32_t>(hashCode(pair.second)));
}
template<typename A, typename B, typename C>
int32_t hashCode(const Triple<A, B, C>& triple) {
    const uint32_t h = static_cast<uint32_t>(hashCode(triple.first)) * 31u + static_cast<uint32_t>(hashCode(triple.second));
    return static_cast<int32_t>(h * 31u + static_cast<uint32_t>(hashCode(triple.third)));
}
// An IndexedValue is a data class: its index and value's hash. Without its own overload it hashed as a box, whose
// hash is this function over the value it holds - a recursion with no floor.
template<typename T>
int32_t hashCode(const IndexedValue<T>& value) {
    return static_cast<int32_t>(static_cast<uint32_t>(value.index) * 31u + static_cast<uint32_t>(hashCode(value.value)));
}

// single / singleOrNull: the only element, or the only one the predicate takes. Kotlin's two failures are DIFFERENT
// exceptions - none is a NoSuchElementException, more than one an IllegalArgumentException - and the OrNull face
// answers nothing for either.
template<typename C>
auto single(const C& container) -> std::decay_t<decltype(*container.begin())> {
    if (container.begin() == container.end()) throw NoSuchElementException("List is empty.");
    if (container.size() > 1) throw IllegalArgumentException("List has more than one element.");
    return *container.begin();
}

template<typename C, typename F>
auto single(const C& container, F predicate) -> std::decay_t<decltype(*container.begin())> {
    std::optional<std::decay_t<decltype(*container.begin())>> found;
    for (const auto& item : container) {
        if (!predicate(item)) continue;
        if (found.has_value()) throw IllegalArgumentException("Collection contains more than one matching element.");
        found = item;
    }
    if (!found.has_value()) throw NoSuchElementException("Collection contains no element matching the predicate.");
    return *found;
}

// first / last / firstOrNull / lastOrNull with a predicate: the receiver taken ONCE. An inlined `std::find_if` over a
// receiver spelled three times built three temporaries of a call receiver and compared the iterators of two of them.
template<typename C, typename F>
auto firstOrNull(const C& container, F predicate) -> OrNull<std::decay_t<decltype(*container.begin())>> {
    for (const auto& item : container) {
        if (predicate(item)) return item;
    }
    return std::nullopt;
}

template<typename C, typename F>
auto lastOrNull(const C& container, F predicate) -> OrNull<std::decay_t<decltype(*container.begin())>> {
    OrNull<std::decay_t<decltype(*container.begin())>> found;
    for (const auto& item : container) {
        if (predicate(item)) found = item;
    }
    return found;
}

template<typename C, typename F>
auto first(const C& container, F predicate) -> std::decay_t<decltype(*container.begin())> {
    for (const auto& item : container) {
        if (predicate(item)) return item;
    }
    throw NoSuchElementException("Collection contains no element matching the predicate.");
}

template<typename C, typename F>
auto last(const C& container, F predicate) -> std::decay_t<decltype(*container.begin())> {
    std::optional<std::decay_t<decltype(*container.begin())>> found;
    for (const auto& item : container) {
        if (predicate(item)) found = item;
    }
    if (!found.has_value()) throw NoSuchElementException("Collection contains no element matching the predicate.");
    return *found;
}

// first() / last() without a predicate: the first and the last element, and Kotlin's NoSuchElementException for an empty
// receiver - `.front()` / `.back()` on an empty list was undefined behaviour, and a range and a sequence had neither.
template <typename T> struct IsKtoxList;
template<typename C>
std::string emptyReceiverMessage() {
    if constexpr (std::is_same_v<std::decay_t<C>, std::string>) return "Char sequence is empty.";
    else if constexpr (IsKtoxList<std::decay_t<C>>::value) return "List is empty.";
    else return "Collection is empty.";
}
template<typename C>
auto first(const C& container) -> std::decay_t<decltype(*container.begin())> {
    if (container.begin() == container.end()) throw NoSuchElementException(emptyReceiverMessage<C>());
    return *container.begin();
}
template<typename C>
auto last(const C& container) -> std::decay_t<decltype(*container.begin())> {
    if (container.begin() == container.end()) throw NoSuchElementException(emptyReceiverMessage<C>());
    auto it = container.begin();
    for (auto next = it; ++next != container.end();) it = next;
    return *it;
}
// A range's last is its own (step-aware, without walking it).
template<typename T>
T last(const Range<T>& range) {
    if (range.empty()) throw NoSuchElementException("Collection is empty.");
    return range.last();
}

template<typename C>
auto singleOrNull(const C& container) -> OrNull<std::decay_t<decltype(*container.begin())>> {
    if (container.size() != 1) return std::nullopt;
    return *container.begin();
}

template<typename C, typename F>
auto singleOrNull(const C& container, F predicate) -> OrNull<std::decay_t<decltype(*container.begin())>> {
    std::optional<std::decay_t<decltype(*container.begin())>> found;
    for (const auto& item : container) {
        if (!predicate(item)) continue;
        if (found.has_value()) return std::nullopt;
        found = item;
    }
    if (!found.has_value()) return std::nullopt;
    return *found;
}

// listOfNotNull / setOfNotNull: the arguments that are not null, in order - a value, an optional holding one, a
// non-null pointer. The element type is the first argument's value type (an optional's payload, a string literal as
// std::string) unless the call names it: `listOfNotNull<T>(...)`.
template<typename T> struct NotNullElementOf { using type = T; };
template<typename T> struct NotNullElementOf<std::optional<T>> { using type = T; };
template<> struct NotNullElementOf<std::nullopt_t> { using type = void; };
template<> struct NotNullElementOf<const char*> { using type = std::string; };
template<> struct NotNullElementOf<char*> { using type = std::string; };

template<typename... Args> struct NotNullElementType { using type = void; };
template<typename First, typename... Rest>
struct NotNullElementType<First, Rest...> {
    using candidate = typename NotNullElementOf<std::decay_t<First>>::type;
    using type = std::conditional_t<std::is_void_v<candidate>, typename NotNullElementType<Rest...>::type, candidate>;
};

template<typename Out>
void pushNotNull(Out&, std::nullopt_t) {}
template<typename Out, typename U>
void pushNotNull(Out& out, const std::optional<U>& value) { if (value.has_value()) out.push_back(*value); }
template<typename Out, typename U>
void pushNotNull(Out& out, const std::shared_ptr<U>& value) { if (value) out.push_back(value); }
template<typename Out, typename U>
void pushNotNull(Out& out, const U& value) { out.push_back(value); }

template<typename E = void, typename... Args>
auto listOfNotNull(const Args&... args) {
    using T = std::conditional_t<std::is_void_v<E>, typename NotNullElementType<Args...>::type, E>;
    List<T> out;
    (pushNotNull(out, args), ...);
    return out;
}

template<typename E = void, typename... Args>
auto setOfNotNull(const Args&... args) {
    using T = std::conditional_t<std::is_void_v<E>, typename NotNullElementType<Args...>::type, E>;
    LinkedSet<T> out;
    (pushNotNull(out, args), ...);
    return out;
}

// Spread / spreadArgs: the argument list of a call with a `*spread` in it, as the vararg parameter's List - a plain
// argument pushed once, a spread's elements in order. The element type is the first argument's (a spread's element
// type, a string literal as std::string) unless the call names it. A braced list cannot splice a runtime array,
// which is why a vararg parameter is a ktox::List and not a std::initializer_list.
template<typename C> struct Spread { const C& items; };
template<typename C> struct NotNullElementOf<Spread<C>> { using type = typename C::value_type; };

template<typename Out, typename C>
void pushSpread(Out& out, const Spread<C>& spread) { for (const auto& v : spread.items) out.push_back(v); }
template<typename Out, typename U>
void pushSpread(Out& out, const U& value) { out.push_back(value); }

template<typename E = void, typename... Args>
auto spreadArgs(const Args&... args) {
    using T = std::conditional_t<std::is_void_v<E>, typename NotNullElementType<Args...>::type, E>;
    List<T> out;
    (pushSpread(out, args), ...);
    return out;
}

template<typename C>
auto lastOrNull(const C& container) -> OrNull<std::decay_t<decltype(*container.begin())>> {
    if (container.begin() == container.end()) return std::nullopt;
    auto last = container.begin();
    for (auto it = container.begin(); it != container.end(); ++it) last = it;
    return *last;
}

// Declared ahead of its first use, for a call over a container of numbers (no namespace to find it by).
template<typename T>
int32_t compareValues(const T& a, const T& b);

// By compareValues (a declared compareTo through the reference): std::min_element on shared_ptrs ordered by address.
template<typename C>
auto minOrNull(const C& container) -> OrNull<std::decay_t<decltype(*container.begin())>> {
    if (container.begin() == container.end()) return std::nullopt;
    auto best = *container.begin();
    for (const auto& item : container) {
        if (compareValues(item, best) < 0) best = item;
    }
    return best;
}

template<typename C>
auto maxOrNull(const C& container) -> OrNull<std::decay_t<decltype(*container.begin())>> {
    if (container.begin() == container.end()) return std::nullopt;
    auto best = *container.begin();
    for (const auto& item : container) {
        if (compareValues(item, best) > 0) best = item;
    }
    return best;
}

// sumOf: sum of projected values
template<typename C, typename F>
auto sumOf(const C& container, F selector) {
    using R = std::decay_t<decltype(selector(*container.begin()))>;
    if constexpr (std::is_same_v<R, int32_t>) {
        int64_t total = 0;
        for (const auto& item : container) total = wrap32(total + selector(item));
        return static_cast<int32_t>(total);
    } else {
        R total{};
        for (const auto& item : container) total += selector(item);
        return total;
    }
}

// The value a fold accumulates from its initial one: a String literal's (`fold("") { }`) is a String. Deduced from the
// literal it was a `const char*`, which no step answering a String could be assigned to.
template<typename R>
using Accumulated = std::conditional_t<std::is_same_v<std::decay_t<R>, const char*>, std::string, R>;

// fold: accumulate with initial value and binary operation
template<typename C, typename R, typename F>
Accumulated<R> fold(const C& container, R initial, F operation) {
    Accumulated<R> acc = initial;
    for (const auto& item : container) acc = operation(acc, item);
    return acc;
}

// reduce: accumulate without initial value (uses first element)
template<typename C, typename F>
typename C::value_type reduce(const C& container, F operation) {
    if (container.empty()) throw UnsupportedOperationException("Empty collection can't be reduced.");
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
    List<std::decay_t<decltype(block(0, *container.begin()))>> result;
    result.reserve(container.size());
    int32_t index = 0;
    for (const auto& item : container) result.push_back(block(index++, item));
    return result;
}

// filterIndexed: filter with index
template<typename C, typename F>
ListResult<C> filterIndexed(const C& container, F predicate) {
    ListResult<C> result;
    int32_t index = 0;
    for (const auto& item : container) {
        if (predicate(index++, item)) result.push_back(item);
    }
    return result;
}

// An unchecked cast between a container of nullable elements and the container of the elements themselves (core's
// CAST_DROPS_ELEMENT_NULLS: `this as List<T>` in requireNoNulls, after every element was checked): the elements out of
// their optionals. Kotlin's cast changes nothing; here the element type is the container's.
template<typename T>
List<T> unwrapElements(const List<std::optional<T>>& list) {
    List<T> result;
    for (const auto& item : list) result.push_back(*item);
    return result;
}
template<typename T>
LinkedSet<T> unwrapElements(const LinkedSet<std::optional<T>>& set) {
    LinkedSet<T> result;
    for (const auto& item : set) result.add(*item);
    return result;
}
template<typename T>
Collection<T> unwrapElements(const Collection<std::optional<T>>& c) {
    if (c.heldSet()) return Collection<T>(unwrapElements(*c.heldSet()));
    return Collection<T>(unwrapElements(c.asList()));
}

// filterNotNull: removes nullopt values from a container of optional<T>
template<typename C>
auto filterNotNull(const C& container) {
    using T = typename C::value_type::value_type;
    List<T> result;
    for (const auto& item : container) {
        if (item.has_value()) result.emplace_back(*item);
    }
    return result;
}

// mapNotNull: maps each element with block and keeps only non-nullopt results. A block that never answers null
// (`mapNotNull { it }` over Ints) answers its values, every one kept.
template<typename C, typename F>
auto mapNotNull(const C& container, F block) {
    using R = std::decay_t<decltype(block(*container.begin()))>;
    List<typename NotNullElementOf<R>::type> result;
    for (const auto& item : container) {
        auto v = block(item);
        if constexpr (IsOptional<R>::value) {
            if (v.has_value()) result.emplace_back(std::move(*v));
        } else {
            result.emplace_back(std::move(v));
        }
    }
    return result;
}

// groupBy: group elements by key selector
template<typename C, typename F>
auto groupBy(const C& container, F keySelector) {
    using K = std::decay_t<decltype(keySelector(*container.begin()))>;
    using V = typename C::value_type;
    LinkedMap<K, List<V>> result;
    for (const auto& item : container) result[keySelector(item)].push_back(item);
    return result;
}

// associateBy: create map from key selector
// associateBy with a VALUE transform: `associateBy({ it.id }, { it.name })`.
template<typename C, typename F, typename G>
auto associateBy(const C& container, F keySelector, G valueTransform) {
    using K = std::decay_t<decltype(keySelector(*container.begin()))>;
    using V = std::decay_t<decltype(valueTransform(*container.begin()))>;
    LinkedMap<K, V> result;
    for (const auto& item : container) result[keySelector(item)] = valueTransform(item);
    return result;
}

// distinctBy: the first element for each distinct key, in order.
template<typename C, typename F>
ListResult<C> distinctBy(const C& container, F key) {
    using K = std::decay_t<decltype(key(*container.begin()))>;
    ListResult<C> result;
    LinkedSet<K> seen;
    for (const auto& item : container) {
        if (seen.add(key(item))) result.push_back(item);
    }
    return result;
}

// zipWithNext: each element paired with the one after it, or the transform of the two.
template<typename C>
auto zipWithNext(const C& container) {
    using T = typename C::value_type;
    List<std::pair<T, T>> result;
    auto it = container.begin();
    if (it == container.end()) return result;
    auto next = it;
    ++next;
    for (; next != container.end(); ++it, ++next) result.push_back({*it, *next});
    return result;
}
template<typename C, typename F>
auto zipWithNext(const C& container, F transform) {
    using R = std::decay_t<decltype(transform(*container.begin(), *container.begin()))>;
    List<R> result;
    auto it = container.begin();
    if (it == container.end()) return result;
    auto next = it;
    ++next;
    for (; next != container.end(); ++it, ++next) result.push_back(transform(*it, *next));
    return result;
}

// A sequence's `+` and `-`: lazily, as Kotlin's - the values and then the others; the values without the first equal
// to an element, or without every one in a collection.
template<typename T, typename D>
KtoxSequence<T> plusAll(const KtoxSequence<T>& seq, const D& elements) {
    return concat(seq, elements);
}
template<typename T, typename U>
KtoxSequence<T> plusElement(const KtoxSequence<T>& seq, const U& element) {
    return concat(seq, T(element));
}
template<typename T, typename U>
KtoxSequence<T> minusElement(const KtoxSequence<T>& seq, const U& element) {
    return seq.minus(T(element));
}
template<typename T, typename D>
KtoxSequence<T> minusAll(const KtoxSequence<T>& seq, const D& elements) {
    std::vector<T> drop(elements.begin(), elements.end());
    return seq.filter([drop](const T& value) {
        for (const auto& d : drop) {
            if (eq(value, d)) return false;
        }
        return true;
    });
}

// A sequence's maxWith, minWith, their OrNull forms and maxByOrNull / minByOrNull read its values once, as a list: the
// list helpers search with std::max_element, which walks twice, and a sequence's walk pulls once.
template<typename T, typename F>
auto maxWith(const KtoxSequence<T>& seq, F comparator) { return maxWith(seq.toList(), comparator); }
template<typename T, typename F>
auto minWith(const KtoxSequence<T>& seq, F comparator) { return minWith(seq.toList(), comparator); }
template<typename T, typename F>
auto maxWithOrNull(const KtoxSequence<T>& seq, F comparator) { return maxWithOrNull(seq.toList(), comparator); }
template<typename T, typename F>
auto minWithOrNull(const KtoxSequence<T>& seq, F comparator) { return minWithOrNull(seq.toList(), comparator); }
template<typename T, typename F>
auto maxByOrNull(const KtoxSequence<T>& seq, F selector) { return maxByOrNull(seq.toList(), selector); }
template<typename T, typename F>
auto minByOrNull(const KtoxSequence<T>& seq, F selector) { return minByOrNull(seq.toList(), selector); }

// A sequence's zipWithNext reads its values once, as a list: a second walk of one pipeline would share the first's pull.
template<typename T>
auto zipWithNext(const KtoxSequence<T>& seq) {
    return zipWithNext(seq.toList());
}
template<typename T, typename F>
auto zipWithNext(const KtoxSequence<T>& seq, F transform) {
    return zipWithNext(seq.toList(), transform);
}

// unzip: the Pair of the firsts and the seconds.
template<typename C>
auto unzip(const C& container) {
    using P = typename C::value_type;
    List<typename P::first_type> firsts;
    List<typename P::second_type> seconds;
    for (const auto& p : container) {
        firsts.push_back(p.first);
        seconds.push_back(p.second);
    }
    return std::make_pair(firsts, seconds);
}

template<typename C, typename F>
auto associateBy(const C& container, F keySelector) {
    using K = std::decay_t<decltype(keySelector(*container.begin()))>;
    using V = typename C::value_type;
    LinkedMap<K, V> result;
    for (const auto& item : container) result[keySelector(item)] = item;
    return result;
}

// associateWith: each element to the value the selector gives it, in the elements' order.
template<typename C, typename F>
auto associateWith(const C& container, F valueSelector) {
    using K = typename C::value_type;
    using V = std::decay_t<decltype(valueSelector(*container.begin()))>;
    LinkedMap<K, V> result;
    for (const auto& item : container) result[item] = valueSelector(item);
    return result;
}

// sortedBy / sortedByDescending: a NEW container sorted by a key selector, copied out first as sorted's is
template<typename C, typename F>
ListResult<C> sortedBy(const C& container, F selector) {
    ListResult<C> result(container.begin(), container.end());
    std::stable_sort(result.begin(), result.end(),
              [&](const auto& a, const auto& b) { return selector(a) < selector(b); });
    return result;
}

template<typename C, typename F>
ListResult<C> sortedByDescending(const C& container, F selector) {
    ListResult<C> result(container.begin(), container.end());
    std::stable_sort(result.begin(), result.end(),
              [&](const auto& a, const auto& b) { return selector(a) > selector(b); });
    return result;
}

// minByOrNull / maxByOrNull: find min/max element by key selector
template<typename C, typename F>
auto minByOrNull(const C& container, F selector)
    -> OrNull<typename C::value_type> {
    if (container.empty()) return std::nullopt;
    return *std::min_element(container.begin(), container.end(),
        [&](const auto& a, const auto& b) { return selector(a) < selector(b); });
}

template<typename C, typename F>
auto maxByOrNull(const C& container, F selector)
    -> OrNull<typename C::value_type> {
    if (container.empty()) return std::nullopt;
    return *std::max_element(container.begin(), container.end(),
        [&](const auto& a, const auto& b) { return selector(a) < selector(b); });
}

// kotlin.math's sign(x): -1.0 or 1.0 by the sign; a zero (either) or a NaN is itself. An integer's sign (`n.sign`,
// a property kotlin.math declares on Int and Long) is -1, 0 or 1 of its own type.
inline double sign(double x) { return x > 0 ? 1.0 : (x < 0 ? -1.0 : x); }
inline float sign(float x) { return x > 0 ? 1.0f : (x < 0 ? -1.0f : x); }
inline int32_t sign(int32_t x) { return x > 0 ? 1 : (x < 0 ? -1 : 0); }
inline int64_t sign(int64_t x) { return x > 0 ? 1 : (x < 0 ? -1 : 0); }
// kotlin.math's log(x, base): NaN for a base that is not positive, or is 1.
inline double log(double x, double base) {
    if (base <= 0.0 || base == 1.0) return std::numeric_limits<double>::quiet_NaN();
    return std::log(x) / std::log(base);
}

// maxOf / minOf { selector } and their OrNull forms: the largest / smallest SELECTED value (not the element), by
// Kotlin's comparison; maxOf / minOf throw on an empty collection.
template<typename C, typename F>
auto maxOfOrNullSelector(const C& container, F selector) -> std::optional<std::decay_t<decltype(selector(*container.begin()))>> {
    std::optional<std::decay_t<decltype(selector(*container.begin()))>> best;
    for (const auto& item : container) {
        auto v = selector(item);
        if (!best.has_value() || compareValues(v, *best) > 0) best = v;
    }
    return best;
}
template<typename C, typename F>
auto minOfOrNullSelector(const C& container, F selector) -> std::optional<std::decay_t<decltype(selector(*container.begin()))>> {
    std::optional<std::decay_t<decltype(selector(*container.begin()))>> best;
    for (const auto& item : container) {
        auto v = selector(item);
        if (!best.has_value() || compareValues(v, *best) < 0) best = v;
    }
    return best;
}
template<typename C, typename F>
auto maxOfSelector(const C& container, F selector) {
    auto best = maxOfOrNullSelector(container, selector);
    if (!best.has_value()) throw NoSuchElementException("Collection is empty.");
    return *best;
}
template<typename C, typename F>
auto minOfSelector(const C& container, F selector) {
    auto best = minOfOrNullSelector(container, selector);
    if (!best.has_value()) throw NoSuchElementException("Collection is empty.");
    return *best;
}

// Kotlin's trimMargin / trimIndent. The lines are Kotlin's (split at \r\n, \n or \r); the first and the last are
// dropped when blank; then trimMargin removes each line's leading whitespace and the margin prefix after it (a line
// without one is kept as it is), and trimIndent the indent every non-blank line shares.
inline std::vector<std::string> kotlinLines(const std::string& s) {
    std::vector<std::string> lines;
    std::string current;
    for (size_t i = 0; i < s.size(); ++i) {
        const char c = s[i];
        if (c == '\r' || c == '\n') {
            lines.push_back(current);
            current.clear();
            if (c == '\r' && i + 1 < s.size() && s[i + 1] == '\n') ++i;
        } else {
            current += c;
        }
    }
    lines.push_back(current);
    return lines;
}
inline bool isBlankLine(const std::string& line) {
    for (char c : line) {
        if (!std::isspace(static_cast<unsigned char>(c))) return false;
    }
    return true;
}
template<typename F>
std::string reindentLines(const std::string& s, F cut) {
    const auto lines = kotlinLines(s);
    std::string out;
    bool first = true;
    for (size_t i = 0; i < lines.size(); ++i) {
        if ((i == 0 || i + 1 == lines.size()) && isBlankLine(lines[i])) continue;
        if (!first) out += '\n';
        out += cut(lines[i]);
        first = false;
    }
    return out;
}
inline std::string trimMargin(const std::string& s, const std::string& marginPrefix = "|") {
    return reindentLines(s, [&](const std::string& line) {
        size_t start = 0;
        while (start < line.size() && std::isspace(static_cast<unsigned char>(line[start]))) ++start;
        if (start < line.size() && line.compare(start, marginPrefix.size(), marginPrefix) == 0) return line.substr(start + marginPrefix.size());
        return line;
    });
}
inline std::string trimIndent(const std::string& s) {
    size_t indent = std::string::npos;
    for (const auto& line : kotlinLines(s)) {
        if (isBlankLine(line)) continue;
        size_t width = 0;
        while (width < line.size() && std::isspace(static_cast<unsigned char>(line[width]))) ++width;
        indent = std::min(indent, width);
    }
    if (indent == std::string::npos) indent = 0;
    return reindentLines(s, [&](const std::string& line) { return line.size() > indent ? line.substr(indent) : std::string(); });
}

// mapIndexedNotNull: the block's non-null answers, given each index and element.
template<typename C, typename F>
auto mapIndexedNotNull(const C& container, F block) {
    using R = std::decay_t<decltype(block(0, *container.begin()))>;
    List<typename NotNullElementOf<R>::type> result;
    int32_t index = 0;
    for (const auto& item : container) {
        auto v = block(index++, item);
        if constexpr (IsOptional<R>::value) {
            if (v.has_value()) result.emplace_back(std::move(*v));
        } else {
            result.emplace_back(std::move(v));
        }
    }
    return result;
}

// orEmpty: a null collection or String as an empty one (a present one as itself).
template<typename C>
C orEmpty(const std::optional<C>& value) { return value.has_value() ? *value : C{}; }
template<typename C>
C orEmpty(const C& value) { return value; }

// ifEmpty / ifBlank: the default's answer when there is nothing in the receiver (or, for ifBlank, only whitespace).
template<typename C, typename F>
C ifEmpty(const C& value, F fallback) { return value.empty() ? C(fallback()) : value; }
template<typename F>
std::string ifBlank(const std::string& value, F fallback) {
    for (char c : value) {
        if (!std::isspace(static_cast<unsigned char>(c))) return value;
    }
    return std::string(fallback());
}

// A String's zip, with a String (a literal argument is a String here too): pairs of characters, or their transform.
template<typename F>
auto zip(const std::string& a, const std::string& b, F transform) -> List<std::decay_t<decltype(transform(a[0], b[0]))>> {
    List<std::decay_t<decltype(transform(a[0], b[0]))>> result;
    const auto n = std::min(a.size(), b.size());
    for (size_t i = 0; i < n; ++i) result.push_back(transform(a[i], b[i]));
    return result;
}
inline List<std::pair<char, char>> zip(const std::string& a, const std::string& b) {
    return zip(a, b, [](char x, char y) { return std::make_pair(x, y); });
}

// toMap: convert a list of pairs to a map, in the order the pairs come
template<typename K, typename V>
LinkedMap<K, V> toMap(const List<std::pair<K, V>>& pairs) {
    LinkedMap<K, V> result;
    for (const auto& p : pairs) result[p.first] = p.second;
    return result;
}
// A map's toMap: a NEW map of the same entries, in order.
template<typename K, typename V>
LinkedMap<K, V> toMap(const LinkedMap<K, V>& map) {
    return LinkedMap<K, V>(map.begin(), map.end());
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
bool containsValue(const LinkedMap<K, V>& map, const V& value) {
    for (const auto& p : map) if (eq(p.second, value)) return true;
    return false;
}

template<typename K, typename V, typename KP>
V getOrDefault(const LinkedMap<K, V>& map, const KP& key, const V& defaultValue) {
    auto it = map.find(key);
    return it != map.end() ? it->second : defaultValue;
}

template<typename K, typename V, typename KP, typename F>
V getOrElse(const LinkedMap<K, V>& map, const KP& key, F defaultBlock) {
    auto it = map.find(key);
    return it != map.end() ? it->second : defaultBlock();
}

// A list's and a String's getOrElse: the element at the index, else the default lambda's answer, given the index (a
// lambda that names none takes nothing). Only a map's was answered.
template<typename T, typename F>
T getOrElse(const List<T>& list, int32_t index, F defaultValue) {
    if (index >= 0 && static_cast<size_t>(index) < list.size()) return list[static_cast<size_t>(index)];
    if constexpr (std::is_invocable_v<F, int32_t>) {
        return T(defaultValue(index));
    } else {
        return T(defaultValue());
    }
}
template<typename F>
char getOrElse(const std::string& s, int32_t index, F defaultValue) {
    if (index >= 0 && static_cast<size_t>(index) < s.size()) return s[static_cast<size_t>(index)];
    if constexpr (std::is_invocable_v<F, int32_t>) {
        return static_cast<char>(defaultValue(index));
    } else {
        return static_cast<char>(defaultValue());
    }
}

// mapValues / mapKeys: the transform takes the ENTRY (`it.value`, `it.key`), as Kotlin's does. It took the value
// alone, so `mapValues { it.value.size }` did not compile.
template<typename K, typename V, typename F>
auto mapValues(const LinkedMap<K, V>& map, F transform)
    -> LinkedMap<K, std::decay_t<decltype(transform(*map.begin()))>> {
    LinkedMap<K, std::decay_t<decltype(transform(*map.begin()))>> result;
    for (const auto& p : map) result[p.first] = transform(p);
    return result;
}

template<typename K, typename V, typename F>
auto mapKeys(const LinkedMap<K, V>& map, F transform)
    -> LinkedMap<std::decay_t<decltype(transform(*map.begin()))>, V> {
    LinkedMap<std::decay_t<decltype(transform(*map.begin()))>, V> result;
    for (const auto& p : map) result[transform(p)] = p.second;
    return result;
}

template<typename K, typename V, typename F>
LinkedMap<K, V> filterKeys(const LinkedMap<K, V>& map, F predicate) {
    LinkedMap<K, V> result;
    for (const auto& p : map) if (predicate(p.first)) result[p.first] = p.second;
    return result;
}

template<typename K, typename V, typename F>
LinkedMap<K, V> filterValues(const LinkedMap<K, V>& map, F predicate) {
    LinkedMap<K, V> result;
    for (const auto& p : map) if (predicate(p.second)) result[p.first] = p.second;
    return result;
}

// Kotlin's Map.keys is a Set: a `Set<K>` holds it, `keys == setOf(..)` compares as sets, `keys - other` answers a set.
// (A List answered: `val ks: Set<Int> = m.keys` did not convert.)
template<typename K, typename V>
LinkedSet<K> keys(const LinkedMap<K, V>& map) {
    LinkedSet<K> result;
    for (const auto& p : map) result.push_back(p.first);
    return result;
}

template<typename K, typename V>
List<V> values(const LinkedMap<K, V>& map) {
    List<V> result;
    result.reserve(map.size());
    for (const auto& p : map) result.push_back(p.second);
    return result;
}

// String utilities (additional)
inline bool is_blank(const std::string& s) {
    return std::all_of(s.begin(), s.end(), [](unsigned char c) { return std::isspace(c); });
}

// isNullOrBlank / isNullOrEmpty on a value that may be null, and on one that never is (`"x".isNullOrBlank()`, which
// Kotlin allows): read as an optional, the second did not compile.
inline bool isNullOrBlank(const std::string& s) { return is_blank(s); }
inline bool isNullOrBlank(const std::optional<std::string>& s) { return !s.has_value() || is_blank(*s); }
inline bool isNullOrEmpty(const std::string& s) { return s.empty(); }
template <typename C, typename = decltype(std::declval<const C&>().empty())>
bool isNullOrEmpty(const C& c) { return c.empty(); }
template <typename C>
bool isNullOrEmpty(const std::optional<C>& c) { return !c.has_value() || isNullOrEmpty(*c); }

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

// Kotlin's `"...".format(args)` / `String.format(f, args)`: Java's Formatter, the part of its spec a program spells by
// hand. `%[index$][flags][width][.precision]conversion` - flags `-#+ 0,(`, conversions b B s S c C d o x X e E f g
// G h H % n. Rounding is Java's HALF_UP on the value's exact decimal expansion (the C library's is half-even), so
// the digits are taken with twenty extra places and rounded by hand. A `d` on a non-integer, a missing argument and
// an unknown conversion throw IllegalArgumentException (Java's IllegalFormat family extends it). Each argument
// arrives as a FormatArg: what it is decides what a conversion may do with it.
struct FormatArg {
    enum Kind { None, Boolean, Character, Integer, Floating, Text } kind = None;
    bool b = false;
    char c = 0;
    int64_t i = 0;
    bool int32 = false;
    double d = 0;
    std::string s;
    FormatArg(std::nullopt_t) : kind(None) {}
    FormatArg(const Null&) : kind(None) {}
    FormatArg(bool v) : kind(Boolean), b(v) {}
    FormatArg(char v) : kind(Character), c(v) {}
    FormatArg(int8_t v) : kind(Integer), i(v), int32(true) {}
    FormatArg(int16_t v) : kind(Integer), i(v), int32(true) {}
    FormatArg(int32_t v) : kind(Integer), i(v), int32(true) {}
    FormatArg(int64_t v) : kind(Integer), i(v), int32(false) {}
    FormatArg(uint8_t v) : kind(Integer), i(v), int32(true) {}
    FormatArg(uint16_t v) : kind(Integer), i(v), int32(true) {}
    FormatArg(uint32_t v) : kind(Integer), i(static_cast<int64_t>(v)), int32(false) {}
    FormatArg(uint64_t v) : kind(Integer), i(static_cast<int64_t>(v)), int32(false) {}
    FormatArg(double v) : kind(Floating), d(v) {}
    FormatArg(float v) : kind(Floating), d(v) {}
    FormatArg(const std::string& v) : kind(Text), s(v) {}
    FormatArg(const char* v) : kind(Text), s(v) {}
    template <size_t N>
    FormatArg(const char (&v)[N]) : kind(Text), s(v) {}
    template <typename T>
    FormatArg(const std::optional<T>& v) : FormatArg(v.has_value() ? FormatArg(*v) : FormatArg(std::nullopt)) {}
    // A value held as Any: what it holds decides, as Kotlin's formatter asks the value it is handed.
    FormatArg(const Any& v);
    template <typename T>
    FormatArg(const T& v) : kind(Text), s(ktox::toString(v)) {}
};

inline std::string formatPad(const std::string& text, const std::string& flags, int width) {
    if (width < 0 || static_cast<int>(text.size()) >= width) return text;
    std::string fill(width - text.size(), ' ');
    return flags.find('-') != std::string::npos ? text + fill : fill + text;
}

inline std::string formatGroup(const std::string& digits) {
    std::string out;
    for (size_t i = 0; i < digits.size(); ++i) {
        if (i > 0 && (digits.size() - i) % 3 == 0) out += ',';
        out += digits[i];
    }
    return out;
}

// A signed number's text: `body` the digits (a decimal point and fraction included), `intDigits` its integer part
// (empty when the body has no groupable integer part).
inline std::string formatNumber(bool negative, std::string body, const std::string& flags, int width, const std::string& intDigits) {
    if (!intDigits.empty() && flags.find(',') != std::string::npos) body = formatGroup(intDigits) + body.substr(intDigits.size());
    std::string sign, tail;
    if (negative) {
        if (flags.find('(') != std::string::npos) { sign = "("; tail = ")"; } else sign = "-";
    } else if (flags.find('+') != std::string::npos) {
        sign = "+";
    } else if (flags.find(' ') != std::string::npos) {
        sign = " ";
    }
    if (flags.find('0') != std::string::npos && width > static_cast<int>(sign.size() + body.size() + tail.size())) {
        body = std::string(width - sign.size() - body.size() - tail.size(), '0') + body;
    }
    return formatPad(sign + body + tail, flags, width);
}

// The SHORTEST decimal spelling of a non-negative finite double, as its significant digits and the position of the
// decimal point among them (`pointPos` digits precede it: 0.00125 is "125" at -2). Java's Formatter rounds THESE
// digits half-up (2.675 prints "2.68" where the exact expansion snprintf rounds gives "2.67"), and std::to_chars
// spells them.
struct FormatDigits {
    std::string digits;
    int pointPos;
};

inline FormatDigits formatDigits(double abs) {
    if (abs == 0) return {"0", 1};
    char buffer[64];
    auto result = std::to_chars(buffer, buffer + sizeof(buffer), abs);
    std::string text(buffer, result.ptr);
    auto e = text.find_first_of("eE");
    std::string mantissa = e == std::string::npos ? text : text.substr(0, e);
    int exponent = e == std::string::npos ? 0 : std::atoi(text.c_str() + e + 1);
    auto dot = mantissa.find('.');
    std::string integer = dot == std::string::npos ? mantissa : mantissa.substr(0, dot);
    std::string fraction = dot == std::string::npos ? "" : mantissa.substr(dot + 1);
    std::string digits = integer + fraction;
    int pointPos = static_cast<int>(integer.size()) + exponent;
    size_t lead = 0;
    while (lead < digits.size() && digits[lead] == '0') ++lead;
    digits = digits.substr(lead);
    pointPos -= static_cast<int>(lead);
    while (!digits.empty() && digits.back() == '0') digits.pop_back();
    if (digits.empty()) return {"0", 1};
    return {digits, pointPos};
}

// Keeps the first `keep` significant digits, rounding HALF_UP on the next; a carry out of the first digit adds one
// and moves the point.
inline FormatDigits formatKeep(const FormatDigits& d, int keep) {
    if (keep < 0) return {"", d.pointPos};
    if (keep >= static_cast<int>(d.digits.size())) return d;
    std::string kept = d.digits.substr(0, keep);
    int pointPos = d.pointPos;
    if (d.digits[keep] >= '5') {
        int k = static_cast<int>(kept.size()) - 1;
        bool carry = true;
        while (k >= 0 && carry) {
            if (kept[k] == '9') { kept[k] = '0'; } else { kept[k] += 1; carry = false; }
            --k;
        }
        if (carry) { kept = "1" + kept; pointPos += 1; }
    }
    return {kept, pointPos};
}

// Fixed notation with p decimals.
inline std::string formatFixed(double abs, int p) {
    FormatDigits d = formatDigits(abs);
    d = formatKeep(d, d.pointPos + p);
    std::string integer, fraction;
    if (d.pointPos <= 0) {
        integer = "0";
        fraction = std::string(-d.pointPos, '0') + d.digits;
    } else {
        integer = d.digits.substr(0, d.pointPos) + std::string(std::max(0, d.pointPos - static_cast<int>(d.digits.size())), '0');
        fraction = static_cast<int>(d.digits.size()) > d.pointPos ? d.digits.substr(d.pointPos) : "";
    }
    fraction = (fraction + std::string(p, '0')).substr(0, p);
    return p == 0 ? integer : integer + "." + fraction;
}

// Scientific notation with p decimals: d.ddd e+xx.
inline std::string formatExp(double abs, int p, bool upper) {
    FormatDigits d = formatKeep(formatDigits(abs), p + 1);
    std::string digits = d.digits + std::string(std::max(0, p + 1 - static_cast<int>(d.digits.size())), '0');
    int exponent = abs == 0 ? 0 : d.pointPos - 1;
    std::string text(1, digits[0]);
    if (p > 0) text += "." + digits.substr(1, p);
    std::string ed = std::to_string(std::abs(exponent));
    if (ed.size() < 2) ed = "0" + ed;
    return text + (upper ? "E" : "e") + (exponent < 0 ? "-" : "+") + ed;
}

inline std::string formatRadix(uint64_t n, int radix) {
    if (n == 0) return "0";
    std::string out;
    while (n > 0) {
        out += "0123456789abcdef"[n % radix];
        n /= radix;
    }
    std::reverse(out.begin(), out.end());
    return out;
}

inline std::string formatKindName(const FormatArg& a) {
    switch (a.kind) {
        case FormatArg::None: return "null";
        case FormatArg::Boolean: return "boolean";
        case FormatArg::Character: return "char";
        case FormatArg::Integer: return "number";
        case FormatArg::Floating: return "number";
        default: return "string";
    }
}

inline std::string formatOne(const FormatArg& a, const std::string& flags, int width, int precision, char conv) {
    char lower = static_cast<char>(std::tolower(static_cast<unsigned char>(conv)));
    bool upper = conv != lower;
    std::string text;
    auto mismatch = [&]() { return IllegalArgumentException(std::string(1, conv) + " != " + formatKindName(a)); };
    switch (lower) {
        case 'b':
            text = a.kind == FormatArg::None ? "false" : (a.kind == FormatArg::Boolean ? (a.b ? "true" : "false") : "true");
            if (precision >= 0) text = text.substr(0, precision);
            text = formatPad(text, flags, width);
            break;
        case 'h': {
            if (a.kind == FormatArg::None) text = "null";
            else {
                int32_t h = a.kind == FormatArg::Text ? hashCode(a.s) : a.kind == FormatArg::Integer ? (a.int32 ? hashCode(static_cast<int32_t>(a.i)) : hashCode(a.i)) : a.kind == FormatArg::Floating ? hashCode(a.d) : a.kind == FormatArg::Boolean ? hashCode(a.b) : hashCode(a.c);
                text = formatRadix(static_cast<uint32_t>(h), 16);
            }
            if (precision >= 0) text = text.substr(0, precision);
            text = formatPad(text, flags, width);
            break;
        }
        case 's':
            switch (a.kind) {
                case FormatArg::None: text = "null"; break;
                case FormatArg::Boolean: text = a.b ? "true" : "false"; break;
                case FormatArg::Character: text = std::string(1, a.c); break;
                case FormatArg::Integer: text = ktox::toString(a.i); break;
                case FormatArg::Floating: text = ktox::toString(a.d); break;
                default: text = a.s;
            }
            if (precision >= 0) text = text.substr(0, precision);
            text = formatPad(text, flags, width);
            break;
        case 'c':
            if (a.kind == FormatArg::None) text = "null";
            else if (a.kind == FormatArg::Character) text = std::string(1, a.c);
            else if (a.kind == FormatArg::Integer) text = std::string(1, static_cast<char>(a.i));
            else if (a.kind == FormatArg::Text && a.s.size() == 1) text = a.s;
            else throw mismatch();
            text = formatPad(text, flags, width);
            break;
        case 'd': {
            if (a.kind != FormatArg::Integer) throw mismatch();
            uint64_t magnitude = a.i < 0 ? static_cast<uint64_t>(-(a.i + 1)) + 1 : static_cast<uint64_t>(a.i);
            std::string digits = std::to_string(magnitude);
            text = formatNumber(a.i < 0, digits, flags, width, digits);
            break;
        }
        case 'o':
        case 'x': {
            if (a.kind != FormatArg::Integer) throw mismatch();
            int radix = lower == 'x' ? 16 : 8;
            // A negative Int is its 32-bit two's complement, a negative Long its 64-bit one.
            uint64_t n = a.int32 ? static_cast<uint64_t>(static_cast<uint32_t>(a.i)) : static_cast<uint64_t>(a.i);
            std::string body = formatRadix(n, radix);
            std::string prefix = flags.find('#') != std::string::npos ? (radix == 16 ? "0x" : "0") : "";
            if (flags.find('0') != std::string::npos && width > static_cast<int>(prefix.size() + body.size())) body = std::string(width - prefix.size() - body.size(), '0') + body;
            text = formatPad(prefix + body, flags, width);
            break;
        }
        case 'f':
        case 'e':
        case 'g': {
            if (a.kind != FormatArg::Floating) throw mismatch();
            double v = a.d;
            if (std::isnan(v)) { text = formatPad("NaN", flags, width); break; }
            if (std::isinf(v)) {
                std::string inf = v > 0 ? (flags.find('+') != std::string::npos ? "+Infinity" : "Infinity") : (flags.find('(') != std::string::npos ? "(Infinity)" : "-Infinity");
                text = formatPad(inf, flags, width);
                break;
            }
            bool negative = std::signbit(v);
            double abs = std::fabs(v);
            if (lower == 'f') {
                std::string fixed = formatFixed(abs, precision < 0 ? 6 : precision);
                text = formatNumber(negative, fixed, flags, width, fixed.substr(0, fixed.find('.')));
            } else if (lower == 'e') {
                text = formatNumber(negative, formatExp(abs, precision < 0 ? 6 : precision, upper), flags, width, "");
            } else {
                // %g: p significant digits; the ROUNDED magnitude decides between the two notations.
                int p = precision < 0 ? 6 : (precision == 0 ? 1 : precision);
                FormatDigits rounded = formatKeep(formatDigits(abs), p);
                int exponent = abs == 0 ? 0 : rounded.pointPos - 1;
                if (exponent >= -4 && exponent < p) {
                    std::string plain = formatFixed(abs, std::max(0, p - 1 - exponent));
                    text = formatNumber(negative, plain, flags, width, plain.substr(0, plain.find('.')));
                } else {
                    text = formatNumber(negative, formatExp(abs, p - 1, upper), flags, width, "");
                }
            }
            break;
        }
        default:
            throw IllegalArgumentException(std::string("Conversion = '") + conv + "'");
    }
    if (upper) for (auto& ch : text) ch = static_cast<char>(std::toupper(static_cast<unsigned char>(ch)));
    return text;
}

inline std::string formatArgs(const std::string& fmt, const std::vector<FormatArg>& args) {
    std::string out;
    size_t i = 0, nextArg = 0, n = fmt.size();
    while (i < n) {
        if (fmt[i] != '%') {
            size_t j = fmt.find('%', i);
            if (j == std::string::npos) j = n;
            out.append(fmt, i, j - i);
            i = j;
            continue;
        }
        size_t k = i + 1;
        size_t digitsStart = k;
        while (k < n && std::isdigit(static_cast<unsigned char>(fmt[k]))) ++k;
        int argIndex = -1;
        if (k < n && fmt[k] == '$' && k > digitsStart) {
            argIndex = std::atoi(fmt.substr(digitsStart, k - digitsStart).c_str()) - 1;
            ++k;
        } else {
            k = digitsStart;
        }
        std::string flags;
        while (k < n && std::strchr("-#+ 0,(", fmt[k]) != nullptr) flags += fmt[k++];
        int width = -1;
        if (k < n && std::isdigit(static_cast<unsigned char>(fmt[k]))) {
            width = 0;
            while (k < n && std::isdigit(static_cast<unsigned char>(fmt[k]))) width = width * 10 + (fmt[k++] - '0');
        }
        int precision = -1;
        if (k < n && fmt[k] == '.') {
            ++k;
            precision = 0;
            while (k < n && std::isdigit(static_cast<unsigned char>(fmt[k]))) precision = precision * 10 + (fmt[k++] - '0');
        }
        if (k >= n || !(std::isalpha(static_cast<unsigned char>(fmt[k])) || fmt[k] == '%')) {
            throw IllegalArgumentException("Unknown format specifier at " + std::to_string(i) + " in '" + fmt + "'");
        }
        char conv = fmt[k++];
        std::string spec = fmt.substr(i, k - i);
        i = k;
        if (conv == '%') { out += formatPad("%", flags, width); continue; }
        if (conv == 'n') { out += '\n'; continue; }
        size_t index = argIndex >= 0 ? static_cast<size_t>(argIndex) : nextArg++;
        if (index >= args.size()) throw IllegalArgumentException("Format specifier '" + spec + "'");
        out += formatOne(args[index], flags, width, precision, conv);
    }
    return out;
}

template <typename... Args>
std::string format(const std::string& fmt, const Args&... args) {
    std::vector<FormatArg> collected{FormatArg(args)...};
    return formatArgs(fmt, collected);
}

inline std::string str_repeat(const std::string& s, int32_t n) {
    std::string result;
    result.reserve(s.size() * n);
    for (int32_t i = 0; i < n; ++i) result += s;
    return result;
}

// substring(start[, end]): Kotlin's bounds - begin <= end <= length - or StringIndexOutOfBoundsException, where
// std::string::substr clamped the end (`"abc".substr(0, 5)` was "abc") and threw std::out_of_range past it.
inline std::string substring(const std::string& s, int32_t start, int32_t end) {
    auto length = static_cast<int32_t>(s.size());
    if (start < 0 || end > length || start > end) {
        throw StringIndexOutOfBoundsException(
            "begin " + std::to_string(start) + ", end " + std::to_string(end) + ", length " + std::to_string(length));
    }
    return s.substr(static_cast<size_t>(start), static_cast<size_t>(end - start));
}
inline std::string substring(const std::string& s, int32_t start) {
    return substring(s, start, static_cast<int32_t>(s.size()));
}

// String contains (substring check) — also accepts const char* to avoid generic template mismatch
inline bool contains(const std::string& s, const std::string& sub) {
    return s.find(sub) != std::string::npos;
}

// `'c' in "str"`: a Char in a String.
inline bool contains(const std::string& s, char c) { return s.find(c) != std::string::npos; }
inline bool contains(const char* s, char c) { return std::string(s).find(c) != std::string::npos; }
inline bool contains(const std::string& s, const char* sub) {
    return s.find(sub) != std::string::npos;
}

// -------------------------------------------------------------------------
// KtoxSequence<T> — lazy pull-based sequence for Kotlin .asSequence() chains.
//
// Each instance wraps a *generator factory*: a callable that returns a new
// generator (a callable that yields the next value each time it is invoked,
// returning std::nullopt to signal end-of-stream).  Intermediate operations
// compose factories without reading any data; terminal operations call the
// factory once and pull elements one-at-a-time through the full pipeline.
//
// Short-circuit terminals (any, all, find, take, contains, elementAt) stop
// consuming the upstream the moment they have their answer.
//
// The transpiler emits `ktox::asSequence(t)` for `.asSequence()` calls and
// the same `ktox::filter(receiver, fn)` etc. for chained operations.  Those
// standalone helpers are overloaded below to accept a KtoxSequence<T> and
// delegate to the appropriate sequence method.
// -------------------------------------------------------------------------

template<typename T>
class KtoxSequence {
public:
    using Value      = T;
    using GenResult  = std::optional<T>;
    using Generator  = std::function<GenResult()>;
    using GenFactory = std::function<Generator()>;

    using value_type = T;

    explicit KtoxSequence(GenFactory factory) : _factory(std::move(factory)) {}

    // A walk of the sequence, as a `for` over it and the runtime's container helpers make one: each walk runs the
    // pipeline afresh and pulls one value at a time, as Kotlin's iterator does.
    class Walk {
    public:
        using iterator_category = std::input_iterator_tag;
        using value_type = T;
        using difference_type = std::ptrdiff_t;
        using pointer = const T*;
        using reference = const T&;
        Walk() = default;
        explicit Walk(Generator generator) : generator_(std::make_shared<Generator>(std::move(generator))) { advance(); }
        const T& operator*() const { return *current_; }
        const T* operator->() const { return &*current_; }
        Walk& operator++() {
            advance();
            return *this;
        }
        Walk operator++(int) {
            Walk before = *this;
            advance();
            return before;
        }
        // Only the end is equal to the end: a walk is over when it has no value left.
        bool operator==(const Walk& other) const { return !current_.has_value() && !other.current_.has_value(); }
        bool operator!=(const Walk& other) const { return !(*this == other); }

    private:
        void advance() {
            auto next = (*generator_)();
            current_.reset();
            if (next.has_value()) current_.emplace(std::move(*next));
        }
        std::shared_ptr<Generator> generator_;
        std::optional<T> current_;
    };
    using iterator = Walk;
    using const_iterator = Walk;
    Walk begin() const { return Walk(_factory()); }
    Walk end() const { return Walk(); }
    // One fresh pull of the values, for what walks the sequence by hand (its iterator(), a flatMap's outer walk).
    Generator generator() const { return _factory(); }
    // count() and none() as a container answers them: a walk to the end, and a look for a first value.
    std::size_t size() const { return static_cast<std::size_t>(count()); }
    bool empty() const { return !_factory()().has_value(); }

    // Wrap a list as a lazy sequence. The sequence and each generator hold the list itself, so nothing they read
    // can dangle, and a change made to the list before a terminal operation runs is seen, as Kotlin's asSequence
    // sees it.
    static KtoxSequence<T> of(const List<T>& items) {
        return KtoxSequence<T>([items]() {
            auto next = std::make_shared<std::size_t>(0);
            return [items, next]() -> GenResult {
                if (*next >= items.size()) return std::nullopt;
                return items[(*next)++];
            };
        });
    }

    // Kotlin's generateSequence(seed, next): the seed, then next(previous) until it answers null.
    template<typename F>
    static KtoxSequence<T> generate(T seed, F next) {
        return KtoxSequence<T>([seed, next]() {
            auto current = std::make_shared<std::optional<T>>(seed);
            auto started = std::make_shared<bool>(false);
            return [current, started, next]() -> GenResult {
                if (!*started) {
                    *started = true;
                    return *current;
                }
                if (!current->has_value()) return std::nullopt;
                std::optional<T> following = next(**current);
                *current = following;
                return *current;
            };
        });
    }

    // -----------------------------------------------------------------------
    // Intermediate operations
    // -----------------------------------------------------------------------

    template<typename Pred>
    KtoxSequence<T> filter(Pred pred) const {
        auto factory = _factory;
        return KtoxSequence<T>([factory, pred]() {
            auto gen = factory();
            return [gen, pred]() mutable -> GenResult {
                auto v = gen();
                while (v.has_value() && !pred(*v)) v = gen();
                return v;
            };
        });
    }

    template<typename Pred>
    KtoxSequence<T> filterNot(Pred pred) const {
        return filter([pred](const T& x) { return !pred(x); });
    }

    template<typename F>
    auto map(F transform) const -> KtoxSequence<decltype(transform(std::declval<T>()))> {
        using R = decltype(transform(std::declval<T>()));
        auto factory = _factory;
        return KtoxSequence<R>([factory, transform]() {
            auto gen = factory();
            return [gen, transform]() mutable -> std::optional<R> {
                auto v = gen();
                if (!v.has_value()) return std::nullopt;
                return transform(*v);
            };
        });
    }

    // transform must return std::optional<R>; elements for which it returns
    // std::nullopt are skipped.  The element type of the result sequence is R.
    template<typename F>
    auto mapNotNull(F transform) const -> KtoxSequence<typename decltype(transform(std::declval<T>()))::value_type> {
        auto factory = _factory;
        return KtoxSequence<typename decltype(transform(std::declval<T>()))::value_type>([factory, transform]() {
            auto gen = factory();
            return [gen, transform]() mutable {
                using R = typename decltype(transform(std::declval<T>()))::value_type;
                auto v = gen();
                while (v.has_value()) {
                    auto r = transform(*v);
                    if (r.has_value()) return r;
                    v = gen();
                }
                return std::optional<R>{};
            };
        });
    }

    // Kotlin's first(): the first value, or NoSuchElementException on an empty sequence.
    T front() const {
        auto gen = _factory();
        auto value = gen();
        if (!value.has_value()) throw NoSuchElementException("Sequence is empty.");
        return *value;
    }

    // chunked(size): lazily, lists of `size` values (the last shorter), as Kotlin's.
    KtoxSequence<List<T>> chunked(int32_t size) const {
        auto factory = _factory;
        return KtoxSequence<List<T>>([factory, size]() {
            auto gen = factory();
            return [gen, size]() mutable -> std::optional<List<T>> {
                List<T> chunk;
                for (int32_t i = 0; i < size; ++i) {
                    auto v = gen();
                    if (!v.has_value()) break;
                    chunk.push_back(*v);
                }
                if (chunk.empty()) return std::nullopt;
                return chunk;
            };
        });
    }

    KtoxSequence<T> take(int32_t n) const {
        requireElementCount(n);
        auto factory = _factory;
        return KtoxSequence<T>([factory, n]() {
            auto gen = factory();
            auto remaining = std::make_shared<int32_t>(n);
            return [gen, remaining]() mutable -> GenResult {
                if (*remaining <= 0) return std::nullopt;
                --(*remaining);
                return gen();
            };
        });
    }

    template<typename Pred>
    KtoxSequence<T> takeWhile(Pred pred) const {
        auto factory = _factory;
        return KtoxSequence<T>([factory, pred]() {
            auto gen = factory();
            auto done = std::make_shared<bool>(false);
            return [gen, pred, done]() mutable -> GenResult {
                if (*done) return std::nullopt;
                auto v = gen();
                if (!v.has_value() || !pred(*v)) { *done = true; return std::nullopt; }
                return v;
            };
        });
    }

    KtoxSequence<T> drop(int32_t n) const {
        requireElementCount(n);
        auto factory = _factory;
        return KtoxSequence<T>([factory, n]() {
            auto gen = factory();
            auto toDrop = std::make_shared<int32_t>(n);
            return [gen, toDrop]() mutable -> GenResult {
                while (*toDrop > 0) { --(*toDrop); auto v = gen(); if (!v.has_value()) return std::nullopt; }
                return gen();
            };
        });
    }

    template<typename Pred>
    KtoxSequence<T> dropWhile(Pred pred) const {
        auto factory = _factory;
        return KtoxSequence<T>([factory, pred]() {
            auto gen = factory();
            auto dropping = std::make_shared<bool>(true);
            return [gen, pred, dropping]() mutable -> GenResult {
                while (*dropping) {
                    auto v = gen();
                    if (!v.has_value()) return std::nullopt;
                    if (!pred(*v)) { *dropping = false; return v; }
                }
                return gen();
            };
        });
    }

    KtoxSequence<T> distinct() const {
        auto factory = _factory;
        return KtoxSequence<T>([factory]() {
            auto gen = factory();
            auto seen = std::make_shared<std::unordered_set<T>>();
            return [gen, seen]() mutable -> GenResult {
                auto v = gen();
                while (v.has_value()) {
                    if (seen->insert(*v).second) return v;
                    v = gen();
                }
                return std::nullopt;
            };
        });
    }

    template<typename Action>
    KtoxSequence<T> onEach(Action action) const {
        return map([action](const T& x) { action(x); return x; });
    }

    KtoxSequence<T> reversed() const {
        return KtoxSequence<T>::of(toVector_reversed_());
    }

    KtoxSequence<T> sorted() const {
        auto v = toVector();
        std::stable_sort(v.begin(), v.end());
        return KtoxSequence<T>::of(v);
    }

    template<typename Key>
    KtoxSequence<T> sortedBy(Key keySelector) const {
        auto v = toVector();
        std::stable_sort(v.begin(), v.end(), [keySelector](const T& a, const T& b) {
            return keySelector(a) < keySelector(b);
        });
        return KtoxSequence<T>::of(v);
    }

    // -----------------------------------------------------------------------
    // Terminal operations
    // -----------------------------------------------------------------------

    std::vector<T> toVector() const {
        std::vector<T> result;
        auto gen = _factory();
        for (auto v = gen(); v.has_value(); v = gen()) result.push_back(*v);
        return result;
    }

    // toList / toMutableList — C++ equivalent of Kotlin's toList()
    List<T> toList() const { return List<T>(toVector()); }

    template<typename Action>
    void forEach(Action action) const {
        auto gen = _factory();
        for (auto v = gen(); v.has_value(); v = gen()) action(*v);
    }

    template<typename R, typename Op>
    Accumulated<R> fold(R initial, Op operation) const {
        Accumulated<R> acc = initial;
        auto gen = _factory();
        for (auto v = gen(); v.has_value(); v = gen()) acc = operation(acc, *v);
        return acc;
    }

    template<typename Op>
    T reduce(Op operation) const {
        auto gen = _factory();
        auto first = gen();
        if (!first.has_value()) throw UnsupportedOperationException("Empty sequence can't be reduced.");
        T acc = *first;
        for (auto v = gen(); v.has_value(); v = gen()) acc = operation(acc, *v);
        return acc;
    }

    template<typename Pred>
    bool any(Pred pred) const {
        auto gen = _factory();
        for (auto v = gen(); v.has_value(); v = gen()) if (pred(*v)) return true;
        return false;
    }

    template<typename Pred>
    bool all(Pred pred) const {
        auto gen = _factory();
        for (auto v = gen(); v.has_value(); v = gen()) if (!pred(*v)) return false;
        return true;
    }

    template<typename Pred>
    bool none(Pred pred) const { return !any(pred); }

    template<typename Pred>
    int32_t count(Pred pred) const {
        int32_t n = 0;
        auto gen = _factory();
        for (auto v = gen(); v.has_value(); v = gen()) if (pred(*v)) ++n;
        return n;
    }

    int32_t count() const {
        int32_t n = 0;
        auto gen = _factory();
        for (auto v = gen(); v.has_value(); v = gen()) ++n;
        return n;
    }

    template<typename Pred>
    std::optional<T> find(Pred pred) const {
        auto gen = _factory();
        for (auto v = gen(); v.has_value(); v = gen()) if (pred(*v)) return v;
        return std::nullopt;
    }

    T first() const {
        auto v = _factory()();
        if (!v.has_value()) throw NoSuchElementException("Sequence is empty.");
        return *v;
    }

    template<typename Pred>
    T first(Pred pred) const {
        auto v = find(pred);
        if (!v.has_value()) throw NoSuchElementException("No element matching predicate.");
        return *v;
    }

    std::optional<T> firstOrNull() const {
        return _factory()();
    }

    template<typename Pred>
    std::optional<T> firstOrNull(Pred pred) const { return find(pred); }

    T last() const {
        auto v = toVector();
        if (v.empty()) throw NoSuchElementException("Sequence is empty.");
        return v.back();
    }

    std::optional<T> lastOrNull() const {
        auto v = toVector();
        return v.empty() ? std::nullopt : std::optional<T>(v.back());
    }

    bool contains(const T& element) const {
        auto gen = _factory();
        for (auto v = gen(); v.has_value(); v = gen()) if (*v == element) return true;
        return false;
    }

    KtoxSequence<T> asSequence() const { return *this; }

    // minus(element): the values without the first one equal to it, lazily, as Kotlin's.
    KtoxSequence<T> minus(const T& element) const {
        auto factory = _factory;
        return KtoxSequence<T>([factory, element]() {
            auto gen = factory();
            auto removed = std::make_shared<bool>(false);
            return Generator([gen, element, removed]() mutable -> GenResult {
                for (auto v = gen(); v.has_value(); v = gen()) {
                    if (!*removed && eq(*v, element)) {
                        *removed = true;
                        continue;
                    }
                    return v;
                }
                return std::nullopt;
            });
        });
    }

private:
    GenFactory _factory;

    std::vector<T> toVector_reversed_() const {
        auto v = toVector();
        std::reverse(v.begin(), v.end());
        return v;
    }
};

// asSequence: wrap a list as a lazy KtoxSequence
template<typename T>
KtoxSequence<T> asSequence(const List<T>& v);

// A sequence's iterator(): the values pulled one at a time, the next one looked at only when asked about.
template<typename T>
struct SequenceIteratorImpl : Iterator<T>::Impl {
    typename KtoxSequence<T>::Generator generator;
    std::optional<T> ahead;
    bool looked = false;
    explicit SequenceIteratorImpl(typename KtoxSequence<T>::Generator values) : generator(std::move(values)) {}
    void look() {
        if (looked) return;
        auto next = generator();
        ahead.reset();
        if (next.has_value()) ahead.emplace(std::move(*next));
        looked = true;
    }
    bool hasNext() override {
        look();
        return ahead.has_value();
    }
    T next() override {
        look();
        if (!ahead.has_value()) throw NoSuchElementException("the sequence has no next element");
        looked = false;
        return *ahead;
    }
};
template<typename T>
Iterator<T> iterator(const KtoxSequence<T>& seq) {
    return Iterator<T>{std::make_shared<SequenceIteratorImpl<T>>(seq.generator())};
}

// Kotlin's Iterator.asSequence(): the values the iterator has left, walked once - a second walk throws, as Kotlin's
// constrained sequence does.
template<typename T>
KtoxSequence<T> asSequence(const Iterator<T>& it);
template<typename T>
KtoxSequence<T> Iterator<T>::asSequence() const {
    return ktox::asSequence(*this);
}
template<typename T>
KtoxSequence<T> asSequence(const Iterator<T>& it) {
    auto used = std::make_shared<bool>(false);
    return KtoxSequence<T>([it, used]() {
        if (*used) throw IllegalStateException("This sequence can be consumed only once.");
        *used = true;
        return typename KtoxSequence<T>::Generator([it]() -> std::optional<T> {
            if (!it.hasNext()) return std::nullopt;
            return it.next();
        });
    });
}

// emptySequence(): a sequence of nothing.
template<typename T>
KtoxSequence<T> emptySequence() {
    return KtoxSequence<T>::of(List<T>{});
}

// A sequence and an element, or a sequence and more elements (`sq + 4`, `sq.plus(listOf(5))`): lazily, the sequence's
// values and then the others.
template<typename T, typename Tail>
KtoxSequence<T> concatSequence(const KtoxSequence<T>& seq, Tail tail) {
    return KtoxSequence<T>([seq, tail]() {
        auto head = std::make_shared<typename KtoxSequence<T>::Generator>(seq.generator());
        auto rest = std::make_shared<std::optional<std::vector<T>>>();
        auto at = std::make_shared<std::size_t>(0);
        return typename KtoxSequence<T>::Generator([head, rest, at, tail]() -> std::optional<T> {
            if (!rest->has_value()) {
                auto next = (*head)();
                if (next.has_value()) return next;
                rest->emplace(tail());
            }
            if (*at >= (**rest).size()) return std::nullopt;
            return (**rest)[(*at)++];
        });
    });
}
template<typename T, typename U, typename = std::enable_if_t<std::is_convertible_v<U, T>>>
KtoxSequence<T> concat(const KtoxSequence<T>& seq, const U& element) {
    return concatSequence(seq, [element]() { return std::vector<T>{T(element)}; });
}
template<typename T, typename C, typename = decltype(std::declval<const C&>().begin()), typename = void>
KtoxSequence<T> concat(const KtoxSequence<T>& seq, const C& elements) {
    return concatSequence(seq, [elements]() { return std::vector<T>(elements.begin(), elements.end()); });
}
template<typename T>
KtoxSequence<T> concat(const KtoxSequence<T>& seq, const KtoxSequence<T>& more) {
    return concatSequence(seq, [more]() { return more.toVector(); });
}

// asIterable(): the elements as the Iterable a C++ List is - a list itself, a map its entries.
template<typename T>
List<T> asIterable(const List<T>& list) {
    return list;
}
template<typename K, typename V>
List<std::pair<K, V>> asIterable(const LinkedMap<K, V>& map) {
    return List<std::pair<K, V>>(map.begin(), map.end());
}
template<typename C>
auto asIterable(const C& container) {
    using T = std::decay_t<decltype(*container.begin())>;
    return List<T>(container.begin(), container.end());
}

// A String's asSequence(): its characters. A sequence's: itself.
inline KtoxSequence<char> asSequence(const std::string& text) {
    return KtoxSequence<char>::of(List<char>(text.begin(), text.end()));
}
template<typename T>
KtoxSequence<T> asSequence(const KtoxSequence<T>& seq) {
    return seq;
}

// A map's asSequence() and asIterable(): its entries, read as each walk begins (a copy of the map shares its store).
template<typename K, typename V>
KtoxSequence<std::pair<K, V>> asSequence(const LinkedMap<K, V>& map) {
    using Entry = std::pair<K, V>;
    return KtoxSequence<Entry>([map]() {
        auto entries = std::make_shared<std::vector<Entry>>(map.begin(), map.end());
        auto next = std::make_shared<std::size_t>(0);
        return typename KtoxSequence<Entry>::Generator([entries, next]() -> std::optional<Entry> {
            if (*next >= entries->size()) return std::nullopt;
            return (*entries)[(*next)++];
        });
    });
}

// A set's: its elements, read as each walk begins.
template<typename T>
KtoxSequence<T> asSequence(const LinkedSet<T>& set) {
    return KtoxSequence<T>([set]() {
        auto values = std::make_shared<std::vector<T>>(set.begin(), set.end());
        auto next = std::make_shared<std::size_t>(0);
        return typename KtoxSequence<T>::Generator([values, next]() -> std::optional<T> {
            if (*next >= values->size()) return std::nullopt;
            return (*values)[(*next)++];
        });
    });
}

// A sequence's flatMap and flatten: lazily, the values of each inner sequence or iterable in turn.
template<typename E, typename T, typename F>
KtoxSequence<E> flatMapSequence(const KtoxSequence<T>& seq, F block) {
    return KtoxSequence<E>([seq, block]() {
        using Inner = std::decay_t<decltype(block(std::declval<const T&>()))>;
        using At = std::decay_t<decltype(std::declval<const Inner&>().begin())>;
        auto outer = std::make_shared<typename KtoxSequence<T>::Generator>(seq.generator());
        auto inner = std::make_shared<std::optional<Inner>>();
        auto at = std::make_shared<std::optional<At>>();
        return typename KtoxSequence<E>::Generator([outer, inner, at, block]() -> std::optional<E> {
            while (true) {
                if (inner->has_value()) {
                    At& walk = **at;
                    if (walk != (**inner).end()) {
                        E value = *walk;
                        ++walk;
                        return value;
                    }
                }
                auto next = (*outer)();
                if (!next.has_value()) return std::nullopt;
                inner->reset();
                inner->emplace(block(*next));
                at->reset();
                at->emplace((**inner).begin());
            }
        });
    });
}
template<typename T, typename F>
auto flatMap(const KtoxSequence<T>& seq, F block) {
    using Inner = std::decay_t<decltype(block(std::declval<const T&>()))>;
    using E = std::decay_t<decltype(*std::declval<const Inner&>().begin())>;
    return flatMapSequence<E>(seq, block);
}
template<typename Inner>
auto flatten(const KtoxSequence<Inner>& seq) {
    using E = std::decay_t<decltype(*std::declval<const Inner&>().begin())>;
    return flatMapSequence<E>(seq, [](const Inner& inner) { return inner; });
}

// A range's sequence: its values, lazily as the list's are.
template<typename T>
KtoxSequence<T> asSequence(const Range<T>& r) {
    List<T> values;
    for (auto v : r) values.push_back(v);
    return asSequence(values);
}

// sequenceOf(a, b, c): the values, as a sequence. A string literal's element is the String it writes: the type deduced
// from `"a"` is a char array, which no sequence can hold.
template<typename T>
struct SequenceElementOf {
    using type = std::decay_t<T>;
};
template<std::size_t N>
struct SequenceElementOf<char[N]> {
    using type = std::string;
};
template<>
struct SequenceElementOf<const char*> {
    using type = std::string;
};
template<typename T, typename... Rest>
KtoxSequence<typename SequenceElementOf<T>::type> sequenceOf(const T& first, const Rest&... rest) {
    using E = typename SequenceElementOf<T>::type;
    return asSequence(List<E>{E(first), static_cast<E>(rest)...});
}

template<typename T>
List<T> groupingElements(const KtoxSequence<T>& source) { return source.toList(); }

template<typename T>
KtoxSequence<T> asSequence(const List<T>& v) {
    return KtoxSequence<T>::of(v);
}

// Overloads of collection helpers that accept KtoxSequence as the first arg.
// These mirror the Lua dispatch-patch strategy: the transpiler always emits
// ktox::filter(receiver, fn) regardless of whether receiver is a vector or a
// sequence; these overloads ensure the right method is called in each case.

template<typename T, typename Pred>
KtoxSequence<T> filter(const KtoxSequence<T>& seq, Pred pred) { return seq.filter(pred); }

template<typename T, typename F>
auto map(const KtoxSequence<T>& seq, F f) { return seq.map(f); }

template<typename T>
KtoxSequence<T> take(const KtoxSequence<T>& seq, int32_t n) { return seq.take(n); }

template<typename T>
KtoxSequence<T> drop(const KtoxSequence<T>& seq, int32_t n) { return seq.drop(n); }

template<typename T, typename Pred>
KtoxSequence<T> takeWhile(const KtoxSequence<T>& seq, Pred pred) { return seq.takeWhile(pred); }

template<typename T, typename Pred>
KtoxSequence<T> dropWhile(const KtoxSequence<T>& seq, Pred pred) { return seq.dropWhile(pred); }

template<typename T>
KtoxSequence<T> distinct(const KtoxSequence<T>& seq) { return seq.distinct(); }

template<typename T>
KtoxSequence<T> reversed(const KtoxSequence<T>& seq) { return seq.reversed(); }

template<typename T>
KtoxSequence<T> sorted(const KtoxSequence<T>& seq) { return seq.sorted(); }

template<typename T, typename Action>
void forEach(const KtoxSequence<T>& seq, Action action) { seq.forEach(action); }

template<typename T, typename R, typename Op>
Accumulated<R> fold(const KtoxSequence<T>& seq, R init, Op op) { return seq.fold(init, op); }

template<typename T, typename Op>
T reduce(const KtoxSequence<T>& seq, Op op) { return seq.reduce(op); }

template<typename T, typename Pred>
bool any(const KtoxSequence<T>& seq, Pred pred) { return seq.any(pred); }
// A sequence's any(): whether it yields a first value, which is all it computes.
template<typename T>
bool any(const KtoxSequence<T>& seq) { return seq.any([](const T&) { return true; }); }

template<typename T, typename Pred>
bool all(const KtoxSequence<T>& seq, Pred pred) { return seq.all(pred); }

// `generateSequence(seed) { next }`: the runtime's lazy sequence over the generator.
template<typename T, typename F, typename = std::enable_if_t<!std::is_invocable_v<T>>>
KtoxSequence<std::decay_t<T>> generateSequence(T seed, F next) {
    return KtoxSequence<std::decay_t<T>>::generate(seed, next);
}

// What a seed function answers, a value or the optional of one: the element type of the sequence it starts.
template<typename T>
struct SeedValueOf {
    using type = T;
};
template<typename T>
struct SeedValueOf<std::optional<T>> {
    using type = T;
};

// `generateSequence(seedFunction) { next }`: each walk asks the seed function at its first pull, then next(previous) at
// each pull after it, until one answers null, as Kotlin's generator does.
template<typename S, typename F, typename = std::enable_if_t<std::is_invocable_v<S>>, typename = void>
auto generateSequence(S seedFunction, F next) {
    using T = typename SeedValueOf<std::decay_t<decltype(seedFunction())>>::type;
    return KtoxSequence<T>([seedFunction, next]() {
        auto current = std::make_shared<std::optional<T>>();
        auto started = std::make_shared<bool>(false);
        return typename KtoxSequence<T>::Generator([seedFunction, next, current, started]() mutable -> std::optional<T> {
            if (!*started) {
                *started = true;
                *current = std::optional<T>(seedFunction());
                return *current;
            }
            if (!current->has_value()) return std::nullopt;
            *current = std::optional<T>(next(**current));
            return *current;
        });
    });
}
// `generateSequence { next }`: what the function answers until it answers null, walked once, as Kotlin's.
template<typename F>
auto generateSequence(F next) {
    using T = typename std::decay_t<decltype(next())>::value_type;
    auto used = std::make_shared<bool>(false);
    return KtoxSequence<T>([next, used]() {
        if (*used) throw IllegalStateException("This sequence can be consumed only once.");
        *used = true;
        return typename KtoxSequence<T>::Generator([next]() mutable -> std::optional<T> { return next(); });
    });
}

// A sequence's own lazy takeWhile / dropWhile; the list helpers materialized nothing they could read.
template<typename T, typename Pred>
KtoxSequence<T> take_while(const KtoxSequence<T>& seq, Pred pred) { return seq.takeWhile(pred); }
template<typename T, typename Pred>
KtoxSequence<T> drop_while(const KtoxSequence<T>& seq, Pred pred) { return seq.dropWhile(pred); }

template<typename T, typename Pred>
bool none(const KtoxSequence<T>& seq, Pred pred) { return seq.none(pred); }

template<typename T, typename Pred>
int32_t count(const KtoxSequence<T>& seq, Pred pred) { return seq.count(pred); }

template<typename T, typename Pred>
std::optional<T> find(const KtoxSequence<T>& seq, Pred pred) { return seq.find(pred); }

template<typename T>
List<T> toList(const KtoxSequence<T>& seq) { return seq.toList(); }
template<typename T>
T first(const KtoxSequence<T>& seq) { return seq.first(); }
template<typename T>
T last(const KtoxSequence<T>& seq) { return seq.last(); }
template<typename T, typename Pred>
T first(const KtoxSequence<T>& seq, Pred pred) { return seq.first(pred); }
template<typename T>
std::optional<T> firstOrNull(const KtoxSequence<T>& seq) { return seq.firstOrNull(); }
template<typename T, typename Pred>
std::optional<T> firstOrNull(const KtoxSequence<T>& seq, Pred pred) { return seq.firstOrNull(pred); }
template<typename T>
int32_t count(const KtoxSequence<T>& seq) { return seq.count(); }
// A sequence's sum: an Int's wraps at 32 bits, as a list's does.
template<typename T>
T sum(const KtoxSequence<T>& seq) {
    if constexpr (std::is_same_v<T, int32_t>) {
        int64_t total = 0;
        seq.forEach([&](const T& v) { total = wrap32(total + v); });
        return static_cast<int32_t>(total);
    } else {
        T total{};
        seq.forEach([&](const T& v) { total += v; });
        return total;
    }
}
template<typename T>
KtoxSequence<List<T>> chunked(const KtoxSequence<T>& seq, int32_t size) { return seq.chunked(size); }

// Kotlin's toList and toMutableList on a collection: a NEW list holding its elements. Answering the receiver itself
// would share it, so a change to the copy would change the original.
template<typename C>
auto toList(const C& elements) {
    using T = std::remove_cvref_t<decltype(*elements.begin())>;
    return List<T>(elements.begin(), elements.end());
}

// StringBuilder: Kotlin's, with its members under their Kotlin names. The text is shared like a List's store, so a
// `val` holding one (a const here) still appends; `length` is kept in step with the text for the property read.
// `buildString { }` lowers to one (core).
// kotlin.random's Random. A seeded one is XorWowRandom(seed.toInt(), (seed shr 32).toInt()), bit for bit, and each
// member is kotlin.random.Random's own algorithm over it, so a seeded program answers the JVM's values; C++'s int64_t
// holds every Long, so nextLong is exact too. The default Random is one such generator seeded from the clock, shared by
// every use. A copy shares its state, as a Kotlin reference does.
class Random {
public:
    explicit Random(int64_t seed) : state_(std::make_shared<State>()) {
        const int32_t seed1 = static_cast<int32_t>(seed);
        const int32_t seed2 = static_cast<int32_t>(seed >> 32);
        State& s = *state_;
        s.x = seed1;
        s.y = seed2;
        s.z = 0;
        s.w = 0;
        s.v = ~seed1;
        s.addend = static_cast<int32_t>((static_cast<uint32_t>(seed1) << 10) ^ (static_cast<uint32_t>(seed2) >> 4));
        if ((s.x | s.y | s.z | s.w | s.v) == 0) throw IllegalArgumentException("Initial state must have at least one non-zero element.");
        for (int i = 0; i < 64; ++i) nextInt();
    }

    int32_t nextInt() const {
        State& s = *state_;
        uint32_t t = static_cast<uint32_t>(s.x);
        t = t ^ (t >> 2);
        s.x = s.y;
        s.y = s.z;
        s.z = s.w;
        const uint32_t v0 = static_cast<uint32_t>(s.v);
        s.w = static_cast<int32_t>(v0);
        t = (t ^ (t << 1)) ^ v0 ^ (v0 << 4);
        s.v = static_cast<int32_t>(t);
        s.addend = static_cast<int32_t>(static_cast<uint32_t>(s.addend) + 362437u);
        return static_cast<int32_t>(t + static_cast<uint32_t>(s.addend));
    }
    int32_t nextBits(int32_t bitCount) const {
        const int32_t r = nextInt();
        if (bitCount == 0) return 0;
        if (bitCount >= 32) return r;
        return static_cast<int32_t>(static_cast<uint32_t>(r) >> (32 - bitCount));
    }
    int32_t nextInt(int32_t until) const { return nextInt(0, until); }
    int32_t nextInt(int32_t from, int32_t until) const {
        if (!(until > from)) throw IllegalArgumentException(rangeEmpty(std::to_string(from), std::to_string(until)));
        const int32_t n = static_cast<int32_t>(static_cast<uint32_t>(until) - static_cast<uint32_t>(from));
        if (n > 0 || n == INT32_MIN) {
            int32_t rnd;
            const uint32_t un = static_cast<uint32_t>(n);
            if ((un & (0u - un)) == un) {
                rnd = nextBits(fastLog2(n));
            } else {
                int32_t v;
                int32_t bits;
                do {
                    bits = static_cast<int32_t>(static_cast<uint32_t>(nextInt()) >> 1);
                    v = bits % n;
                } while (static_cast<int32_t>(static_cast<uint32_t>(bits) - static_cast<uint32_t>(v) + static_cast<uint32_t>(n - 1)) < 0);
                rnd = v;
            }
            return static_cast<int32_t>(static_cast<uint32_t>(from) + static_cast<uint32_t>(rnd));
        }
        for (;;) {
            const int32_t rnd = nextInt();
            if (rnd >= from && rnd < until) return rnd;
        }
    }
    int64_t nextLong() const {
        const int64_t hi = nextInt();
        const int64_t lo = nextInt();
        return static_cast<int64_t>((static_cast<uint64_t>(hi) << 32) + static_cast<uint64_t>(lo));
    }
    int64_t nextLong(int64_t until) const { return nextLong(0, until); }
    int64_t nextLong(int64_t from, int64_t until) const {
        if (!(until > from)) throw IllegalArgumentException(rangeEmpty(std::to_string(from), std::to_string(until)));
        const int64_t n = static_cast<int64_t>(static_cast<uint64_t>(until) - static_cast<uint64_t>(from));
        if (n > 0) {
            int64_t rnd;
            const uint64_t un = static_cast<uint64_t>(n);
            if ((un & (0u - un)) == un) {
                const int32_t nLow = static_cast<int32_t>(n);
                const int32_t nHigh = static_cast<int32_t>(static_cast<uint64_t>(n) >> 32);
                if (nLow != 0) {
                    rnd = static_cast<int64_t>(static_cast<uint32_t>(nextBits(fastLog2(nLow))));
                } else if (nHigh == 1) {
                    rnd = static_cast<int64_t>(static_cast<uint32_t>(nextInt()));
                } else {
                    rnd = (static_cast<int64_t>(nextBits(fastLog2(nHigh))) << 32) + static_cast<int64_t>(static_cast<uint32_t>(nextInt()));
                }
            } else {
                int64_t v;
                int64_t bits;
                do {
                    bits = static_cast<int64_t>(static_cast<uint64_t>(nextLong()) >> 1);
                    v = bits % n;
                } while (static_cast<int64_t>(static_cast<uint64_t>(bits) - static_cast<uint64_t>(v) + static_cast<uint64_t>(n - 1)) < 0);
                rnd = v;
            }
            return static_cast<int64_t>(static_cast<uint64_t>(from) + static_cast<uint64_t>(rnd));
        }
        for (;;) {
            const int64_t rnd = nextLong();
            if (rnd >= from && rnd < until) return rnd;
        }
    }
    bool nextBoolean() const { return nextBits(1) != 0; }
    float nextFloat() const { return static_cast<float>(nextBits(24)) / static_cast<float>(1 << 24); }
    double nextDouble() const {
        const int64_t high = nextBits(26);
        const int64_t low = nextBits(27);
        return static_cast<double>((high << 27) + low) / static_cast<double>(int64_t(1) << 53);
    }
    double nextDouble(double until) const { return nextDouble(0.0, until); }
    double nextDouble(double from, double until) const {
        if (!(until > from)) throw IllegalArgumentException(rangeEmpty(ktox::toString(from), ktox::toString(until)));
        const double size = until - from;
        double r;
        if (std::isinf(size) && std::isfinite(from) && std::isfinite(until)) {
            const double r1 = nextDouble() * (until / 2 - from / 2);
            r = from + r1 + r1;
        } else {
            r = from + nextDouble() * size;
        }
        return r >= until ? std::nextafter(until, -std::numeric_limits<double>::infinity()) : r;
    }
    List<int8_t> nextBytes(int32_t size) const {
        List<int8_t> bytes;
        int32_t position = 0;
        for (int32_t step = 0; step < size / 4; ++step) {
            const uint32_t value = static_cast<uint32_t>(nextInt());
            for (int k = 0; k < 4; ++k) bytes.push_back(static_cast<int8_t>(value >> (8 * k)));
            position += 4;
        }
        const int32_t remainder = size - position;
        const uint32_t last = static_cast<uint32_t>(nextBits(remainder * 8));
        for (int32_t i = 0; i < remainder; ++i) bytes.push_back(static_cast<int8_t>(last >> (i * 8)));
        return bytes;
    }

private:
    struct State {
        int32_t x, y, z, w, v, addend;
    };
    std::shared_ptr<State> state_;

    static int32_t fastLog2(int32_t value) {
        if (value < 0) return 31;
        int32_t r = -1;
        while (value > 0) {
            value >>= 1;
            ++r;
        }
        return r;
    }
    static std::string rangeEmpty(const std::string& from, const std::string& until) {
        return "Random range is empty: [" + from + ", " + until + ").";
    }
};

// The default Random: one generator seeded from the clock, shared by every use.
inline const Random& defaultRandom() {
    static const Random instance(static_cast<int64_t>(std::chrono::high_resolution_clock::now().time_since_epoch().count()));
    return instance;
}

// The no-argument random, randomOrNull, shuffled and shuffle: drawn from the default Random. The forms taking a Random
// are the Kotlin-written runtime's, which draw as the JVM draws.
template<typename C>
auto random(const C& container) {
    using T = std::decay_t<decltype(*container.begin())>;
    std::vector<T> values(container.begin(), container.end());
    if (values.empty()) throw NoSuchElementException("Collection is empty.");
    return values[static_cast<std::size_t>(defaultRandom().nextInt(static_cast<int32_t>(values.size())))];
}
template<typename C>
auto randomOrNull(const C& container) {
    using T = std::decay_t<decltype(*container.begin())>;
    std::vector<T> values(container.begin(), container.end());
    if (values.empty()) return std::optional<T>();
    return std::optional<T>(values[static_cast<std::size_t>(defaultRandom().nextInt(static_cast<int32_t>(values.size())))]);
}
template<typename T>
void shuffle(const List<T>& list) {
    for (int32_t i = static_cast<int32_t>(list.size()) - 1; i >= 1; --i) {
        const int32_t j = defaultRandom().nextInt(i + 1);
        T held = list[static_cast<std::size_t>(j)];
        list[static_cast<std::size_t>(j)] = list[static_cast<std::size_t>(i)];
        list[static_cast<std::size_t>(i)] = held;
    }
}
template<typename C>
auto shuffled(const C& container) {
    using T = std::decay_t<decltype(*container.begin())>;
    List<T> out(container.begin(), container.end());
    shuffle(out);
    return out;
}

class StringBuilder {
public:
    StringBuilder() : text_(std::make_shared<std::string>()) {}
    explicit StringBuilder(const std::string& initial) : text_(std::make_shared<std::string>(initial)) { length = size32(); }
    explicit StringBuilder(const char* initial) : StringBuilder(std::string(initial)) {}
    template<typename T>
    const StringBuilder& append(const T& value) const { *text_ += ktox::toString(value); length = size32(); return *this; }
    template<size_t N>
    const StringBuilder& append(const char (&value)[N]) const { *text_ += value; length = size32(); return *this; }
    const StringBuilder& appendLine() const { *text_ += '\n'; length = size32(); return *this; }
    template<typename T>
    const StringBuilder& appendLine(const T& value) const { append(value); return appendLine(); }
    std::string toString() const { return *text_; }
    // Handed where a CharSequence is taken (a std::string here): the characters it holds as it is handed over.
    operator std::string() const { return *text_; }
    int32_t size() const { return size32(); }
    bool empty() const { return text_->empty(); }
    bool isEmpty() const { return text_->empty(); }
    bool isNotEmpty() const { return !text_->empty(); }
    const StringBuilder& clear() const { text_->clear(); length = 0; return *this; }
    template<typename T>
    const StringBuilder& insert(int32_t index, const T& value) const {
        text_->insert(static_cast<size_t>(index), ktox::toString(value));
        length = size32();
        return *this;
    }
    template<size_t N>
    const StringBuilder& insert(int32_t index, const char (&value)[N]) const {
        text_->insert(static_cast<size_t>(index), value);
        length = size32();
        return *this;
    }
    const StringBuilder& reverse() const { std::reverse(text_->begin(), text_->end()); return *this; }
    const StringBuilder& deleteAt(int32_t index) const { text_->erase(static_cast<size_t>(index), 1); length = size32(); return *this; }
    char get(int32_t index) const { return (*text_)[static_cast<size_t>(index)]; }
    char operator[](int32_t index) const { return get(index); }
    // setLength: Kotlin's - truncates, or pads with the NUL character.
    void setLength(int32_t n) const { text_->resize(static_cast<size_t>(n), '\0'); length = size32(); }
    int32_t indexOf(const std::string& s, int32_t startIndex = 0) const { return ktox::indexOfElement(*text_, s, std::max<int32_t>(0, startIndex)); }
    int32_t lastIndexOf(const std::string& s) const {
        const auto i = text_->rfind(s);
        return i == std::string::npos ? -1 : static_cast<int32_t>(i);
    }
    int32_t lastIndexOf(const std::string& s, int32_t startIndex) const {
        if (startIndex < 0) return -1;
        const auto i = text_->rfind(s, static_cast<size_t>(startIndex));
        return i == std::string::npos ? -1 : static_cast<int32_t>(i);
    }
    std::string substring(int32_t startIndex) const { return ktox::substring(*text_, startIndex); }
    std::string substring(int32_t startIndex, int32_t endIndex) const { return ktox::substring(*text_, startIndex, endIndex); }
    // subSequence: the characters from startIndex up to (not including) endIndex, as the string a CharSequence is here.
    std::string subSequence(int32_t startIndex, int32_t endIndex) const { return substring(startIndex, endIndex); }
    void set(int32_t index, char c) const { (*text_)[static_cast<size_t>(index)] = c; }
    void setCharAt(int32_t index, char c) const { set(index, c); }
    const StringBuilder& deleteRange(int32_t startIndex, int32_t endIndex) const {
        text_->erase(static_cast<size_t>(startIndex), static_cast<size_t>(endIndex - startIndex));
        length = size32();
        return *this;
    }
    mutable int32_t length = 0;
private:
    int32_t size32() const { return static_cast<int32_t>(text_->size()); }
    std::shared_ptr<std::string> text_;
};

inline std::string toString(const StringBuilder& builder) { return builder.toString(); }

// substringBefore / substringAfter and their -Last faces: Kotlin's, the missing-delimiter value defaulting to the
// string itself. A Char delimiter is a one-character string.
inline std::string substringBefore(const std::string& s, const std::string& delimiter, const std::string& missing) {
    const auto i = s.find(delimiter);
    return i == std::string::npos ? missing : s.substr(0, i);
}
inline std::string substringBefore(const std::string& s, const std::string& delimiter) { return substringBefore(s, delimiter, s); }
inline std::string substringBefore(const std::string& s, char delimiter) { return substringBefore(s, std::string(1, delimiter), s); }
inline std::string substringAfter(const std::string& s, const std::string& delimiter, const std::string& missing) {
    const auto i = s.find(delimiter);
    return i == std::string::npos ? missing : s.substr(i + delimiter.size());
}
inline std::string substringAfter(const std::string& s, const std::string& delimiter) { return substringAfter(s, delimiter, s); }
inline std::string substringAfter(const std::string& s, char delimiter) { return substringAfter(s, std::string(1, delimiter), s); }
inline std::string substringBeforeLast(const std::string& s, const std::string& delimiter, const std::string& missing) {
    const auto i = s.rfind(delimiter);
    return i == std::string::npos ? missing : s.substr(0, i);
}
inline std::string substringBeforeLast(const std::string& s, const std::string& delimiter) { return substringBeforeLast(s, delimiter, s); }
inline std::string substringBeforeLast(const std::string& s, char delimiter) { return substringBeforeLast(s, std::string(1, delimiter), s); }
inline std::string substringAfterLast(const std::string& s, const std::string& delimiter, const std::string& missing) {
    const auto i = s.rfind(delimiter);
    return i == std::string::npos ? missing : s.substr(i + delimiter.size());
}
inline std::string substringAfterLast(const std::string& s, const std::string& delimiter) { return substringAfterLast(s, delimiter, s); }
inline std::string substringAfterLast(const std::string& s, char delimiter) { return substringAfterLast(s, std::string(1, delimiter), s); }

// The fold family beyond fold/reduce: runningFold (scan), foldIndexed, foldRight, reduceRight, reduceIndexed,
// runningReduce - each Kotlin's, the empty-receiver reductions throwing as Kotlin's do.
template<typename C, typename R, typename F>
auto runningFold(const C& container, R initial, F operation) {
    List<Accumulated<R>> out;
    Accumulated<R> acc = initial;
    out.push_back(acc);
    for (const auto& item : container) {
        acc = operation(acc, item);
        out.push_back(acc);
    }
    return out;
}
template<typename C, typename R, typename F>
auto scan(const C& container, R initial, F operation) { return runningFold(container, initial, operation); }
template<typename C, typename R, typename F>
Accumulated<R> foldIndexed(const C& container, R initial, F operation) {
    int32_t index = 0;
    Accumulated<R> acc = initial;
    for (const auto& item : container) acc = operation(index++, acc, item);
    return acc;
}

// Kotlin's flatMapIndexed: the lists each (index, element) answers, concatenated.
template<typename C, typename F>
auto flatMapIndexed(const C& container, F block) {
    using Inner = std::decay_t<decltype(block(0, *container.begin()))>;
    using E = std::decay_t<decltype(*std::declval<Inner>().begin())>;
    std::vector<E> out;
    int32_t index = 0;
    for (const auto& item : container) {
        for (const auto& e : block(index++, item)) out.push_back(e);
    }
    return List<E>(std::move(out));
}

// Kotlin's toDouble / toFloat on any receiver: a String parses, a number widens - `it.toDouble()` on a `T : Number`
// is one spelling for both.
// The runtime's one primitive (core's RUNTIME_PRIMITIVE, java.lang.Double.parseDouble in the Kotlin-written grammar):
// a decimal the grammar validated, correctly rounded.
inline double parseDecimalDouble(const std::string& s) { return std::strtod(s.c_str(), nullptr); }
// A text that is no double is Kotlin's NumberFormatException (an IllegalArgumentException), with Kotlin's message;
// std::stod threw std::invalid_argument, which no Kotlin clause names. (A program's own toDouble is the Kotlin-written
// grammar's, declared into its file; these answer the runtime's internal reads.)
inline double toDouble(const std::string& s) {
    const auto value = ktox::toDoubleOrNull(s);
    if (!value.has_value()) throw ktox::NumberFormatException(s.empty() ? std::string("empty String") : "For input string: \"" + s + "\"");
    return *value;
}
inline std::optional<float> toFloatOrNull(const std::string& s) {
    const auto value = ktox::toDoubleOrNull(s);
    if (!value.has_value()) return std::nullopt;
    return static_cast<float>(*value);
}
inline float toFloat(const std::string& s) { return static_cast<float>(toDouble(s)); }
template<typename T, typename = std::enable_if_t<std::is_arithmetic_v<T>>>
double toDouble(T value) { return static_cast<double>(value); }
template<typename T, typename = std::enable_if_t<std::is_arithmetic_v<T>>>
float toFloat(T value) { return static_cast<float>(value); }
// toShort / toByte on a `T : Number`: an integral number keeps its low bits, a floating one is its toInt's.
template<typename T, typename = std::enable_if_t<std::is_arithmetic_v<T>>>
int16_t toShort(T value) {
    if constexpr (std::is_floating_point_v<T>) return static_cast<int16_t>(toInt32(value));
    else return static_cast<int16_t>(value);
}
template<typename T, typename = std::enable_if_t<std::is_arithmetic_v<T>>>
int8_t toByte(T value) {
    if constexpr (std::is_floating_point_v<T>) return static_cast<int8_t>(toInt32(value));
    else return static_cast<int8_t>(value);
}

template<typename C, typename R, typename F>
Accumulated<R> foldRight(const C& container, R initial, F operation) {
    std::vector<std::decay_t<decltype(*container.begin())>> items(container.begin(), container.end());
    Accumulated<R> acc = initial;
    for (auto it = items.rbegin(); it != items.rend(); ++it) acc = operation(*it, acc);
    return acc;
}

template<typename C, typename F>
auto reduceRight(const C& container, F operation) {
    std::vector<std::decay_t<decltype(*container.begin())>> items(container.begin(), container.end());
    if (items.empty()) throw UnsupportedOperationException("Empty list can't be reduced.");
    auto acc = items.back();
    for (auto i = items.size() - 1; i-- > 0;) acc = operation(items[i], acc);
    return acc;
}
template<typename C, typename F>
auto reduceIndexed(const C& container, F operation) {
    auto it = container.begin();
    if (it == container.end()) throw UnsupportedOperationException("Empty collection can't be reduced.");
    auto acc = *it;
    int32_t index = 1;
    for (++it; it != container.end(); ++it) acc = operation(index++, acc, *it);
    return acc;
}
template<typename C, typename F>
auto runningReduce(const C& container, F operation) {
    using T = std::decay_t<decltype(*container.begin())>;
    List<T> out;
    auto it = container.begin();
    if (it == container.end()) return out;
    T acc = *it;
    out.push_back(acc);
    for (++it; it != container.end(); ++it) {
        acc = operation(acc, *it);
        out.push_back(acc);
    }
    return out;
}

// compareValues and the comparator factories: a three-way comparison Kotlin's way (a declared compareTo through the
// reference, else operator<), and compareBy/compareByDescending over one or more selectors in order, naturalOrder
// and reverseOrder - each a comparator sortedWith takes.
template<typename T>
int32_t compareValues(const T& a, const T& b) {
    if constexpr (requires { { a->compareTo(b) } -> std::convertible_to<int32_t>; }) {
        return a->compareTo(b);
    } else {
        return a < b ? -1 : (b < a ? 1 : 0);
    }
}
// A null beside a value (`compareValues(null, 1)`): Kotlin orders a null before every value, two nulls alike.
template<typename T>
int32_t compareValues(std::nullopt_t, const T&) { return -1; }
template<typename T>
int32_t compareValues(const T&, std::nullopt_t) { return 1; }
inline int32_t compareValues(std::nullopt_t, std::nullopt_t) { return 0; }
// A Kotlin Comparator is a VALUE that carries thenBy / thenByDescending / thenComparator / reversed: a functor over
// the three-way function, which sortedWith and friends call as they call any comparator. A bare lambda had no
// members, so `compareBy { }.thenBy { }` did not compile.
template<typename F>
struct Comparator;

template<typename F>
Comparator<F> makeComparator(F f) { return Comparator<F>{f}; }

// A Comparator<T> a program builds from a lambda (`Comparator<String> { a, b -> .. }`): it takes T's, so a String
// literal handed to its compare is a String inside, as in Kotlin. Deduced from the call, the lambda took the literal as
// a const char*, which has no length.
template<typename T, typename F>
auto makeComparatorOf(F f) { return makeComparator([f](const T& a, const T& b) -> int32_t { return f(a, b); }); }

template<typename F>
struct Comparator {
    F cmp;
    template<typename A, typename B>
    int32_t operator()(const A& a, const B& b) const { return cmp(a, b); }
    // Kotlin's own name for the call.
    template<typename A, typename B>
    int32_t compare(const A& a, const B& b) const { return cmp(a, b); }
    template<typename S>
    auto thenBy(S selector) const {
        auto first = *this;
        return makeComparator([=](const auto& a, const auto& b) -> int32_t {
            int32_t r = first(a, b);
            return r != 0 ? r : compareValues(selector(a), selector(b));
        });
    }
    template<typename S>
    auto thenByDescending(S selector) const {
        auto first = *this;
        return makeComparator([=](const auto& a, const auto& b) -> int32_t {
            int32_t r = first(a, b);
            return r != 0 ? r : compareValues(selector(b), selector(a));
        });
    }
    template<typename O>
    auto thenComparator(O other) const {
        auto first = *this;
        return makeComparator([=](const auto& a, const auto& b) -> int32_t {
            int32_t r = first(a, b);
            return r != 0 ? r : other(a, b);
        });
    }
    auto reversed() const {
        auto first = *this;
        return makeComparator([=](const auto& a, const auto& b) -> int32_t { return -first(a, b); });
    }
};

// A parameter whose Kotlin default reads its function's own scope - another parameter, the receiver - which only the
// function can evaluate: given by the call, or not (`{}`), in which case the function evaluates the default where Kotlin
// does. A nullable parameter given null is given: the optional inside holds the null.
template<typename T>
struct Defaulted {
    std::optional<T> given;
    Defaulted() = default;
    template<typename V, typename = std::enable_if_t<!std::is_same_v<std::decay_t<V>, Defaulted<T>> && std::is_constructible_v<T, V&&>>>
    Defaulted(V&& value) : given(std::in_place, std::forward<V>(value)) {}
    template<typename F>
    T orElse(F fallback) const { return given.has_value() ? *given : T(fallback()); }
};

// A Kotlin Comparator<T> held as a VALUE: a parameter, a property or a local typed `Comparator<T>`. Any three-way
// function over two T's is one - a lambda, the runtime's compareBy / naturalOrder / reverseOrder and what thenBy makes
// of them - and it answers Kotlin's members: `compare`, and the combinators, each a Comparator<T> again. A function the
// program wrote over `Comparator<in R>` took the runtime's functor type by its parameter's name, and nothing converted.
template<typename T>
class ComparatorOf {
public:
    template<typename F, typename = std::enable_if_t<!std::is_same_v<std::decay_t<F>, ComparatorOf<T>> &&
                                                    std::is_invocable_r_v<int32_t, const F&, const T&, const T&>>>
    ComparatorOf(F f) : cmp_(std::move(f)) {}

    int32_t operator()(const T& a, const T& b) const { return cmp_(a, b); }
    int32_t compare(const T& a, const T& b) const { return cmp_(a, b); }

    ComparatorOf<T> reversed() const {
        auto first = cmp_;
        return ComparatorOf<T>([first](const T& a, const T& b) -> int32_t { return -first(a, b); });
    }
    template<typename S>
    ComparatorOf<T> thenBy(S selector) const {
        auto first = cmp_;
        return ComparatorOf<T>([first, selector](const T& a, const T& b) -> int32_t {
            int32_t r = first(a, b);
            return r != 0 ? r : compareValues(selector(a), selector(b));
        });
    }
    template<typename S>
    ComparatorOf<T> thenByDescending(S selector) const {
        auto first = cmp_;
        return ComparatorOf<T>([first, selector](const T& a, const T& b) -> int32_t {
            int32_t r = first(a, b);
            return r != 0 ? r : compareValues(selector(b), selector(a));
        });
    }
    template<typename O>
    ComparatorOf<T> thenComparator(O other) const {
        auto first = cmp_;
        return ComparatorOf<T>([first, other](const T& a, const T& b) -> int32_t {
            int32_t r = first(a, b);
            return r != 0 ? r : other(a, b);
        });
    }

private:
    std::function<int32_t(const T&, const T&)> cmp_;
};

// With Kotlin's explicit type argument (`compareBy<String> { it.length }`), the comparator is a Comparator<T>
// (ComparatorOf), whose compare takes T's: a text literal handed to it is a String inside, as in Kotlin, where the
// generic functor's selector read it as a char array.
template<typename T = void, typename... Fs>
auto compareBy(Fs... selectors) {
    auto comparator = makeComparator([=](const auto& a, const auto& b) -> int32_t {
        int32_t result = 0;
        ((result == 0 ? (result = compareValues(selectors(a), selectors(b))) : result), ...);
        return result;
    });
    if constexpr (std::is_void_v<T>) {
        return comparator;
    } else {
        return ComparatorOf<T>(comparator);
    }
}
template<typename T = void, typename... Fs>
auto compareByDescending(Fs... selectors) {
    auto ascending = compareBy(selectors...);
    auto comparator = makeComparator([=](const auto& a, const auto& b) -> int32_t { return -ascending(a, b); });
    if constexpr (std::is_void_v<T>) {
        return comparator;
    } else {
        return ComparatorOf<T>(comparator);
    }
}
// compareValuesBy(a, b, selectors...): the first selector whose values differ decides, Kotlin's way. Text literals are
// the Strings they are in Kotlin (two of different lengths are two array types, which the selector cannot read).
template<typename A, typename B, typename... S>
    requires(!std::is_array_v<A> && !std::is_array_v<B>)
int32_t compareValuesBy(const A& a, const B& b, S... selectors) {
    int32_t result = 0;
    ((result == 0 ? (result = compareValues(selectors(a), selectors(b))) : result), ...);
    return result;
}
template<typename... S>
int32_t compareValuesBy(const std::string& a, const std::string& b, S... selectors) {
    int32_t result = 0;
    ((result == 0 ? (result = compareValues(selectors(a), selectors(b))) : result), ...);
    return result;
}

// maxOf / minOf over Comparables that are not numbers (core's COMPARABLE_MINMAX): by compareValues, two or more.
template<typename T>
T maxOf(const T& a, const T& b) { return compareValues(a, b) >= 0 ? a : b; }
// Three or more VALUES: a trailing comparator is no value, and takes the overloads below (a literal bound exactly here
// beat the comparator overload's conversion of it to a std::string, and the comparator was cast to one).
template<typename T, typename... R>
    requires((std::is_convertible_v<const R&, T> && ...))
T maxOf(const T& a, const T& b, const R&... rest) { return maxOf(maxOf(a, b), rest...); }
template<typename T>
T minOf(const T& a, const T& b) { return compareValues(a, b) <= 0 ? a : b; }
template<typename T, typename... R>
    requires((std::is_convertible_v<const R&, T> && ...))
T minOf(const T& a, const T& b, const R&... rest) { return minOf(minOf(a, b), rest...); }
// Strings: literals of different lengths are different array types no one T is deduced from (`maxOf("kiwi", "apple")`).
// maxOf / minOf BY A COMPARATOR (Kotlin's `maxOf(a, b, comparator)`, two or three values): the comparator's order, the
// first value on a tie. The comparator took the slot of a third value, which it is not.
template<typename T, typename F>
T maxOf(const T& a, const T& b, const Comparator<F>& comparator) { return comparator(a, b) >= 0 ? a : b; }
template<typename T, typename F>
T maxOf(const T& a, const T& b, const T& c, const Comparator<F>& comparator) { return maxOf(maxOf(a, b, comparator), c, comparator); }
template<typename T, typename F>
T minOf(const T& a, const T& b, const Comparator<F>& comparator) { return comparator(a, b) <= 0 ? a : b; }
template<typename T, typename F>
T minOf(const T& a, const T& b, const T& c, const Comparator<F>& comparator) { return minOf(minOf(a, b, comparator), c, comparator); }
// A Comparator<T> (ComparatorOf) names the values' type itself: T is the comparator's, and the values convert to it
// (two text literals of different lengths deduce no one T).
template<typename T>
T maxOf(const std::type_identity_t<T>& a, const std::type_identity_t<T>& b, const ComparatorOf<T>& comparator) {
    return comparator(a, b) >= 0 ? a : b;
}
template<typename T>
T maxOf(const std::type_identity_t<T>& a, const std::type_identity_t<T>& b, const std::type_identity_t<T>& c, const ComparatorOf<T>& comparator) {
    return maxOf(maxOf(a, b, comparator), c, comparator);
}
template<typename T>
T minOf(const std::type_identity_t<T>& a, const std::type_identity_t<T>& b, const ComparatorOf<T>& comparator) {
    return comparator(a, b) <= 0 ? a : b;
}
template<typename T>
T minOf(const std::type_identity_t<T>& a, const std::type_identity_t<T>& b, const std::type_identity_t<T>& c, const ComparatorOf<T>& comparator) {
    return minOf(minOf(a, b, comparator), c, comparator);
}
// Text literals: two of different lengths deduce no one T.
template<typename F>
std::string maxOf(const std::string& a, const std::string& b, const Comparator<F>& comparator) { return comparator(a, b) >= 0 ? a : b; }
template<typename F>
std::string maxOf(const std::string& a, const std::string& b, const std::string& c, const Comparator<F>& comparator) {
    return maxOf(maxOf(a, b, comparator), c, comparator);
}
template<typename F>
std::string minOf(const std::string& a, const std::string& b, const Comparator<F>& comparator) { return comparator(a, b) <= 0 ? a : b; }
template<typename F>
std::string minOf(const std::string& a, const std::string& b, const std::string& c, const Comparator<F>& comparator) {
    return minOf(minOf(a, b, comparator), c, comparator);
}
inline std::string maxOf(const std::string& a, const std::string& b) { return compareValues(a, b) >= 0 ? a : b; }
template<typename... R>
    requires((std::is_convertible_v<const R&, std::string> && ...))
std::string maxOf(const std::string& a, const std::string& b, const R&... rest) {
    return maxOf(maxOf(a, b), std::string(rest)...);
}
inline std::string minOf(const std::string& a, const std::string& b) { return compareValues(a, b) <= 0 ? a : b; }
template<typename... R>
    requires((std::is_convertible_v<const R&, std::string> && ...))
std::string minOf(const std::string& a, const std::string& b, const R&... rest) {
    return minOf(minOf(a, b), std::string(rest)...);
}

// Kotlin's selector-less max() / min() of a container: NoSuchElementException on an empty one, by compareValues.
template<typename C>
auto max(const C& container) -> std::decay_t<decltype(*container.begin())> {
    if (container.begin() == container.end()) throw NoSuchElementException("Collection is empty.");
    auto best = *container.begin();
    for (const auto& item : container) {
        if (compareValues(item, best) > 0) best = item;
    }
    return best;
}
template<typename C>
auto min(const C& container) -> std::decay_t<decltype(*container.begin())> {
    if (container.begin() == container.end()) throw NoSuchElementException("Collection is empty.");
    auto best = *container.begin();
    for (const auto& item : container) {
        if (compareValues(item, best) < 0) best = item;
    }
    return best;
}

// `v in lo..hi` over Comparables that are not numbers (core's COMPARABLE_RANGE_CHECK): ClosedRange.contains.
template<typename T>
bool inRange(const T& lo, const T& v, const T& hi) { return compareValues(lo, v) <= 0 && compareValues(v, hi) <= 0; }

// Templates, so that Kotlin's explicit argument (`naturalOrder<String>()`) is a legal spelling; the type plays no part.
template<typename T = void>
inline auto naturalOrder() { return makeComparator([](const auto& a, const auto& b) -> int32_t { return compareValues(a, b); }); }
template<typename T = void>
inline auto reverseOrder() { return makeComparator([](const auto& a, const auto& b) -> int32_t { return compareValues(b, a); }); }


// ---------------------------------------------------------------------------
// Kotlin's Any: a value of ANY kind. A program's class instance is its reference; a built-in (a number, a Boolean, a
// Char, a String) or a runtime value (a List, a Map, a Pair) is held by value, with its toString, equality and hash
// captured at construction. `x is T` asks the held kind (isA), a smart cast or `as` takes the value out (anyAs),
// `as?` answers nullopt on a mismatch (anyAsOrNull). It was an empty polymorphic struct no value converted to, so
// `val o: Any = "hi"` did not compile and `other is Money` on an `Any?` was a dynamic_cast of the box.
// ---------------------------------------------------------------------------
// ---------------------------------------------------------------------------------------------------------------------
// Kotlin's Regex over std::regex (ECMAScript), with Kotlin's surface: find / findAll / matchEntire / matches /
// containsMatchIn / replace / replaceFirst / split, a MatchResult with value, range, groupValues, groups and next().
// Options as flags: i (IGNORE_CASE), m (MULTILINE), L (LITERAL); DOT_MATCHES_ALL has no std::regex equivalent.
class Regex;

struct MatchGroup {
    std::string value;
    std::optional<Range<int32_t>> range;
};

struct MatchResult {
    std::string value;
    Range<int32_t> range = ktox::range(0, -1);
    List<std::string> groupValues;
    List<std::optional<MatchGroup>> groups;
    std::string input_;
    std::shared_ptr<const Regex> regex_;
    int32_t end_ = 0;
    std::optional<MatchResult> next() const;
};

inline std::string regexReplacement(const std::string& r) {
    // Kotlin's replacement syntax into std::regex's format: `\$` a literal dollar, `\\` a backslash.
    std::string out;
    for (size_t i = 0; i < r.size(); i++) {
        char c = r[i];
        if (c == '\\' && i + 1 < r.size()) {
            char n = r[i + 1];
            if (n == '$') out += "$$"; else out += n;
            i++;
        } else {
            out += c;
        }
    }
    return out;
}

class Regex {
public:
    std::string pattern;
    std::string options;

    Regex() = default;
    explicit Regex(std::string p, std::string flags = "") : pattern(std::move(p)), options(std::move(flags)) {
        auto f = std::regex::ECMAScript;
        if (options.find('i') != std::string::npos) f |= std::regex::icase;
        if (options.find('m') != std::string::npos) f |= std::regex::multiline;
        std::string source = pattern;
        if (options.find('L') != std::string::npos) {
            source.clear();
            for (char c : pattern) {
                if (std::string(".*+?^${}()|[]\\").find(c) != std::string::npos) source += '\\';
                source += c;
            }
        }
        re_ = std::regex(source, f);
    }

    std::optional<MatchResult> find(const std::string& input, int32_t startIndex = 0) const {
        if (startIndex < 0 || static_cast<size_t>(startIndex) > input.size()) {
            throw IndexOutOfBoundsException("Start index out of bounds: " + std::to_string(startIndex) + ", input length: " + std::to_string(input.size()));
        }
        std::smatch m;
        auto flags = startIndex > 0 ? std::regex_constants::match_prev_avail : std::regex_constants::match_default;
        if (!std::regex_search(input.begin() + startIndex, input.end(), m, re_, flags)) return std::nullopt;
        return result(m, input, startIndex);
    }

    KtoxSequence<MatchResult> findAll(const std::string& input, int32_t startIndex = 0) const {
        std::vector<MatchResult> out;
        auto m = find(input, startIndex);
        while (m.has_value()) {
            out.push_back(*m);
            m = m->next();
        }
        return KtoxSequence<MatchResult>::of(List<MatchResult>(std::move(out)));
    }

    std::optional<MatchResult> matchEntire(const std::string& input) const {
        std::smatch m;
        if (!std::regex_match(input, m, re_)) return std::nullopt;
        return result(m, input, 0);
    }

    bool matches(const std::string& input) const { return std::regex_match(input, re_); }
    bool containsMatchIn(const std::string& input) const { return std::regex_search(input, re_); }

    std::string replace(const std::string& input, const std::string& replacement) const {
        return std::regex_replace(input, re_, regexReplacement(replacement));
    }
    template<typename F, typename = std::enable_if_t<!std::is_convertible_v<F, std::string>>>
    std::string replace(const std::string& input, F transform) const {
        std::string out;
        int32_t last = 0;
        auto m = find(input, 0);
        while (m.has_value()) {
            int32_t start = m->end_ - static_cast<int32_t>(m->value.size());
            out += input.substr(last, start - last);
            out += ktox::toString(transform(*m));
            last = m->end_;
            m = m->next();
        }
        return out + input.substr(last);
    }
    std::string replaceFirst(const std::string& input, const std::string& replacement) const {
        return std::regex_replace(input, re_, regexReplacement(replacement), std::regex_constants::format_first_only);
    }

    List<std::string> split(const std::string& input, int32_t limit = 0) const {
        List<std::string> out;
        int32_t last = 0;
        auto m = find(input, 0);
        while (m.has_value()) {
            if (!m->value.empty()) {
                if (limit > 0 && static_cast<int32_t>(out.size()) == limit - 1) break;
                int32_t start = m->end_ - static_cast<int32_t>(m->value.size());
                out.push_back(input.substr(last, start - last));
                last = m->end_;
            }
            m = m->next();
        }
        out.push_back(input.substr(last));
        return out;
    }

    std::string toString() const { return pattern; }

private:
    std::regex re_;

    MatchResult result(const std::smatch& m, const std::string& input, int32_t offset) const {
        MatchResult r;
        int32_t start = offset + static_cast<int32_t>(m.position(0));
        int32_t length = static_cast<int32_t>(m.length(0));
        r.value = m[0].str();
        r.range = ktox::range(start, start + length - 1);
        for (size_t i = 0; i < m.size(); i++) {
            if (m[i].matched) {
                int32_t gs = offset + static_cast<int32_t>(m.position(i));
                int32_t gl = static_cast<int32_t>(m.length(i));
                r.groupValues.push_back(m[i].str());
                r.groups.push_back(MatchGroup{m[i].str(), ktox::range(gs, gs + gl - 1)});
            } else {
                r.groupValues.push_back("");
                r.groups.push_back(std::nullopt);
            }
        }
        r.input_ = input;
        r.regex_ = std::make_shared<const Regex>(*this);
        r.end_ = start + length;
        return r;
    }
};

inline std::optional<MatchResult> MatchResult::next() const {
    int32_t from = end_ + (value.empty() ? 1 : 0);
    if (from > static_cast<int32_t>(input_.size())) return std::nullopt;
    return regex_->find(input_, from);
}

inline std::string toString(const Regex& re) { return re.pattern; }

// The String members that take a Regex: the object's, with the string first.
inline std::string replace_all(const std::string& s, const Regex& re, const std::string& replacement) { return re.replace(s, replacement); }
template<typename F, typename = std::enable_if_t<!std::is_convertible_v<F, std::string>>>
std::string replace_all(const std::string& s, const Regex& re, F transform) { return re.replace(s, transform); }
inline std::string replaceFirst(const std::string& s, const Regex& re, const std::string& replacement) { return re.replaceFirst(s, replacement); }
inline List<std::string> split(const std::string& s, const Regex& re) { return re.split(s); }
inline List<std::string> split(const std::string& s, const Regex& re, int32_t limit) { return re.split(s, limit); }
inline bool matches(const std::string& s, const Regex& re) { return re.matches(s); }
inline bool contains(const std::string& s, const Regex& re) { return re.containsMatchIn(s); }

class Any;
template <typename T> std::optional<Any> toAnyOrNull(const T& value);
template <typename T> std::optional<Any> toAnyOrNull(const std::optional<T>& value);
template <typename T> struct IsKtoxList : std::false_type {};
template <typename E> struct IsKtoxList<List<E>> : std::true_type {};
template <typename T> struct IsKtoxSet : std::false_type {};
template <typename E> struct IsKtoxSet<LinkedSet<E>> : std::true_type {};
template <typename T> struct IsKtoxMap : std::false_type {};
template <typename K, typename V> struct IsKtoxMap<LinkedMap<K, V>> : std::true_type {};

/** Whether [T] is a std::pair - a Kotlin Pair. */
template <typename T>
struct IsStdPair : std::false_type {};
template <typename A, typename B>
struct IsStdPair<std::pair<A, B>> : std::true_type {};
/** Whether [T] is the runtime's Triple. */
template <typename T>
struct IsKtoxTriple : std::false_type {};
template <typename A, typename B, typename C>
struct IsKtoxTriple<Triple<A, B, C>> : std::true_type {};

class Any {
public:
    std::any value;
    std::shared_ptr<KtRoot> object;
    std::string (*str)(const std::any&) = nullptr;
    bool (*same)(const std::any&, const std::any&) = nullptr;
    int32_t (*hash)(const std::any&) = nullptr;
    // The value as a STAR-PROJECTED container (`x is List<*>`, `x as Map<*, *>`, `(x as List<*>).size`): every element
    // boxed. Set where the value is one - a static type argument would name what the box cannot.
    List<std::optional<Any>> (*asList)(const std::any&) = nullptr;
    LinkedSet<std::optional<Any>> (*asSet)(const std::any&) = nullptr;
    LinkedMap<std::optional<Any>, std::optional<Any>> (*asMap)(const std::any&) = nullptr;
    std::pair<std::optional<Any>, std::optional<Any>> (*asPair)(const std::any&) = nullptr;
    Triple<std::optional<Any>, std::optional<Any>, std::optional<Any>> (*asTriple)(const std::any&) = nullptr;

    Any() = default;
    Any(const char* text) : Any(std::string(text)) {}
    // A Collection face boxes as what it holds: `is Set<*>` and equality through the box see the set it was made from.
    template <typename T>
    Any(const Collection<T>& c) : Any(c.heldSet() ? Any(*c.heldSet()) : Any(c.asList())) {}
    template <typename T,
              typename = std::enable_if_t<!std::is_same_v<std::decay_t<T>, Any> && !IsOptional<std::decay_t<T>>::value &&
                                          !std::is_same_v<std::decay_t<T>, std::nullopt_t> && !IsKtoxCollection<std::decay_t<T>>::value>>
    Any(T&& v) {
        using V = std::decay_t<T>;
        if constexpr (IsSharedPtr<V>::value && std::is_convertible_v<V, std::shared_ptr<KtRoot>>) {
            object = std::forward<T>(v);
        } else {
            value = V(std::forward<T>(v));
            str = [](const std::any& a) -> std::string {
                if constexpr (requires(const V& x) { { ktox::toString(x) } -> std::convertible_to<std::string>; }) {
                    return ktox::toString(std::any_cast<const V&>(a));
                } else {
                    return typeid(V).name();
                }
            };
            same = [](const std::any& a, const std::any& b) -> bool {
                if (b.type() != typeid(V)) return false;
                if constexpr (requires(const V& x, const V& y) { { ktox::eq(x, y) } -> std::convertible_to<bool>; }) {
                    return ktox::eq(std::any_cast<const V&>(a), std::any_cast<const V&>(b));
                } else {
                    return false;
                }
            };
            hash = [](const std::any& a) -> int32_t {
                if constexpr (requires(const V& x) { { ktox::hashCode(x) } -> std::convertible_to<int32_t>; }) {
                    return ktox::hashCode(std::any_cast<const V&>(a));
                } else {
                    return 0;
                }
            };
            if constexpr (IsKtoxList<V>::value) {
                asList = [](const std::any& a) -> List<std::optional<Any>> {
                    std::vector<std::optional<Any>> boxed;
                    for (auto&& element : std::any_cast<const V&>(a)) boxed.push_back(toAnyOrNull(element));
                    return List<std::optional<Any>>(std::move(boxed));
                };
            }
            if constexpr (IsKtoxSet<V>::value) {
                asSet = [](const std::any& a) -> LinkedSet<std::optional<Any>> {
                    LinkedSet<std::optional<Any>> boxed;
                    for (auto&& element : std::any_cast<const V&>(a)) boxed.add(toAnyOrNull(element));
                    return boxed;
                };
            }
            if constexpr (IsStdPair<V>::value) {
                asPair = [](const std::any& a) -> std::pair<std::optional<Any>, std::optional<Any>> {
                    const auto& p = std::any_cast<const V&>(a);
                    return std::make_pair(toAnyOrNull(p.first), toAnyOrNull(p.second));
                };
            }
            if constexpr (IsKtoxTriple<V>::value) {
                asTriple = [](const std::any& a) -> Triple<std::optional<Any>, std::optional<Any>, std::optional<Any>> {
                    const auto& t = std::any_cast<const V&>(a);
                    return {toAnyOrNull(t.first), toAnyOrNull(t.second), toAnyOrNull(t.third)};
                };
            }
            if constexpr (IsKtoxMap<V>::value) {
                asMap = [](const std::any& a) -> LinkedMap<std::optional<Any>, std::optional<Any>> {
                    LinkedMap<std::optional<Any>, std::optional<Any>> boxed;
                    for (auto&& entry : std::any_cast<const V&>(a)) boxed[toAnyOrNull(entry.first)] = toAnyOrNull(entry.second);
                    return boxed;
                };
            }
        }
    }
};

// Kotlin's Pair<T, T>.toList() and Triple<T, T, T>.toList(): a list of the values, of their common type - Any where
// the values differ in type, as Kotlin infers it.
template<typename A, typename B>
auto toList(const std::pair<A, B>& pair) {
    if constexpr (std::is_same_v<A, B>) {
        return List<A>{pair.first, pair.second};
    } else {
        return List<Any>{Any(pair.first), Any(pair.second)};
    }
}

template<typename A, typename B, typename C>
auto toList(const Triple<A, B, C>& triple) {
    if constexpr (std::is_same_v<A, B> && std::is_same_v<B, C>) {
        return List<A>{triple.first, triple.second, triple.third};
    } else {
        return List<Any>{Any(triple.first), Any(triple.second), Any(triple.third)};
    }
}

/** Whether [T] is a star-projected container's C++ face: the elements boxed. */
// A star-projected Collection or Iterable as a check or a cast names it (`is Collection<*>`, `as Iterable<*>`): a list or
// a set, read as the list of its elements boxed - the read-only List a `Collection<*>` is here. Spelled as List<*> the
// check refused every set, which is a Collection as much as a list is.
struct StarCollection {};

// `is Number` / `as Number`: whether the box holds a number of any kind. A Number value is the box itself, which keeps
// the kind of number it holds (an Int prints "7", a Long converts as a Long).
struct NumberCheck {};

inline bool isNumber(const Any& any) {
    if (any.object) return false;
    const std::type_info& held = any.value.type();
    return held == typeid(int32_t) || held == typeid(int64_t) || held == typeid(double) || held == typeid(float) ||
           held == typeid(int16_t) || held == typeid(int8_t);
}

/** The number [any] holds, handed to [f] as the type it is; Kotlin's ClassCastException when it holds none. */
template <typename F>
auto withNumber(const Any& any, F f) {
    const std::type_info& held = any.value.type();
    if (held == typeid(int32_t)) return f(std::any_cast<int32_t>(any.value));
    if (held == typeid(int64_t)) return f(std::any_cast<int64_t>(any.value));
    if (held == typeid(double)) return f(std::any_cast<double>(any.value));
    if (held == typeid(float)) return f(std::any_cast<float>(any.value));
    if (held == typeid(int16_t)) return f(std::any_cast<int16_t>(any.value));
    if (held == typeid(int8_t)) return f(std::any_cast<int8_t>(any.value));
    throw ClassCastException("the value is not a Number");
}

template <typename T>
inline constexpr bool IsStarProjectedList = std::is_same_v<T, List<std::optional<Any>>>;
template <typename T>
inline constexpr bool IsStarProjectedSet = std::is_same_v<T, LinkedSet<std::optional<Any>>>;
template <typename T>
inline constexpr bool IsStarProjectedMap = std::is_same_v<T, LinkedMap<std::optional<Any>, std::optional<Any>>>;
template <typename T>
inline constexpr bool IsStarProjectedPair = std::is_same_v<T, std::pair<std::optional<Any>, std::optional<Any>>>;
template <typename T>
inline constexpr bool IsStarProjectedTriple = std::is_same_v<T, Triple<std::optional<Any>, std::optional<Any>, std::optional<Any>>>;

// `x is Any` (core's NON_NULL_CHECK): whether the value is there - a nullable one holds a value, a reference points at an
// object, and anything else always is.
template <typename T>
bool isPresent(const std::optional<T>& value) { return value.has_value(); }
template <typename T>
bool isPresent(const std::shared_ptr<T>& value) { return value != nullptr; }
template <typename T>
bool isPresent(const T&) { return true; }

// `x is T` on an Any: a class by dynamic cast of the reference, a value by its exact type.
template <typename T>
bool isA(const Any& any) {
    // Any itself: a value is one whatever it holds.
    if constexpr (std::is_same_v<T, Any>) {
        return true;
    } else if constexpr (std::is_same_v<T, StarCollection>) {
        return any.asList != nullptr || any.asSet != nullptr;
    } else if constexpr (std::is_same_v<T, NumberCheck>) {
        return isNumber(any);
    // A T already held by reference (a reified or generic T instantiated with a class, `shared_ptr<Named>`): the class.
    } else if constexpr (IsSharedPtr<T>::value) {
        return isA<typename T::element_type>(any);
    // A star-projected container (`is List<*>`): whether the box holds one, whatever its element type.
    } else if constexpr (IsStarProjectedList<T>) {
        return any.asList != nullptr;
    } else if constexpr (IsStarProjectedSet<T>) {
        return any.asSet != nullptr;
    } else if constexpr (IsStarProjectedMap<T>) {
        return any.asMap != nullptr;
    } else if constexpr (IsStarProjectedPair<T>) {
        return any.asPair != nullptr;
    } else if constexpr (IsStarProjectedTriple<T>) {
        return any.asTriple != nullptr;
    } else if constexpr (std::is_base_of_v<KtRoot, T>) {
        return any.object != nullptr && std::dynamic_pointer_cast<T>(any.object) != nullptr;
    } else if constexpr (std::is_enum_v<T>) {
        // An entry held as a reference to an interface its enum implements sits in the box as its face.
        if (any.object != nullptr) return holdsEnum<T>(any.object);
        return any.value.has_value() && any.value.type() == typeid(T);
    } else {
        // An INTERFACE derives no root, but every implementor does: a reference answers by a cross-cast.
        if constexpr (std::is_class_v<T> && !std::is_same_v<T, std::string>) {
            if (any.object != nullptr) return std::dynamic_pointer_cast<T>(any.object) != nullptr;
        }
        // A class held by reference without the root (a data class) sits in the box as its shared_ptr.
        return any.value.has_value() && (any.value.type() == typeid(T) || any.value.type() == typeid(std::shared_ptr<T>));
    }
}

template <typename T>
bool isA(const std::optional<Any>& any) { return any.has_value() && isA<T>(*any); }

template <typename E>
bool EnumBox<E>::holdsSame(const std::optional<Any>& other) const {
    if (!other.has_value() || other->object == nullptr) return false;
    auto box = std::dynamic_pointer_cast<EnumBox<E>>(other->object);
    return box != nullptr && box->value == value;
}

// `x as T` / a smart cast on an Any: the value out of the box, or Kotlin's ClassCastException.
template <typename T>
auto anyAs(const Any& any) {
    // A T already held by reference: the class, whose value is that reference.
    if constexpr (IsSharedPtr<T>::value) {
        return anyAs<typename T::element_type>(any);
    // A star-projected Collection or Iterable: a list's elements, or a set's, boxed.
    } else if constexpr (std::is_same_v<T, StarCollection>) {
        if (any.asList) return any.asList(any.value);
        if (any.asSet) return List<std::optional<Any>>(any.asSet(any.value));
        throw ClassCastException("the value is not a Collection");
    // A Number: the box, which a Number is.
    } else if constexpr (std::is_same_v<T, NumberCheck>) {
        if (!isNumber(any)) throw ClassCastException("the value is not a Number");
        return any;
    // A star-projected container (`as List<*>`, a smart cast from `is List<*>`): the elements, boxed.
    } else if constexpr (IsStarProjectedList<T>) {
        if (!any.asList) throw ClassCastException("the value is not a List");
        return any.asList(any.value);
    } else if constexpr (IsStarProjectedSet<T>) {
        if (!any.asSet) throw ClassCastException("the value is not a Set");
        return any.asSet(any.value);
    } else if constexpr (IsStarProjectedMap<T>) {
        if (!any.asMap) throw ClassCastException("the value is not a Map");
        return any.asMap(any.value);
    } else if constexpr (IsStarProjectedPair<T>) {
        if (!any.asPair) throw ClassCastException("the value is not a Pair");
        return any.asPair(any.value);
    } else if constexpr (IsStarProjectedTriple<T>) {
        if (!any.asTriple) throw ClassCastException("the value is not a Triple");
        return any.asTriple(any.value);
    } else if constexpr (std::is_base_of_v<KtRoot, T>) {
        auto cast = any.object ? std::dynamic_pointer_cast<T>(any.object) : nullptr;
        if (!cast) throw ClassCastException("the value is not of the requested type");
        return cast;
    } else if constexpr (std::is_class_v<T> && !std::is_same_v<T, std::string>) {
        // An INTERFACE derives no root, but every implementor does: a reference answers by a cross-cast.
        if (any.object) {
            if (auto cast = std::dynamic_pointer_cast<T>(any.object)) return cast;
        }
        // A class held by reference without the root (a data class): the box holds its shared_ptr, and the value the
        // program works with IS that reference.
        if (any.value.has_value() && any.value.type() == typeid(std::shared_ptr<T>)) return std::any_cast<std::shared_ptr<T>>(any.value);
        if constexpr (std::is_abstract_v<T>) {
            throw ClassCastException("the value is not of the requested type");
        } else {
            if (!any.value.has_value() || any.value.type() != typeid(T)) throw ClassCastException("the value is not of the requested type");
            return std::make_shared<T>(std::any_cast<T>(any.value));
        }
    } else if constexpr (std::is_enum_v<T>) {
        // An entry held bare, or as its face (a reference to an interface its enum implements).
        if (any.object) return enumHeld<T>(any.object);
        if (!any.value.has_value() || any.value.type() != typeid(T)) throw ClassCastException("the value is not of the requested type");
        return std::any_cast<T>(any.value);
    } else {
        if (!any.value.has_value() || any.value.type() != typeid(T)) throw ClassCastException("the value is not of the requested type");
        return std::any_cast<T>(any.value);
    }
}

template <typename T>
auto anyAs(const std::optional<Any>& any) {
    if (!any.has_value()) throw NullPointerException("null cannot be cast to non-null type");
    return anyAs<T>(*any);
}

// Kotlin's `x is E`, `x as E` and `x as? E` against an ENUM E, whatever x is: a reference (an entry's face, EnumBox, or
// another object), an Any (holding an entry bare or as its face), a value of E, a nullable one, anything else never.
template <typename V> struct IsReferenceOrNullableReference : std::false_type {};
template <typename T> struct IsReferenceOrNullableReference<std::shared_ptr<T>> : std::true_type {};
template <typename T> struct IsReferenceOrNullableReference<std::optional<std::shared_ptr<T>>> : std::true_type {};
template <typename E, typename V>
bool isEnumValue(const V& v) {
    if constexpr (std::is_same_v<V, Any> || std::is_same_v<V, std::optional<Any>>) {
        return isA<E>(v);
    } else if constexpr (std::is_same_v<V, E>) {
        return true;
    } else if constexpr (std::is_same_v<V, std::optional<E>>) {
        return v.has_value();
    } else if constexpr (IsReferenceOrNullableReference<V>::value) {
        return holdsEnum<E>(v);
    } else {
        return false;
    }
}
template <typename E, typename V>
E asEnumValue(const V& v) {
    if constexpr (std::is_same_v<V, Any> || std::is_same_v<V, std::optional<Any>>) {
        return anyAs<E>(v);
    } else if constexpr (std::is_same_v<V, E>) {
        return v;
    } else if constexpr (std::is_same_v<V, std::optional<E>>) {
        if (!v.has_value()) throw NullPointerException("null cannot be cast to non-null type");
        return *v;
    } else if constexpr (IsReferenceOrNullableReference<V>::value) {
        return enumHeld<E>(v);
    } else {
        throw ClassCastException("the value is not of the requested type");
    }
}
template <typename E, typename V>
std::optional<E> asEnumValueOrNull(const V& v) {
    if constexpr (std::is_same_v<V, Any> || std::is_same_v<V, std::optional<Any>>) {
        if (!isA<E>(v)) return std::nullopt;
        return anyAs<E>(v);
    } else if constexpr (std::is_same_v<V, E> || std::is_same_v<V, std::optional<E>>) {
        return v;
    } else if constexpr (IsReferenceOrNullableReference<V>::value) {
        return enumHeldOrNull<E>(v);
    } else {
        return std::nullopt;
    }
}

// filterIsInstance over BOXED values (a List<Any>, a List<Any?>): the elements each box proves are a T, unboxed. The
// generic face compared the element TYPE, which is the box for every one, and answered none.
template<typename T>
auto filterIsInstance(const List<Any>& container) {
    List<std::decay_t<decltype(anyAs<T>(std::declval<const Any&>()))>> result;
    for (const auto& element : container) {
        if (isA<T>(element)) result.push_back(anyAs<T>(element));
    }
    return result;
}
template<typename T>
auto filterIsInstance(const List<std::optional<Any>>& container) {
    List<std::decay_t<decltype(anyAs<T>(std::declval<const Any&>()))>> result;
    for (const auto& element : container) {
        if (element.has_value() && isA<T>(*element)) result.push_back(anyAs<T>(*element));
    }
    return result;
}

// `x as? T` on an Any: nullopt on a mismatch.
template <typename T>
auto anyAsOrNull(const Any& any) -> std::optional<decltype(anyAs<T>(any))> {
    if (!isA<T>(any)) return std::nullopt;
    return anyAs<T>(any);
}

template <typename T>
auto anyAsOrNull(const std::optional<Any>& any) -> std::optional<decltype(anyAs<T>(*any))> {
    if (!any.has_value() || !isA<T>(*any)) return std::nullopt;
    return anyAs<T>(*any);
}

// `x as Any` / `x as Any?`: into the box; a null into the non-null type is Kotlin's NullPointerException. A value held
// in an optional of an optional (a `T?` whose T was instantiated with a nullable type) is boxed through the same
// functions: its inner null is a null, its value the value.
template <typename T>
Any toAny(const T& value) { return Any(value); }
template <typename T>
Any toAny(const std::optional<T>& value) {
    if (!value.has_value()) throw NullPointerException("null cannot be cast to non-null type Any");
    return toAny(*value);
}
inline Any toAny(const Any& value) { return value; }
inline Any toAny(const std::optional<Any>& value) {
    if (!value.has_value()) throw NullPointerException("null cannot be cast to non-null type Any");
    return *value;
}
template <typename T>
std::optional<Any> toAnyOrNull(const T& value) { return Any(value); }
template <typename T>
std::optional<Any> toAnyOrNull(const std::optional<T>& value) {
    if (!value.has_value()) return std::nullopt;
    return toAnyOrNull(*value);
}
inline std::optional<Any> toAnyOrNull(const std::optional<Any>& value) { return value; }
// A written `null` (`listOf<Any?>(null, 1)`): no value to box.
inline std::optional<Any> toAnyOrNull(std::nullopt_t) { return std::nullopt; }

inline std::string toString(const Any& any) {
    if (any.object) return toString(any.object);
    if (any.str) return any.str(any.value);
    return "null";
}

inline bool eq(const Any& a, const Any& b) {
    if (a.object || b.object) return a.object && b.object && eq(a.object, b.object);
    if (!a.same) return !b.same;
    if (a.same(a.value, b.value)) return true;
    // Two collections of one kind whose element types differ (a Set<Int> and the Set<Any?> `toSet()` of it read as a
    // Collection<*> answers): Kotlin compares their elements, which their boxed faces hold alike.
    if (a.asList && b.asList) return eq(a.asList(a.value), b.asList(b.value));
    if (a.asSet && b.asSet) return eq(a.asSet(a.value), b.asSet(b.value));
    if (a.asMap && b.asMap) return eq(a.asMap(a.value), b.asMap(b.value));
    if (a.asPair && b.asPair) return eq(a.asPair(a.value), b.asPair(b.value));
    return false;
}
inline bool operator==(const Any& a, const Any& b) { return eq(a, b); }
inline bool operator!=(const Any& a, const Any& b) { return !eq(a, b); }

inline int32_t hashCode(const Any& any) {
    if (any.object) return hashCode(any.object);
    if (any.hash) return any.hash(any.value);
    return 0;
}

inline FormatArg::FormatArg(const Any& v) : FormatArg(std::nullopt) {
    const std::type_info& held = v.value.type();
    if (v.object) *this = FormatArg(toString(v));
    else if (held == typeid(int32_t)) *this = FormatArg(std::any_cast<int32_t>(v.value));
    else if (held == typeid(int64_t)) *this = FormatArg(std::any_cast<int64_t>(v.value));
    else if (held == typeid(int16_t)) *this = FormatArg(std::any_cast<int16_t>(v.value));
    else if (held == typeid(int8_t)) *this = FormatArg(std::any_cast<int8_t>(v.value));
    else if (held == typeid(double)) *this = FormatArg(std::any_cast<double>(v.value));
    else if (held == typeid(float)) *this = FormatArg(std::any_cast<float>(v.value));
    else if (held == typeid(bool)) *this = FormatArg(std::any_cast<bool>(v.value));
    else if (held == typeid(char)) *this = FormatArg(std::any_cast<char>(v.value));
    else *this = FormatArg(toString(v));
}

inline bool KtRoot::equals(std::optional<Any> other) {
    return other.has_value() && other->object.get() == this;
}

// A when's `in range` branch on an Any subject: the range's kind of value, and within it.
template <typename R>
bool containsAny(const R& range, const Any& any) {
    using E = std::decay_t<decltype(*range.begin())>;
    return isA<E>(any) && contains(range, anyAs<E>(any));
}
template <typename R>
bool containsAny(const R& range, const std::optional<Any>& any) { return any.has_value() && containsAny(range, *any); }

// A Number's conversions, as the kind of number it holds converts: a Long's toInt keeps its low bits, a Double's
// saturates. Templates that take the box alone: a String literal converts to a box as readily as to a String.
template <typename A, typename = std::enable_if_t<std::is_same_v<A, Any>>>
int32_t toInt(const A& number) {
    return withNumber(number, [](auto v) -> int32_t {
        if constexpr (std::is_floating_point_v<decltype(v)>) return toInt32(v);
        else return static_cast<int32_t>(v);
    });
}
template <typename A, typename = std::enable_if_t<std::is_same_v<A, Any>>>
int64_t toLong(const A& number) {
    return withNumber(number, [](auto v) -> int64_t {
        if constexpr (std::is_floating_point_v<decltype(v)>) return toInt64(v);
        else return static_cast<int64_t>(v);
    });
}
template <typename A, typename = std::enable_if_t<std::is_same_v<A, Any>>>
int16_t toShort(const A& number) {
    return withNumber(number, [](auto v) -> int16_t { return toShort(v); });
}
template <typename A, typename = std::enable_if_t<std::is_same_v<A, Any>>>
int8_t toByte(const A& number) {
    return withNumber(number, [](auto v) -> int8_t { return toByte(v); });
}
template <typename A, typename = std::enable_if_t<std::is_same_v<A, Any>>>
double toDouble(const A& number) {
    return withNumber(number, [](auto v) -> double { return static_cast<double>(v); });
}
template <typename A, typename = std::enable_if_t<std::is_same_v<A, Any>>>
float toFloat(const A& number) {
    return withNumber(number, [](auto v) -> float { return static_cast<float>(v); });
}

// `a ?: b` where b is itself nullable: the whole is nullable.
template <typename T, typename U>
auto elvis(const std::optional<T>& value, const std::optional<U>& fallback) -> std::optional<std::common_type_t<T, U>> {
    if (value.has_value()) return std::optional<std::common_type_t<T, U>>{*value};
    if (fallback.has_value()) return std::optional<std::common_type_t<T, U>>{*fallback};
    return std::nullopt;
}
template <typename T, typename U>
T elvis(const std::optional<T>& value, const U& fallback) { return value.has_value() ? *value : static_cast<T>(fallback); }

} // namespace ktox
