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
                const std::string noPrefix = ktox::remove_prefix(s, "<<");
                return ktox::remove_suffix(noPrefix, ">>");
            }

            std::string demoRepeatString() {
                const std::string s = "ab";
                return ktox::str_repeat(s, 3);
            }

            #ifndef KTOX_RUNTIME_COM_EXAMPLE_FEATURES_LINES_A85BC349_DECLARED
            #define KTOX_RUNTIME_COM_EXAMPLE_FEATURES_LINES_A85BC349_DECLARED
            ktox::List<std::string> CharSequence_lines(std::string self);
            #endif

            int32_t demoLines() {
                const std::string text = "line1\nline2\nline3";
                const auto lines_ = CharSequence_lines(text);
                return static_cast<int32_t>(lines_.size());
            }

            #ifndef KTOX_RUNTIME_COM_EXAMPLE_FEATURES_CONTAINS_3B579EEA_DECLARED
            #define KTOX_RUNTIME_COM_EXAMPLE_FEATURES_CONTAINS_3B579EEA_DECLARED
            bool CharSequence_contains(std::string self, std::string other, bool ignoreCase = false);
            #endif

            bool demoContains() {
                const std::string s = "Hello, World!";
                return CharSequence_contains(s, "World") && !CharSequence_contains(s, "Kotlin");
            }

            std::string demoSubstring() {
                const std::string s = "Hello, World!";
                return ktox::substring(s, 7, 12);
            }

            #ifndef KTOX_RUNTIME_COM_EXAMPLE_FEATURES_INDEXOF_E567883D_DECLARED
            #define KTOX_RUNTIME_COM_EXAMPLE_FEATURES_INDEXOF_E567883D_DECLARED
            int32_t indexOf(std::string self, std::string string, int32_t startIndex = 0, bool ignoreCase = false);
            #endif

            int32_t demoIndexOf() {
                const std::string s = "abcdefg";
                return indexOf(s, "cde");
            }

            std::string demoReversedString() {
                const std::string s = "kotlin";
                return ktox::reversed(s);
            }

            std::string demoTrimStartEnd() {
                const std::string s = "   hello   ";
                const std::string left = ktox::ltrim(s);
                const std::string right = ktox::rtrim(left);
                return right;
            }

            int32_t demoPair() {
                const auto p = std::pair<int32_t, int32_t>(10, 20);
                return ktox::add32(p.first, p.second);
            }

            int32_t demoWith() {
                const auto result = ktox::with(42, [&](auto& self) {
                return ktox::mul32(self, 2);
});
                return result;
            }

            #ifndef KTOX_RUNTIME_COM_EXAMPLE_FEATURES_KTOXREGIONMATCHES__ADDITIONALSTRINGANDMISCDEMO_310E_7D9E687B_DECLARED
            #define KTOX_RUNTIME_COM_EXAMPLE_FEATURES_KTOXREGIONMATCHES__ADDITIONALSTRINGANDMISCDEMO_310E_7D9E687B_DECLARED
            bool ktoxRegionMatches__AdditionalStringAndMiscDemo_310e(std::string text, int32_t offset, std::string other, bool ignoreCase);
            #endif

            #ifndef KTOX_RUNTIME_COM_EXAMPLE_FEATURES_INDEXOF_E567883D
            #define KTOX_RUNTIME_COM_EXAMPLE_FEATURES_INDEXOF_E567883D
            int32_t indexOf(std::string self, std::string string, int32_t startIndex, bool ignoreCase) {
                int32_t index = (startIndex < 0 ? 0 : (!ignoreCase && startIndex > static_cast<int32_t>(self.size()) ? static_cast<int32_t>(self.size()) : startIndex));
                while (index <= ktox::sub32(static_cast<int32_t>(self.size()), static_cast<int32_t>(string.size()))) {
                    if (ktoxRegionMatches__AdditionalStringAndMiscDemo_310e(self, index, string, ignoreCase)) {
                        return index;
                    }
                    ktox::addAssign32(index, 1);
                }
                return -1;
            }
            #endif

            #ifndef KTOX_RUNTIME_COM_EXAMPLE_FEATURES_CONTAINS_3B579EEA
            #define KTOX_RUNTIME_COM_EXAMPLE_FEATURES_CONTAINS_3B579EEA
            bool CharSequence_contains(std::string self, std::string other, bool ignoreCase) {
                return indexOf(ktox::toString(self), ktox::toString(other), 0, ignoreCase) >= 0;
            }
            #endif

            #ifndef KTOX_RUNTIME_COM_EXAMPLE_FEATURES_KTOXFINDANYOF__ADDITIONALSTRINGANDMISCDEMO_310E_EC50AC50_DECLARED
            #define KTOX_RUNTIME_COM_EXAMPLE_FEATURES_KTOXFINDANYOF__ADDITIONALSTRINGANDMISCDEMO_310E_EC50AC50_DECLARED
            std::optional<std::pair<int32_t, std::string>> ktoxFindAnyOf__AdditionalStringAndMiscDemo_310e(std::string text, ktox::Collection<std::string> strings, int32_t startIndex, bool ignoreCase, bool last);
            #endif

            #ifndef KTOX_RUNTIME_COM_EXAMPLE_FEATURES_SPLIT_2DD67372_DECLARED
            #define KTOX_RUNTIME_COM_EXAMPLE_FEATURES_SPLIT_2DD67372_DECLARED
            ktox::List<std::string> CharSequence_split_VarargString_Boolean_Int(std::string self, ktox::List<std::string> delimiters, bool ignoreCase = false, int32_t limit = 0);
            #endif

            #ifndef KTOX_RUNTIME_COM_EXAMPLE_FEATURES_SPLIT_2DD67372
            #define KTOX_RUNTIME_COM_EXAMPLE_FEATURES_SPLIT_2DD67372
            ktox::List<std::string> CharSequence_split_VarargString_Boolean_Int(std::string self, ktox::List<std::string> delimiters, bool ignoreCase, int32_t limit) {
                if (limit < 0) {
                    throw ktox::IllegalArgumentException(ktox::toString("Limit must be non-negative, but was ") + ktox::toString(limit));
                }
                const std::string text = ktox::toString(self);
                const auto result = ktox::List<std::string>{};
                if (static_cast<int32_t>(delimiters.size()) == 1 && !delimiters[0].empty()) {
                    const std::string delimiter = delimiters[0];
                    auto current = 0;
                    auto next = indexOf(text, delimiter, current, ignoreCase);
                    if (next == -1 || limit == 1) {
                        return ktox::List<std::string>{text};
                    }
                    while (next != -1) {
                        result.add(ktox::substring(text, current, next));
                        current = ktox::add32(next, static_cast<int32_t>(delimiter.size()));
                        if (limit > 0 && static_cast<int32_t>(result.size()) == ktox::sub32(limit, 1)) {
                            break;
                        }
                        next = indexOf(text, delimiter, current, ignoreCase);
                    }
                    result.add(ktox::substring(text, current));
                    return result;
                }
                const auto strings = ktox::toList(delimiters);
                auto start = 0;
                auto search = 0;
                auto counted = 0;
                while (true) {
                    ktox::addAssign32(counted, 1);
                    if ((limit > 0 && counted >= limit) || search > static_cast<int32_t>(text.size())) {
                        break;
                    }
                    auto __ktox_opt_match = ktoxFindAnyOf__AdditionalStringAndMiscDemo_310e(text, strings, search, ignoreCase, false);
                    if (!__ktox_opt_match.has_value()) {
                        break;
                    }
                    const auto match = __ktox_opt_match.value();
                    result.add(ktox::substring(text, start, match.first));
                    start = ktox::add32(match.first, static_cast<int32_t>(match.second.size()));
                    search = ktox::add32(start, (match.second.empty() ? 1 : 0));
                }
                result.add(ktox::substring(text, start));
                return result;
            }
            #endif

            #ifndef KTOX_RUNTIME_COM_EXAMPLE_FEATURES_LINES_A85BC349
            #define KTOX_RUNTIME_COM_EXAMPLE_FEATURES_LINES_A85BC349
            ktox::List<std::string> CharSequence_lines(std::string self) {
                return CharSequence_split_VarargString_Boolean_Int(self, ktox::List<std::string>{"\r\n", "\n", "\r"});
            }
            #endif

            #ifndef KTOX_RUNTIME_COM_EXAMPLE_FEATURES_KTOXCHAREQUALS__ADDITIONALSTRINGANDMISCDEMO_310E_38EF927E_DECLARED
            #define KTOX_RUNTIME_COM_EXAMPLE_FEATURES_KTOXCHAREQUALS__ADDITIONALSTRINGANDMISCDEMO_310E_38EF927E_DECLARED
            bool ktoxCharEquals__AdditionalStringAndMiscDemo_310e(char a, char b, bool ignoreCase);
            #endif

            #ifndef KTOX_RUNTIME_COM_EXAMPLE_FEATURES_KTOXREGIONMATCHES__ADDITIONALSTRINGANDMISCDEMO_310E_7D9E687B
            #define KTOX_RUNTIME_COM_EXAMPLE_FEATURES_KTOXREGIONMATCHES__ADDITIONALSTRINGANDMISCDEMO_310E_7D9E687B
            bool ktoxRegionMatches__AdditionalStringAndMiscDemo_310e(std::string text, int32_t offset, std::string other, bool ignoreCase) {
                if (offset < 0 || ktox::add32(offset, static_cast<int32_t>(other.size())) > static_cast<int32_t>(text.size())) {
                    return false;
                }
                auto index = 0;
                while (index < static_cast<int32_t>(other.size())) {
                    if (!ktoxCharEquals__AdditionalStringAndMiscDemo_310e(text[ktox::add32(offset, index)], other[index], ignoreCase)) {
                        return false;
                    }
                    ktox::addAssign32(index, 1);
                }
                return true;
            }
            #endif

            #ifndef KTOX_RUNTIME_COM_EXAMPLE_FEATURES_LASTINDEXOF_957D7173_DECLARED
            #define KTOX_RUNTIME_COM_EXAMPLE_FEATURES_LASTINDEXOF_957D7173_DECLARED
            int32_t lastIndexOf(std::string self, std::string string, ktox::Defaulted<int32_t> __ktox_given_startIndex = {}, bool ignoreCase = false);
            #endif

            #ifndef KTOX_RUNTIME_COM_EXAMPLE_FEATURES_LASTINDEXOF_957D7173
            #define KTOX_RUNTIME_COM_EXAMPLE_FEATURES_LASTINDEXOF_957D7173
            int32_t lastIndexOf(std::string self, std::string string, ktox::Defaulted<int32_t> __ktox_given_startIndex, bool ignoreCase) {
                int32_t startIndex = __ktox_given_startIndex.orElse([&]() -> int32_t { return ktox::sub32(static_cast<int32_t>(self.size()), 1); });
                const int32_t latest = (ignoreCase ? ktox::sub32(static_cast<int32_t>(self.size()), 1) : ktox::sub32(static_cast<int32_t>(self.size()), static_cast<int32_t>(string.size())));
                int32_t index = (startIndex > latest ? latest : startIndex);
                while (index >= 0) {
                    if (ktoxRegionMatches__AdditionalStringAndMiscDemo_310e(self, index, string, ignoreCase)) {
                        return index;
                    }
                    ktox::subAssign32(index, 1);
                }
                return -1;
            }
            #endif

            #ifndef KTOX_RUNTIME_COM_EXAMPLE_FEATURES_KTOXCHAREQUALS__ADDITIONALSTRINGANDMISCDEMO_310E_38EF927E
            #define KTOX_RUNTIME_COM_EXAMPLE_FEATURES_KTOXCHAREQUALS__ADDITIONALSTRINGANDMISCDEMO_310E_38EF927E
            bool ktoxCharEquals__AdditionalStringAndMiscDemo_310e(char a, char b, bool ignoreCase) {
                if (a == b) {
                    return true;
                }
                if (!ignoreCase) {
                    return false;
                }
                return ktox::uppercaseChar(a) == ktox::uppercaseChar(b) || ktox::lowercaseChar(a) == ktox::lowercaseChar(b);
            }
            #endif

            #ifndef KTOX_RUNTIME_COM_EXAMPLE_FEATURES_KTOXFINDANYOF__ADDITIONALSTRINGANDMISCDEMO_310E_EC50AC50
            #define KTOX_RUNTIME_COM_EXAMPLE_FEATURES_KTOXFINDANYOF__ADDITIONALSTRINGANDMISCDEMO_310E_EC50AC50
            std::optional<std::pair<int32_t, std::string>> ktoxFindAnyOf__AdditionalStringAndMiscDemo_310e(std::string text, ktox::Collection<std::string> strings, int32_t startIndex, bool ignoreCase, bool last) {
                if (!ignoreCase && static_cast<int32_t>(strings.size()) == 1) {
                    const std::string string = ktox::first(strings);
                    const int32_t found = (last ? lastIndexOf(text, string, startIndex) : indexOf(text, string, startIndex));
                    if (found < 0) {
                        return std::nullopt;
                    }
                    else {
                        return std::pair<int32_t, std::string>(found, string);
                    }
                }
                if (last) {
                    int32_t index = (startIndex > ktox::sub32(static_cast<int32_t>(text.size()), 1) ? ktox::sub32(static_cast<int32_t>(text.size()), 1) : startIndex);
                    while (index >= 0) {
                        for (auto&& candidate : strings) {
                            if (ktoxRegionMatches__AdditionalStringAndMiscDemo_310e(text, index, candidate, ignoreCase)) {
                                return std::pair<int32_t, std::string>(index, candidate);
                            }
                        }
                        ktox::subAssign32(index, 1);
                    }
                }
                else {
                    int32_t index = (startIndex < 0 ? 0 : startIndex);
                    while (index <= static_cast<int32_t>(text.size())) {
                        for (auto&& candidate : strings) {
                            if (ktoxRegionMatches__AdditionalStringAndMiscDemo_310e(text, index, candidate, ignoreCase)) {
                                return std::pair<int32_t, std::string>(index, candidate);
                            }
                        }
                        ktox::addAssign32(index, 1);
                    }
                }
                return std::nullopt;
            }
            #endif

        } // namespace features
    } // namespace example
} // namespace com
