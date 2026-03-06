#pragma once

#include "ktox-lib.hpp"

// package: com.example.features

namespace com {
    namespace example {
        namespace features {

            int32_t demoNullable() {
                std::optional<int32_t> value = null;
                if (1 > 0) {
                    value = 42;
                }
                const auto result = value ?: -1;
                return result;
            }

            std::string demoNullableString() {
                const std::optional<std::string> s = "hello";
                const auto upper = ktox::safe_call(s, [&](auto& __it) { return __it.uppercase(); }) ?: "none";
                return upper;
            }

            std::string demoNullChain() {
                const std::optional<std::string> name = "World";
                "Hello, " + std::to_string(it) + "!";
                const auto greeting = ktox::safe_call(name, [&](auto& __it) { return __it.let([&]() {
}); }) ?: "Hello, stranger!";
                return greeting;
            }

        } // namespace features
    } // namespace example
} // namespace com
