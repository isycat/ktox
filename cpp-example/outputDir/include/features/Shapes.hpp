#pragma once

#include "ktox-lib.hpp"

// package: com.example.features

namespace com {
    namespace example {
        namespace features {

            enum class Color {
                RED,
                GREEN,
                BLUE
            };

            struct ShapeRegistry {
                static ShapeRegistry& instance()
                {
                    static ShapeRegistry inst;
                    return inst;
                }

                std::string getDefaultColor() {
                    return "RED";
                }

                std::string colorName(Color c) {
                    return [&]() {
                        if (c == Color::RED) {
                            return "red";
                        }
                        else if (c == Color::GREEN) {
                            return "green";
                        }
                        else if (c == Color::BLUE) {
                            return "blue";
                        }
                        else {
                            return "unknown";
                        }
                    }();
                }

            };

            std::string demoEnum() {
                return ShapeRegistry::instance().colorName(Color::RED);
            }

            std::string demoObject() {
                return ShapeRegistry::instance().getDefaultColor();
            }

            std::string demoWhen(int32_t n) {
                std::string result = "other";
                if (n == 1) {
                    result = "one";
                }
                else if (n == 2) {
                    result = "two";
                }
                else if (n == 3) {
                    result = "three";
                }
                return result;
            }

            std::string demoWhenExpression(int32_t n) {
                return [&]() {
                    if (n < 0) {
                        return "negative";
                    }
                    else if (n == 0) {
                        return "zero";
                    }
                    else if (n < 10) {
                        return "small";
                    }
                    else {
                        return "large";
                    }
                }();
            }

            std::string demoWhenBlock(int32_t n) {
                return [&]() {
                    if (n < 0) {
                        auto abs = -n;
                        return "negative: " + ktox::toString(abs) + "";
                    }
                    else if (n == 0) {
                        std::string tag = "zero";
                        return "is " + ktox::toString(tag) + "";
                    }
                    else {
                        std::string msg = "positive";
                        return "" + ktox::toString(msg) + ": " + ktox::toString(n) + "";
                    }
                }();
            }

        } // namespace features
    } // namespace example
} // namespace com
