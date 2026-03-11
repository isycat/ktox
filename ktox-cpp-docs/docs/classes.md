# Language Guide: Classes & Objects

This section covers how Kotlin classes, interfaces, and objects are transpiled to C++.

### Classes

Kotlin classes are transpiled to C++ `class` declarations. Primary constructor parameters with `val` or `var` become public fields.

**Kotlin:**
```kotlin
class Person(val name: String, var age: Int) {
    fun greet() {
        println("Hello, $name")
    }
}
```

**C++:**
```cpp
class Person {
public:
    std::string name;
    int32_t age;

    Person(std::string name, int32_t age) : name(name), age(age) {}

    void greet() {
        println("Hello, " + ktox::toString(name));
    }
};
```

### Inheritance & Interfaces

`ktox-cpp` supports single inheritance and multiple interfaces, mapping them to C++ `public` inheritance.

**Kotlin:**
```kotlin
interface Drawable {
    fun draw()
}

open class Shape(val color: String)

class Circle(color: String, val radius: Double) : Shape(color), Drawable {
    override fun draw() {
        println("Drawing a $color circle")
    }
}
```

**C++:**
```cpp
class Drawable {
public:
    virtual ~Drawable() = default;
    virtual void draw() = 0;
};

class Shape {
public:
    std::string color;
    Shape(std::string color) : color(color) {}
};

class Circle : public Shape, public Drawable {
public:
    double radius;

    Circle(std::string color, double radius) 
        : Shape(color), radius(radius) {}

    void draw() override {
        println("Drawing a " + ktox::toString(color) + " circle");
    }
};
```

### Objects and Singletons

Kotlin `object` declarations are transpiled to Meyer's singletons in C++.

**Kotlin:**
```kotlin
object Database {
    val name = "Production"
    fun connect() { /* ... */ }
}
```

**C++:**
```cpp
class Database {
public:
    static Database& instance() {
        static Database inst;
        return inst;
    }

    std::string name = "Production";
    void connect() { /* ... */ }

private:
    Database() = default;
};
```

### Data Classes

`data class` declarations generate standard C++ boilerplate like `operator==` and `toString()`.

**Kotlin:**
```kotlin
data class Point(val x: Int, val y: Int)
```

**C++:**
```cpp
class Point {
public:
    int32_t x;
    int32_t y;

    Point(int32_t x, int32_t y) : x(x), y(y) {}

    bool operator==(const Point& other) const {
        return x == other.x && y == other.y;
    }

    std::string toString() const {
        return "Point(x=" + ktox::toString(x) + ", y=" + ktox::toString(y) + ")";
    }
};
```

### Operator Overloading

`ktox-cpp` maps Kotlin `operator` functions to C++ operator overloads.

**Kotlin:**
```kotlin
class Vec2(val x: Float, val y: Float) {
    operator fun plus(other: Vec2) = Vec2(x + other.x, y + other.y)
}
```

**C++:**
```cpp
class Vec2 {
public:
    float x;
    float y;

    Vec2(float x, float y) : x(x), y(y) {}

    Vec2 plus(Vec2 other) {
        return Vec2(x + other.x, y + other.y);
    }
};

inline Vec2 operator+(Vec2 a, Vec2 b) {
    return a.plus(b);
}
```
