#pragma once

#include "ktox-lib.hpp"

// package: com.example.features

namespace com {
    namespace example {
        namespace features {

            class Counter {
            public:
                int32_t count;

                int32_t increment() {
                    this->count++;
                    return this->count;
                }

                auto reset() {
                    this->count = 0;
                }

                int32_t readCount() {
                    return this->count;
                }

            };

            class Describable {
            public:
                virtual std::string describe() = 0;
                virtual ~Describable() = default;
            };

            class Product {
            public:
                std::string name;
                int32_t price;

                Product(std::string name, int32_t price) : name(name), price(price) {}

                virtual std::string describe() {
                    return "" + ktox::toString(this->name) + ": " + ktox::toString(this->price) + "";
                }

            };

            template <typename T>
            class Box {
            public:
                T value;

                Box(T value) : value(value) {}

                T get() {
                    return this->value;
                }

            };

            class Config {
            public:
                std::string host;
                int32_t port;

                Config(std::string host, int32_t port) : host(host), port(port) {}

                static constexpr auto DEFAULT_PORT = 8080;
                static Config getDefault() {
                    return Config("localhost", 8080);
                }

                static Config custom(std::string host, int32_t port) {
                    return Config(host, port);
                }

            };

            class Point {
            public:
                int32_t x;
                int32_t y;

                Point(int32_t x, int32_t y) : x(x), y(y) {}

                Point plus(Point other) {
                    return Point(this->x + other.x, this->y + other.y);
                }

                std::string describe() {
                    return "(" + ktox::toString(this->x) + "," + ktox::toString(this->y) + ")";
                }

            };

            Point scale(Point self, int32_t factor) {
                return Point(self.x * factor, self.y * factor);
            }

            class Rectangle {
            public:
                int32_t width;
                int32_t height;

                Rectangle(int32_t width, int32_t height) : width(width), height(height) {}

                int32_t getArea() const {
                    return this->width * this->height;
                }

                int32_t getPerimeter() const {
                    return 2 * (this->width + this->height);
                }

                std::string describeArea() {
                    return "area=" + ktox::toString(this->getArea()) + "";
                }

                std::string describePerimeter() {
                    return "perimeter=" + ktox::toString(this->getPerimeter()) + "";
                }

            };

            int32_t demoCounter() {
                auto c = Counter();
                c.increment();
                c.increment();
                c.increment();
                return c.readCount();
            }

            std::string demoProduct() {
                auto p = Product("Widget", 42);
                return p.describe();
            }

            int32_t demoBox() {
                auto intBox = Box(99);
                auto strBox = Box("hello");
                return intBox.get();
            }

            std::string demoCompanion() {
                auto cfg = Config::getDefault();
                auto custom = Config::custom("example.com", 443);
                return "" + ktox::toString(cfg.host) + ":" + ktox::toString(cfg.port) + " / " + ktox::toString(custom.host) + ":" + ktox::toString(custom.port) + "";
            }

            std::string demoInfix() {
                auto a = Point(1, 2);
                auto b = Point(3, 4);
                auto sum = a.plus(b);
                auto scaled = scale(a, 3);
                return "" + ktox::toString(sum.describe()) + " / " + ktox::toString(scaled.describe()) + "";
            }

            std::string demoGetProperties() {
                auto r = Rectangle(3, 4);
                return "" + ktox::toString(r.describeArea()) + " " + ktox::toString(r.describePerimeter()) + "";
            }

        } // namespace features
    } // namespace example
} // namespace com
