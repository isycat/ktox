#pragma once

#include "ktox-lib.hpp"

// package: com.example.features

namespace com {
    namespace example {
        namespace features {

            using namespace ktox;

            int32_t demoStringLength() {
                const std::string greeting = "Hello, World!";
                return static_cast<int32_t>(greeting.size());
            }

            std::string demoCaseConversion() {
                const std::string word = "Kotlin";
                const auto upper = ktox::to_upper(word);
                const auto lower = ktox::to_lower(word);
                return upper + " " + lower;
            }

            std::string demoStringTrim() {
                const std::string padded = "   hello   ";
                return ktox::trim(padded);
            }

            bool demoStringChecks() {
                const std::string url = "https://example.com";
                const auto isHttps = ktox::starts_with(url, "https");
                const auto hasDotCom = ktox::ends_with(url, ".com");
                return isHttps && hasDotCom;
            }

            std::string demoStringReplace() {
                const std::string original = "Hello World";
                return ktox::replace_all(original, "World", "C++");
            }

            int32_t demoStringSplit() {
                const std::string csv = "alpha,beta,gamma,delta";
                const auto parts = ktox::split(csv, ",");
                return static_cast<int32_t>(parts.size());
            }

            int32_t demoStringParsing() {
                const std::string numberStr = "42";
                return ktox::toInt(numberStr);
            }

        } // namespace features
    } // namespace example
} // namespace com
