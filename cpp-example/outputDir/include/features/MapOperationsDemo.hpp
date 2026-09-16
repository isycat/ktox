#pragma once

#include "ktox-lib.hpp"

// package: com.example.features

namespace com {
    namespace example {
        namespace features {

            using namespace ktox;

            int32_t demoBuildMap() {
                auto scores = ktox::LinkedMap<std::string, int32_t>{};
                scores["alice"] = 95;
                scores["bob"] = 87;
                scores["carol"] = 92;
                return scores.size();
            }

            int32_t demoMapLiteral() {
                const auto colors = ktox::LinkedMap<std::string, int32_t>{std::make_pair("red", 1), std::make_pair("green", 2), std::make_pair("blue", 3)};
                return colors.size();
            }

            int32_t demoMapAccess() {
                auto m = ktox::LinkedMap<std::string, int32_t>{};
                m["x"] = 10;
                m["y"] = 20;
                return ktox::getOrDefault(m, "x", 0) + ktox::getOrDefault(m, "y", 0);
            }

            bool demoContainsKey() {
                const auto m = ktox::LinkedMap<std::string, int32_t>{std::make_pair("a", 1), std::make_pair("b", 2)};
                return m.count("a") > 0 && !m.count("z") > 0;
            }

            int32_t demoGetOrDefault() {
                const auto m = ktox::LinkedMap<std::string, int32_t>{std::make_pair("x", 42)};
                const auto found = ktox::getOrDefault(m, "x", 0);
                const auto missing = ktox::getOrDefault(m, "z", 99);
                return found + missing;
            }

            bool demoMapIsEmpty() {
                const auto empty = ktox::LinkedMap<std::string, int32_t>{};
                const auto nonempty = ktox::LinkedMap<std::string, int32_t>{std::make_pair("a", 1)};
                return empty.empty() && !nonempty.empty();
            }

            int32_t demoMapSize() {
                const auto m = ktox::LinkedMap<std::string, int32_t>{std::make_pair("a", 1), std::make_pair("b", 2), std::make_pair("c", 3)};
                return m.size();
            }

            int32_t demoMapKeys() {
                const auto m = ktox::LinkedMap<std::string, int32_t>{std::make_pair("a", 1), std::make_pair("b", 2), std::make_pair("c", 3)};
                const auto ks = ktox::keys(m);
                return ks.size();
            }

            int32_t demoMapValues() {
                const auto m = ktox::LinkedMap<std::string, int32_t>{std::make_pair("a", 1), std::make_pair("b", 2), std::make_pair("c", 3)};
                const auto vs = ktox::values(m);
                return vs.size();
            }

            int32_t demoMapValuesTransform() {
                const auto m = ktox::LinkedMap<std::string, int32_t>{std::make_pair("a", 1), std::make_pair("b", 2), std::make_pair("c", 3)};
                const auto filtered = ktox::filterValues(m, [&](auto&& it) {
                return it > 1;
});
                return filtered.size();
            }

            int32_t demoFilterKeys() {
                const auto m = ktox::LinkedMap<std::string, int32_t>{std::make_pair("apple", 1), std::make_pair("banana", 2), std::make_pair("avocado", 3)};
                const auto aKeys = ktox::filterKeys(m, [&](auto&& it) {
                return ktox::starts_with(it, "a");
});
                return aKeys.size();
            }

            int32_t demoFilterValues() {
                const auto m = ktox::LinkedMap<std::string, int32_t>{std::make_pair("a", 1), std::make_pair("b", 2), std::make_pair("c", 3), std::make_pair("d", 4)};
                const auto large = ktox::filterValues(m, [&](auto&& it) {
                return it > 2;
});
                return large.size();
            }

            int32_t demoForEachMap() {
                const auto m = ktox::LinkedMap<std::string, int32_t>{std::make_pair("x", 1), std::make_pair("y", 2), std::make_pair("z", 3)};
                auto total = 0;
                for (auto& [k, v] : m) {
                    total += v;
                }
                return total;
            }

            int32_t demoPairsToMap() {
                const auto pairs = ktox::List<std::pair<std::string, int32_t>>{std::make_pair("a", 1), std::make_pair("b", 2), std::make_pair("c", 3)};
                const auto m = ktox::toMap(pairs);
                return m.size();
            }

        } // namespace features
    } // namespace example
} // namespace com
