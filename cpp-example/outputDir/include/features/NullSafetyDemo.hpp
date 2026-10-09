#pragma once

#include "ktox-lib.hpp"

// package: com.example.features

namespace com {
    namespace example {
        namespace features {

            using namespace ktox;

            int32_t demoNullable() {
                std::optional<int32_t> value = std::nullopt;
                if (1 > 0) {
                    value = 42;
                }
                const auto result = value.value_or(-1);
                return result;
            }

            std::string demoNullableString() {
                const std::optional<std::string> s = "hello";
                const std::string upper = ktox::safe_call(s, [&](auto&& __it) { return ktox::to_upper(__it); }).value_or("none");
                return upper;
            }

            std::string demoNullChain() {
                const std::optional<std::string> name = "World";
                const std::string greeting = ktox::safe_call(name, [&](auto&& __it) { return ktox::let(__it, [&](auto&& it) {
                return "Hello, " + ktox::toString(it) + "!";
}); }).value_or("Hello, stranger!");
                return greeting;
            }

        } // namespace features
    } // namespace example
} // namespace com
