#pragma once

#include "ktox-lib.hpp"

// package: com.example.features

namespace com {
    namespace example {
        namespace features {

            int32_t demoStringLength() {
                const auto greeting = "Hello, World!";
                return greeting.size();
            }

            std::string demoCaseConversion() {
                const auto word = "Kotlin";
                const auto upper = ktox::to_upper(word);
                const auto lower = ktox::to_lower(word);
                return upper + " " + lower;
            }

            std::string demoStringTrim() {
                const auto padded = "   hello   ";
                return ktox::trim(padded);
            }

            bool demoStringChecks() {
                const auto url = "https://example.com";
                const auto isHttps = ktox::starts_with(url, "https");
                const auto hasDotCom = ktox::ends_with(url, ".com");
                return isHttps && hasDotCom;
            }

            std::string demoStringReplace() {
                const auto original = "Hello World";
                return ktox::replace_all(original, "World", "C++");
            }

            int32_t demoStringSplit() {
                const auto csv = "alpha,beta,gamma,delta";
                const auto parts = ktox::split(csv, ",");
                return parts.size();
            }

            int32_t demoStringParsing() {
                const auto numberStr = "42";
                return std::stoi(numberStr);
            }

        } // namespace features
    } // namespace example
} // namespace com
