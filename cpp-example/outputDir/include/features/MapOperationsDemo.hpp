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
                return static_cast<int32_t>(scores.size());
            }

            int32_t demoMapLiteral() {
                const auto colors = ktox::LinkedMap<std::string, int32_t>{std::pair<std::string, int32_t>("red", 1), std::pair<std::string, int32_t>("green", 2), std::pair<std::string, int32_t>("blue", 3)};
                return static_cast<int32_t>(colors.size());
            }

            int32_t demoMapAccess() {
                auto m = ktox::LinkedMap<std::string, int32_t>{};
                m["x"] = 10;
                m["y"] = 20;
                return ktox::add32(ktox::getOrDefault(m, "x", 0), ktox::getOrDefault(m, "y", 0));
            }

            bool demoContainsKey() {
                const auto m = ktox::LinkedMap<std::string, int32_t>{std::pair<std::string, int32_t>("a", 1), std::pair<std::string, int32_t>("b", 2)};
                return m.count("a") > 0 && !(m.count("z") > 0);
            }

            int32_t demoGetOrDefault() {
                const auto m = ktox::LinkedMap<std::string, int32_t>{std::pair<std::string, int32_t>("x", 42)};
                const auto found = ktox::getOrDefault(m, "x", 0);
                const auto missing = ktox::getOrDefault(m, "z", 99);
                return ktox::add32(found, missing);
            }

            bool demoMapIsEmpty() {
                const auto empty = ktox::LinkedMap<std::string, int32_t>{};
                const auto nonempty = ktox::LinkedMap<std::string, int32_t>{std::pair<std::string, int32_t>("a", 1)};
                return empty.empty() && !nonempty.empty();
            }

            int32_t demoMapSize() {
                const auto m = ktox::LinkedMap<std::string, int32_t>{std::pair<std::string, int32_t>("a", 1), std::pair<std::string, int32_t>("b", 2), std::pair<std::string, int32_t>("c", 3)};
                return static_cast<int32_t>(m.size());
            }

            int32_t demoMapKeys() {
                const auto m = ktox::LinkedMap<std::string, int32_t>{std::pair<std::string, int32_t>("a", 1), std::pair<std::string, int32_t>("b", 2), std::pair<std::string, int32_t>("c", 3)};
                const auto ks = ktox::keys(m);
                return static_cast<int32_t>(ks.size());
            }

            int32_t demoMapValues() {
                const auto m = ktox::LinkedMap<std::string, int32_t>{std::pair<std::string, int32_t>("a", 1), std::pair<std::string, int32_t>("b", 2), std::pair<std::string, int32_t>("c", 3)};
                const auto vs = ktox::values(m);
                return static_cast<int32_t>(vs.size());
            }

            int32_t demoMapValuesTransform() {
                const auto m = ktox::LinkedMap<std::string, int32_t>{std::pair<std::string, int32_t>("a", 1), std::pair<std::string, int32_t>("b", 2), std::pair<std::string, int32_t>("c", 3)};
                const auto filtered = ktox::filterValues(m, [&](auto&& it) {
                return it > 1;
});
                return static_cast<int32_t>(filtered.size());
            }

            int32_t demoFilterKeys() {
                const auto m = ktox::LinkedMap<std::string, int32_t>{std::pair<std::string, int32_t>("apple", 1), std::pair<std::string, int32_t>("banana", 2), std::pair<std::string, int32_t>("avocado", 3)};
                const auto aKeys = ktox::filterKeys(m, [&](auto&& it) {
                return ktox::starts_with(it, "a");
});
                return static_cast<int32_t>(aKeys.size());
            }

            int32_t demoFilterValues() {
                const auto m = ktox::LinkedMap<std::string, int32_t>{std::pair<std::string, int32_t>("a", 1), std::pair<std::string, int32_t>("b", 2), std::pair<std::string, int32_t>("c", 3), std::pair<std::string, int32_t>("d", 4)};
                const auto large = ktox::filterValues(m, [&](auto&& it) {
                return it > 2;
});
                return static_cast<int32_t>(large.size());
            }

            int32_t demoForEachMap() {
                const auto m = ktox::LinkedMap<std::string, int32_t>{std::pair<std::string, int32_t>("x", 1), std::pair<std::string, int32_t>("y", 2), std::pair<std::string, int32_t>("z", 3)};
                auto total = 0;
                for (auto&& [k, v] : m) {
                    ktox::addAssign32(total, v);
                }
                return total;
            }

            int32_t demoPairsToMap() {
                const auto pairs_ = ktox::List<std::pair<std::string, int32_t>>{std::pair<std::string, int32_t>("a", 1), std::pair<std::string, int32_t>("b", 2), std::pair<std::string, int32_t>("c", 3)};
                const auto m = ktox::toMap(pairs_);
                return static_cast<int32_t>(m.size());
            }

        } // namespace features
    } // namespace example
} // namespace com
