#pragma once

#include "ktox-lib.hpp"

// package: com.example.features

namespace com {
    namespace example {
        namespace features {

            using namespace ktox;

            int32_t demoFlatMap() {
                const auto nested = ktox::List<ktox::List<int32_t>>{ktox::List<int32_t>{1, 2}, ktox::List<int32_t>{3, 4}, ktox::List<int32_t>{5}};
                const auto flat = ktox::flatMap(nested, [&](auto&& it) {
                return it;
});
                return flat.size();
            }

            int32_t demoZip() {
                const auto a = ktox::List<int32_t>{1, 2, 3};
                const auto b = ktox::List<int32_t>{10, 20, 30};
                const auto pairs = ktox::zip(a, b);
                return pairs.size();
            }

            int32_t demoTakeDrop() {
                const auto nums = ktox::List<int32_t>{1, 2, 3, 4, 5, 6, 7, 8, 9, 10};
                const auto taken = ktox::take(nums, 3);
                const auto dropped = ktox::drop(nums, 7);
                return taken.size() + dropped.size();
            }

            int32_t demoTakeDropWhile() {
                const auto nums = ktox::List<int32_t>{1, 2, 3, 4, 5, 6, 7};
                const auto small = ktox::take_while(nums, [&](auto&& it) {
                return it < 4;
});
                const auto large = ktox::drop_while(nums, [&](auto&& it) {
                return it < 5;
});
                return small.size() + large.size();
            }

            int32_t demoDistinct() {
                const auto dupes = ktox::List<int32_t>{1, 2, 2, 3, 3, 3, 4};
                const auto unique = ktox::distinct(dupes);
                return unique.size();
            }

            int32_t demoSum() {
                const auto nums = ktox::List<int32_t>{1, 2, 3, 4, 5};
                return ktox::sum(nums);
            }

            int32_t demoSumOf() {
                const auto words = ktox::List<std::string>{"hello", "world", "kotlin"};
                return ktox::sumOf(words, [&](auto&& it) {
                return it.size();
});
            }

            int32_t demoFold() {
                const auto nums = ktox::List<int32_t>{1, 2, 3, 4, 5};
                return ktox::fold(nums, 0, [&](auto acc, auto it) {
                return acc + it;
});
            }

            int32_t demoReduce() {
                const auto nums = ktox::List<int32_t>{1, 2, 3, 4, 5};
                return ktox::reduce(nums, [&](auto acc, auto it) {
                return acc + it;
});
            }

            int32_t demoForEachIndexed() {
                const auto items = ktox::List<std::string>{"a", "b", "c"};
                auto total = 0;
                ktox::forEachIndexed(items, [&](auto index, auto __1) {
                total += index;
});
                return total;
            }

            int32_t demoMapIndexed() {
                const auto items = ktox::List<std::string>{"x", "y", "z"};
                const auto indexed = ktox::mapIndexed(items, [&](auto index, auto __1) {
                return index * 2;
});
                return indexed.size();
            }

            int32_t demoFilterIndexed() {
                const auto nums = ktox::List<int32_t>{10, 20, 30, 40, 50};
                const auto evens = ktox::filterIndexed(nums, [&](auto index, auto __1) {
                return index % 2 == 0;
});
                return evens.size();
            }

            int32_t demoGroupBy() {
                const auto nums = ktox::List<int32_t>{1, 2, 3, 4, 5, 6};
                const auto grouped = ktox::groupBy(nums, [&](auto&& it) {
                return it % 2;
});
                return grouped.size();
            }

            int32_t demoAssociateBy() {
                const auto words = ktox::List<std::string>{"apple", "banana", "cherry"};
                const auto byLength = ktox::associateBy(words, [&](auto&& it) {
                return it.size();
});
                return byLength.size();
            }

            int32_t demoSortedBy() {
                const auto words = ktox::List<std::string>{"banana", "apple", "cherry", "date"};
                const auto sorted = ktox::sortedBy(words, [&](auto&& it) {
                return it.size();
});
                return sorted.size();
            }

            int32_t demoSortedByDescending() {
                const auto words = ktox::List<std::string>{"banana", "apple", "cherry", "date"};
                const auto sorted = ktox::sortedByDescending(words, [&](auto&& it) {
                return it.size();
});
                return sorted.size();
            }

            bool demoMinMaxByOrNull() {
                const auto nums = ktox::List<int32_t>{3, 1, 4, 1, 5, 9, 2, 6};
                const auto minVal = ktox::minByOrNull(nums, [&](auto&& it) {
                return it;
});
                const auto maxVal = ktox::maxByOrNull(nums, [&](auto&& it) {
                return it;
});
                return minVal != std::nullopt && maxVal != std::nullopt;
            }

            int32_t demoFlatten() {
                const auto nested = ktox::List<ktox::List<int32_t>>{ktox::List<int32_t>{1, 2, 3}, ktox::List<int32_t>{4, 5}, ktox::List<int32_t>{6}};
                const auto flat = ktox::flatten(nested);
                return flat.size();
            }

            int32_t demoConcat() {
                const auto a = ktox::List<int32_t>{1, 2, 3};
                const auto b = ktox::List<int32_t>{4, 5, 6};
                const auto combined = ktox::concat(a, b);
                return combined.size();
            }

        } // namespace features
    } // namespace example
} // namespace com
