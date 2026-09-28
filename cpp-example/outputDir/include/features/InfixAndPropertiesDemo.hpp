#pragma once

#include "ktox-lib.hpp"

// package: com.example.features

namespace com {
    namespace example {
        namespace features {

            using namespace ktox;

            class Vector2 : public ktox::KtObject {
            public:
                int32_t x;
                int32_t y;

                Vector2(int32_t x, int32_t y) : x(x), y(y) {}

                int32_t dot(std::shared_ptr<Vector2> other) {
                    return ktox::add32(ktox::mul32(x, other->x), ktox::mul32(y, other->y));
                }

                int32_t manhattanDistanceTo(std::shared_ptr<Vector2> other) {
                    const auto dx = (x > other->x ? ktox::sub32(x, other->x) : ktox::sub32(other->x, x));
                    const auto dy = (y > other->y ? ktox::sub32(y, other->y) : ktox::sub32(other->y, y));
                    return ktox::add32(dx, dy);
                }

                std::string toString() override { return "com.example.features.Vector2"; }

            };

            std::string surroundWith(std::string self, std::string delimiter) {
                return delimiter + self + delimiter;
            }

            std::string demoInfix() {
                auto a = std::make_shared<Vector2>(3, 4);
                auto b = std::make_shared<Vector2>(1, 2);
                const auto dotProduct = a->dot(b);
                const auto dist = a->manhattanDistanceTo(b);
                const auto surrounded = surroundWith("hello", "**");
                return "" + ktox::toString(dotProduct) + ":" + ktox::toString(dist) + ":" + ktox::toString(surrounded) + "";
            }

            class Rectangle : public ktox::KtObject {
            public:
                int32_t width;
                int32_t height;
                std::string __label_field = "";

                Rectangle(int32_t width, int32_t height) : width(width), height(height) {}

                int32_t getArea() const {
                    return ktox::mul32(width, height);
                }

                int32_t getPerimeter() const {
                    return ktox::mul32(2, (ktox::add32(width, height)));
                }

                std::string getLabel() const {
                    return ktox::to_upper(__label_field);
                }

                void setLabel(std::string value) {
                    __label_field = ktox::trim(value);
                }

                std::string toString() override { return "com.example.features.Rectangle"; }

            };

            std::string demoPropertyGetters() {
                const auto r = std::make_shared<Rectangle>(4, 5);
                return ktox::concat({ktox::toString(r->getArea()), ":", ktox::toString(r->getPerimeter())});
            }

            std::string demoPropertySetter() {
                auto r = std::make_shared<Rectangle>(1, 1);
                r->setLabel("  hello  ");
                return r->getLabel();
            }

            std::string demoWhenBlock(int32_t n) {
                return [&]() -> std::string {
                    if (n == 1) {
                        const std::string msg = "one";
                        return msg;
                    }
                    else if (n == 2) {
                        const std::string msg = "two";
                        return msg;
                    }
                    else {
                        const std::string msg = "other";
                        return msg;
                    }
                }();
            }

            std::string demoWhenBlockStatement(int32_t n) {
                std::string result = "none";
                if (n == 0) {
                    const std::string base = "zero";
                    result = base;
                }
                else {
                    const std::string base = "nonzero";
                    result = "" + ktox::toString(base) + "(" + ktox::toString(n) + ")";
                }
                return result;
            }

            int32_t demoImplicitReturn() {
                const auto result = ktox::run([&]() {
                const auto a = 10;
                const auto b = 20;
                return ktox::add32(a, b);
});
                return result;
            }

            std::string demoImplicitReturnLambda() {
                const auto value = ktox::let(std::string("  kotlin  "), [&](auto&& it) {
                const auto trimmed = ktox::trim(it);
                return ktox::to_upper(trimmed);
});
                return value;
            }

        } // namespace features
    } // namespace example
} // namespace com
