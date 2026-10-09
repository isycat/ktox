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
                const std::string upper = ktox::to_upper(word);
                const std::string lower = ktox::to_lower(word);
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

            #ifndef KTOX_RUNTIME_COM_EXAMPLE_FEATURES_REPLACE_6F750D28_DECLARED
            #define KTOX_RUNTIME_COM_EXAMPLE_FEATURES_REPLACE_6F750D28_DECLARED
            std::string replace(std::string self, std::string oldValue, std::string newValue, bool ignoreCase = false);
            #endif

            std::string demoStringReplace() {
                const std::string original = "Hello World";
                return replace(original, "World", "C++");
            }

            #ifndef KTOX_RUNTIME_COM_EXAMPLE_FEATURES_SPLIT_2DD67372_DECLARED
            #define KTOX_RUNTIME_COM_EXAMPLE_FEATURES_SPLIT_2DD67372_DECLARED
            ktox::List<std::string> CharSequence_split_VarargString_Boolean_Int(std::string self, ktox::List<std::string> delimiters, bool ignoreCase = false, int32_t limit = 0);
            #endif

            int32_t demoStringSplit() {
                const std::string csv = "alpha,beta,gamma,delta";
                const auto parts = CharSequence_split_VarargString_Boolean_Int(csv, ktox::List<std::string>{","});
                return static_cast<int32_t>(parts.size());
            }

            int32_t demoStringParsing() {
                const std::string numberStr = "42";
                return ktox::toInt(numberStr);
            }

            #ifndef KTOX_RUNTIME_COM_EXAMPLE_FEATURES_INDEXOF_E567883D_DECLARED
            #define KTOX_RUNTIME_COM_EXAMPLE_FEATURES_INDEXOF_E567883D_DECLARED
            int32_t indexOf(std::string self, std::string string, int32_t startIndex = 0, bool ignoreCase = false);
            #endif

            #ifndef KTOX_RUNTIME_COM_EXAMPLE_FEATURES_REPLACE_6F750D28
            #define KTOX_RUNTIME_COM_EXAMPLE_FEATURES_REPLACE_6F750D28
            std::string replace(std::string self, std::string oldValue, std::string newValue, bool ignoreCase) {
                auto occurrence = indexOf(self, oldValue, 0, ignoreCase);
                if (occurrence < 0) {
                    return self;
                }
                const int32_t step = (static_cast<int32_t>(oldValue.size()) < 1 ? 1 : static_cast<int32_t>(oldValue.size()));
                const auto result = ktox::StringBuilder();
                auto copied = 0;
                while (true) {
                    result.append(ktox::substring(self, copied, occurrence));
                    result.append(newValue);
                    copied = ktox::add32(occurrence, static_cast<int32_t>(oldValue.size()));
                    if (occurrence >= static_cast<int32_t>(self.size())) {
                        break;
                    }
                    occurrence = indexOf(self, oldValue, ktox::add32(occurrence, step), ignoreCase);
                    if (occurrence <= 0) {
                        break;
                    }
                }
                result.append(ktox::substring(self, copied));
                return ktox::toString(result);
            }
            #endif

            #ifndef KTOX_RUNTIME_COM_EXAMPLE_FEATURES_KTOXFINDANYOF__STRINGOPERATIONSDEMO_310E_2D60BE72_DECLARED
            #define KTOX_RUNTIME_COM_EXAMPLE_FEATURES_KTOXFINDANYOF__STRINGOPERATIONSDEMO_310E_2D60BE72_DECLARED
            std::optional<std::pair<int32_t, std::string>> ktoxFindAnyOf__StringOperationsDemo_310e(std::string text, ktox::Collection<std::string> strings, int32_t startIndex, bool ignoreCase, bool last);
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
                    auto __ktox_opt_match = ktoxFindAnyOf__StringOperationsDemo_310e(text, strings, search, ignoreCase, false);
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

            #ifndef KTOX_RUNTIME_COM_EXAMPLE_FEATURES_KTOXCHAREQUALS__STRINGOPERATIONSDEMO_310E_F4CE195E_DECLARED
            #define KTOX_RUNTIME_COM_EXAMPLE_FEATURES_KTOXCHAREQUALS__STRINGOPERATIONSDEMO_310E_F4CE195E_DECLARED
            bool ktoxCharEquals__StringOperationsDemo_310e(char a, char b, bool ignoreCase);
            #endif

            #ifndef KTOX_RUNTIME_COM_EXAMPLE_FEATURES_KTOXREGIONMATCHES__STRINGOPERATIONSDEMO_310E_169555A7_DECLARED
            #define KTOX_RUNTIME_COM_EXAMPLE_FEATURES_KTOXREGIONMATCHES__STRINGOPERATIONSDEMO_310E_169555A7_DECLARED
            bool ktoxRegionMatches__StringOperationsDemo_310e(std::string text, int32_t offset, std::string other, bool ignoreCase);
            #endif

            #ifndef KTOX_RUNTIME_COM_EXAMPLE_FEATURES_KTOXREGIONMATCHES__STRINGOPERATIONSDEMO_310E_169555A7
            #define KTOX_RUNTIME_COM_EXAMPLE_FEATURES_KTOXREGIONMATCHES__STRINGOPERATIONSDEMO_310E_169555A7
            bool ktoxRegionMatches__StringOperationsDemo_310e(std::string text, int32_t offset, std::string other, bool ignoreCase) {
                if (offset < 0 || ktox::add32(offset, static_cast<int32_t>(other.size())) > static_cast<int32_t>(text.size())) {
                    return false;
                }
                auto index = 0;
                while (index < static_cast<int32_t>(other.size())) {
                    if (!ktoxCharEquals__StringOperationsDemo_310e(text[ktox::add32(offset, index)], other[index], ignoreCase)) {
                        return false;
                    }
                    ktox::addAssign32(index, 1);
                }
                return true;
            }
            #endif

            #ifndef KTOX_RUNTIME_COM_EXAMPLE_FEATURES_KTOXCHAREQUALS__STRINGOPERATIONSDEMO_310E_F4CE195E
            #define KTOX_RUNTIME_COM_EXAMPLE_FEATURES_KTOXCHAREQUALS__STRINGOPERATIONSDEMO_310E_F4CE195E
            bool ktoxCharEquals__StringOperationsDemo_310e(char a, char b, bool ignoreCase) {
                if (a == b) {
                    return true;
                }
                if (!ignoreCase) {
                    return false;
                }
                return ktox::uppercaseChar(a) == ktox::uppercaseChar(b) || ktox::lowercaseChar(a) == ktox::lowercaseChar(b);
            }
            #endif

            #ifndef KTOX_RUNTIME_COM_EXAMPLE_FEATURES_INDEXOF_E567883D
            #define KTOX_RUNTIME_COM_EXAMPLE_FEATURES_INDEXOF_E567883D
            int32_t indexOf(std::string self, std::string string, int32_t startIndex, bool ignoreCase) {
                int32_t index = (startIndex < 0 ? 0 : (!ignoreCase && startIndex > static_cast<int32_t>(self.size()) ? static_cast<int32_t>(self.size()) : startIndex));
                while (index <= ktox::sub32(static_cast<int32_t>(self.size()), static_cast<int32_t>(string.size()))) {
                    if (ktoxRegionMatches__StringOperationsDemo_310e(self, index, string, ignoreCase)) {
                        return index;
                    }
                    ktox::addAssign32(index, 1);
                }
                return -1;
            }
            #endif

            #ifndef KTOX_RUNTIME_COM_EXAMPLE_FEATURES_LASTINDEXOF_957D7173_DECLARED
            #define KTOX_RUNTIME_COM_EXAMPLE_FEATURES_LASTINDEXOF_957D7173_DECLARED
            int32_t lastIndexOf(std::string self, std::string string, ktox::Defaulted<int32_t> __ktox_given_startIndex = {}, bool ignoreCase = false);
            #endif

            #ifndef KTOX_RUNTIME_COM_EXAMPLE_FEATURES_KTOXFINDANYOF__STRINGOPERATIONSDEMO_310E_2D60BE72
            #define KTOX_RUNTIME_COM_EXAMPLE_FEATURES_KTOXFINDANYOF__STRINGOPERATIONSDEMO_310E_2D60BE72
            std::optional<std::pair<int32_t, std::string>> ktoxFindAnyOf__StringOperationsDemo_310e(std::string text, ktox::Collection<std::string> strings, int32_t startIndex, bool ignoreCase, bool last) {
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
                            if (ktoxRegionMatches__StringOperationsDemo_310e(text, index, candidate, ignoreCase)) {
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
                            if (ktoxRegionMatches__StringOperationsDemo_310e(text, index, candidate, ignoreCase)) {
                                return std::pair<int32_t, std::string>(index, candidate);
                            }
                        }
                        ktox::addAssign32(index, 1);
                    }
                }
                return std::nullopt;
            }
            #endif

            #ifndef KTOX_RUNTIME_COM_EXAMPLE_FEATURES_LASTINDEXOF_957D7173
            #define KTOX_RUNTIME_COM_EXAMPLE_FEATURES_LASTINDEXOF_957D7173
            int32_t lastIndexOf(std::string self, std::string string, ktox::Defaulted<int32_t> __ktox_given_startIndex, bool ignoreCase) {
                int32_t startIndex = __ktox_given_startIndex.orElse([&]() -> int32_t { return ktox::sub32(static_cast<int32_t>(self.size()), 1); });
                const int32_t latest = (ignoreCase ? ktox::sub32(static_cast<int32_t>(self.size()), 1) : ktox::sub32(static_cast<int32_t>(self.size()), static_cast<int32_t>(string.size())));
                int32_t index = (startIndex > latest ? latest : startIndex);
                while (index >= 0) {
                    if (ktoxRegionMatches__StringOperationsDemo_310e(self, index, string, ignoreCase)) {
                        return index;
                    }
                    ktox::subAssign32(index, 1);
                }
                return -1;
            }
            #endif

        } // namespace features
    } // namespace example
} // namespace com
