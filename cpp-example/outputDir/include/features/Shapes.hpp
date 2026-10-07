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
            inline std::string ktox_enum_string(Color value);

            inline int32_t Color_ordinal(Color value) {
                switch (value) {
                    case Color::RED: return 0;
                    case Color::GREEN: return 1;
                    case Color::BLUE: return 2;
                }
                return -1;
            }
            inline int32_t ktox_enum_ordinal(Color value) { return Color_ordinal(value); }

            inline ktox::List<Color> Color_values() {
                return {Color::RED, Color::GREEN, Color::BLUE};
            }

            inline Color Color_valueOf(const std::string& name) {
                for (auto&& entry : Color_values()) {
                    if (Color_name(entry) == name) return entry;
                }
                throw ktox::IllegalArgumentException("No enum constant Color." + name);
            }

            inline ktox::List<Color> ktox_enum_values(Color) { return Color_values(); }
            inline Color ktox_enum_valueOf(Color, const std::string& name) { return Color_valueOf(name); }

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
                }

                std::string toString() { return "com.example.features.ShapeRegistry"; }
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
            }

            inline std::string ktox_enum_string(Color value) { return Color_name(value); }

        } // namespace features
    } // namespace example
} // namespace com
