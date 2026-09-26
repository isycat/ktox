#pragma once

#include "ktox-lib.hpp"

// package: com.example.features

namespace com {
    namespace example {
        namespace features {

            using namespace ktox;

            bool demoIsBlank() {
                const std::string blank = "   ";
                const std::string nonBlank = "hello";
                return ktox::is_blank(blank) && !ktox::is_blank(nonBlank);
            }

            std::string demoPadStart() {
                const std::string n = "42";
                return ktox::pad_start(n, 5, '0');
            }

            std::string demoPadEnd() {
                const std::string s = "hi";
                return ktox::pad_end(s, 6, '-');
            }

            std::string demoRemovePrefixSuffix() {
                const std::string s = "<<hello>>";
                const auto noPrefix = ktox::remove_prefix(s, "<<");
                return ktox::remove_suffix(noPrefix, ">>");
            }

            std::string demoRepeatString() {
                const std::string s = "ab";
                return ktox::str_repeat(s, 3);
            }

            int32_t demoLines() {
                const std::string text = "line1\nline2\nline3";
                const auto lines = ktox::split(text, "\n");
                return static_cast<int32_t>(lines.size());
            }

            bool demoContains() {
                const std::string s = "Hello, World!";
                return ktox::contains(s, "World") && !ktox::contains(s, "Kotlin");
            }

            std::string demoSubstring() {
                const std::string s = "Hello, World!";
                return ktox::substring(s, 7, 12);
            }

            int32_t demoIndexOf() {
                const std::string s = "abcdefg";
                return ktox::indexOfElement(s, "cde");
            }

            std::string demoReversedString() {
                const std::string s = "kotlin";
                return ktox::reversed(s);
            }

            std::string demoTrimStartEnd() {
                const std::string s = "   hello   ";
                const auto left = ktox::ltrim(s);
                const auto right = ktox::rtrim(left);
                return right;
            }

            int32_t demoPair() {
                const auto p = std::make_pair(10, 20);
                return ktox::add32(p.first, p.second);
            }

            int32_t demoWith() {
                const auto result = ktox::with(42, [&](auto& self) {
                return ktox::mul32(self, 2);
});
                return result;
            }

        } // namespace features
    } // namespace example
} // namespace com
