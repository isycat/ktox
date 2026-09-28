#pragma once

#include "ktox-lib.hpp"

// package: com.example.features

namespace com {
    namespace example {
        namespace features {

            using namespace ktox;

            enum class Color {
                RED,
                GREEN,
                BLUE
            };

            inline std::string Color_name(Color value) {
                switch (value) {
                    case Color::RED: return "RED";
                    case Color::GREEN: return "GREEN";
                    case Color::BLUE: return "BLUE";
                }
                return "";
            }
            inline std::string ktox_enum_name(Color value) { return Color_name(value); }

            inline int32_t Color_ordinal(Color value) {
                switch (value) {
                    case Color::RED: return 0;
                    case Color::GREEN: return 1;
                    case Color::BLUE: return 2;
                }
                return -1;
            }

            inline ktox::List<Color> Color_values() {
                return {Color::RED, Color::GREEN, Color::BLUE};
            }

            inline Color Color_valueOf(const std::string& name) {
                for (auto&& entry : Color_values()) {
                    if (Color_name(entry) == name) return entry;
                }
                throw ktox::IllegalArgumentException("No enum constant Color." + name);
            }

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
                    return [&]() -> std::string {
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
                return [&]() -> std::string {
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

        } // namespace features
    } // namespace example
} // namespace com
