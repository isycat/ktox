# ktox-core

The **language-agnostic** heart of the ktox transpiler framework.

## What lives here

`ktox-core` owns all Kotlin-semantic decisions:

- **AST traversal** — walking `KtFile`, `KtClass`, `KtNamedFunction`, `KtProperty`, `KtObjectDeclaration`, etc.
- **Dispatch** — deciding *that* an element needs to be transpiled and routing it to the correct transpiler interface.
- **Kotlin-semantic skips** — e.g. `@ReplaceReferencesWithLiteral` causes a declaration to be suppressed; this is a Kotlin annotation semantics decision, not a Lua or C++ decision.
- **Companion-object expansion** — iterating companion members is a Kotlin concept; core does it, language modules render the results.
- **`init {}` traversal** — core dispatches each statement in an `init` block; language modules decide how to render those statements.

## What does NOT live here

Any rendering or target-language syntax. If you find yourself writing Lua keywords, C++ qualifiers, or any language-specific string inside `ktox-core`, **stop** — that logic belongs in the language module.

## The rule

> **ktox-core decides *that* an element is transpiled.  
> Language modules decide *how* to render it.**

Ask yourself before every line:
- *"Would this need to change for C++? Lua? Python? R? Brainfuck?"*  
  → Yes → it does not belong here.

## Key interfaces

| Interface | Language module implements |
|-----------|---------------------------|
| `KtFileTranspiler` | Top-level file structure, imports, namespace/package |
| `KtClassTranspiler` | `transpileClassDeclaration`, `transpileInterfaceDeclaration`, `transpileEnumClassDeclaration` |
| `KtFunctionTranspiler` | `transpileNamedFunction` (core default handles `@ReplaceReferencesWithLiteral` skip) |
| `KtPropertyTranspiler` | `transpileProperty` (core default handles `@ReplaceReferencesWithLiteral` skip) |
| `KtObjectTranspiler` | `transpileObjectDeclaration` (core default handles companion expansion) |
| `KtExpressionTranspiler` | All expression rendering |
| `KtBinaryExpressionTranspiler` | Binary operator rendering |
| `KtWhenTranspiler` | `when` expression rendering |

## Adding a new language

Implement the interfaces above in a new module. `ktox-core` requires **zero modifications**.
