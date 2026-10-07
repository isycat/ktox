#pragma once

#include "ktox-lib.hpp"

// package: com.example.features

namespace com {
    namespace example {
        namespace features {

            using namespace ktox;

            int32_t demoForEach() {
                const auto numbers = ktox::List<int32_t>{1, 2, 3, 4, 5};
                auto total = 0;
                ktox::forEach(numbers, [&](auto&& it) {
                ktox::addAssign32(total, it);
});
                return total;
            }

            int32_t demoMap() {
                const auto numbers = ktox::List<int32_t>{1, 2, 3, 4, 5};
                const auto doubled = ktox::map(numbers, [&](auto&& it) {
                return ktox::mul32(it, 2);
});
                return static_cast<int32_t>(doubled.size());
            }

            int32_t demoFilter() {
                const auto numbers = ktox::List<int32_t>{-2, -1, 0, 1, 2, 3};
                const auto positives = ktox::filter(numbers, [&](auto&& it) {
                return it > 0;
});
                return static_cast<int32_t>(positives.size());
            }

            bool demoAnyAll() {
                const auto numbers = ktox::List<int32_t>{1, 2, 3, 4, 5};
                const auto hasEven = ktox::any(numbers, [&](auto&& it) {
                return ktox::rem32(it, 2) == 0;
});
                const auto allPositive = ktox::all(numbers, [&](auto&& it) {
                return it > 0;
});
                return hasEven && allPositive;
            }

            int32_t demoFirstLast() {
                const auto numbers = ktox::List<int32_t>{10, 20, 30, 40, 50};
                const auto first = ktox::first(numbers);
                const auto last = ktox::last(numbers);
                return ktox::add32(first, last);
            }

            bool demoIsEmpty() {
                const auto empty = ktox::List<int32_t>{};
                const auto nonEmpty = ktox::List<int32_t>{1, 2, 3};
                return empty.empty() && !nonEmpty.empty();
            }

            int32_t demoSortedReversed() {
                const auto numbers = ktox::List<int32_t>{3, 1, 4, 1, 5, 9, 2, 6};
                const auto sorted = ktox::sorted(numbers);
                const auto reversed = ktox::reversed(numbers);
                return ktox::add32(ktox::first(sorted), ktox::first(reversed));
            }

            std::string demoJoinToString() {
                const auto words = ktox::List<std::string>{"alpha", "beta", "gamma"};
                return ktox::joinToString(words, ", ");
            }

            int32_t demoCollectionSize() {
                const auto items = ktox::List<std::string>{"a", "b", "c", "d"};
                return static_cast<int32_t>(items.size());
            }

        } // namespace features
    } // namespace example
} // namespace com
