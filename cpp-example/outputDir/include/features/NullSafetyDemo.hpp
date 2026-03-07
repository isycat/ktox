#pragma once

#include "ktox-lib.hpp"

// package: com.example.features

namespace com {
    namespace example {
        namespace features {

            int32_t demoNullable() {
                std::optional<int32_t> value = std::nullopt;
                if (1 > 0) {
                    value = 42;
                }
                auto result = value.value_or(-1);
                return result;
            }

            std::string demoNullableString() {
                std::optional<std::string> s = "hello";
                return s.value_or("none");
            }

            int32_t demoNullChain() {
                std::optional<int32_t> x = 5;
                auto result = x.value_or(0);
                return result * 2;
            }

        } // namespace features
    } // namespace example
} // namespace com
