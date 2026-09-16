#pragma once

#include "ktox-lib.hpp"

#include "features/ScopeFunctionsDemo.hpp"
#include "features/CollectionOperationsDemo.hpp"
#include "features/AdvancedCollectionsDemo.hpp"
#include "features/ClassFeaturesDemo.hpp"
#include "features/MapOperationsDemo.hpp"
#include "features/NewFeaturesDemo.hpp"
#include "features/StringOperationsDemo.hpp"
#include "features/ExceptionHandlingDemo.hpp"
#include "features/AdditionalStringAndMiscDemo.hpp"
#include "features/ControlFlowDemo.hpp"
#include "features/Shapes.hpp"
#include "features/InfixAndPropertiesDemo.hpp"
#include "features/Animal.hpp"
#include "features/NullSafetyDemo.hpp"
#include "math/Calculator.hpp"

// package: com.example

namespace com {
    namespace example {

        using namespace features;
        using namespace ktox;
        using namespace math;

        auto main() {
            auto calc = std::make_shared<Calculator>();
            println(calc->add(2, 3));
            println(calc->multiply(4, 5));
            println(calc->divide(10.0, 4.0));
            println(calc->isPositive(7));
            println(demoInheritance());
            println(demoEnum());
            println(demoObject());
            println(demoWhen(2));
            println(demoWhenExpression(-5));
            println(demoWhenExpression(7));
            println(demoWhenExpression(42));
            println(demoWhenBlock(1));
            println(demoWhenBlock(3));
            println(demoWhenBlockStatement(0));
            println(demoWhenBlockStatement(5));
            println(demoControlFlow());
            println(demoRanges());
            println(demoDoWhile());
            println(demoStringTemplate());
            println(demoCounter());
            println(demoProduct());
            println(demoBox());
            println(demoCompanion());
            println(demoNullable());
            println(demoNullableString());
            println(demoNullChain());
            println(demoLetTransform());
            println(demoLetChain());
            println(demoAlso());
            println(demoApply());
            println(demoRun());
            println(demoTakeIf());
            println(demoRepeat());
            println(demoStringLength());
            println(demoCaseConversion());
            println(demoStringTrim());
            println(demoStringChecks());
            println(demoStringReplace());
            println(demoStringSplit());
            println(demoStringParsing());
            println(demoForEach());
            println(demoMap());
            println(demoFilter());
            println(demoAnyAll());
            println(demoFirstLast());
            println(demoIsEmpty());
            println(demoSortedReversed());
            println(demoJoinToString());
            println(demoCollectionSize());
            println(demoInfix());
            println(demoPropertyGetters());
            println(demoPropertySetter());
            println(demoImplicitReturn());
            println(demoImplicitReturnLambda());
            println(demoFlatMap());
            println(demoZip());
            println(demoTakeDrop());
            println(demoTakeDropWhile());
            println(demoDistinct());
            println(demoSum());
            println(demoSumOf());
            println(demoFold());
            println(demoReduce());
            println(demoForEachIndexed());
            println(demoMapIndexed());
            println(demoFilterIndexed());
            println(demoGroupBy());
            println(demoAssociateBy());
            println(demoSortedBy());
            println(demoSortedByDescending());
            println(demoMinMaxByOrNull());
            println(demoFlatten());
            println(demoConcat());
            println(demoBuildMap());
            println(demoMapLiteral());
            println(demoMapAccess());
            println(demoContainsKey());
            println(demoGetOrDefault());
            println(demoMapIsEmpty());
            println(demoMapSize());
            println(demoMapKeys());
            println(demoMapValues());
            println(demoMapValuesTransform());
            println(demoFilterKeys());
            println(demoFilterValues());
            println(demoForEachMap());
            println(demoPairsToMap());
            println(demoThrowAndCatch());
            println(demoCatchWithMessage());
            println(demoNestedTryCatch());
            println(demoSafeDivide(10, 2));
            println(demoMultipleCatches());
            println(demoIsBlank());
            println(demoPadStart());
            println(demoPadEnd());
            println(demoRemovePrefixSuffix());
            println(demoRepeatString());
            println(demoLines());
            println(demoContains());
            println(demoSubstring());
            println(demoIndexOf());
            println(demoReversedString());
            println(demoTrimStartEnd());
            println(demoPair());
            println(demoWith());
            println(demoNewTakeUnless());
            println(demoLastOrNull());
            println(demoReversed());
            println(demoSortedWith());
            println(demoMultiInterface());
            println(demoCar());
            println(demoInvoke());
        }

    } // namespace example
} // namespace com
