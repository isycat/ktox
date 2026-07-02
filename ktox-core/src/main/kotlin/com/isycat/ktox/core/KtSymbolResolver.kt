package com.isycat.ktox.core

import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtClass
import org.jetbrains.kotlin.psi.KtConstructor
import org.jetbrains.kotlin.psi.KtDotQualifiedExpression
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.psi.KtNamedFunction

/**
 * Utility to resolve parameter names from Kotlin calls using PSI and classpath reflection.
 */
object KtSymbolResolver {
    /**
     * Resolves the parameter names for the function or constructor called by [call].
     * Returns a list of parameter names, which may contain nulls if names are not available.
     */
    fun resolveParameterNames(
        call: KtCallExpression,
        fileTranspiler: KtFileTranspiler,
    ): List<String?> {
        // Resolve the function/constructor to get parameter names.
        val resolved =
            when (val callee = call.calleeExpression) {
                is KtNameReferenceExpression -> {
                    // The SOURCE callee (lowering stamp) — parameter lists live on the source symbol.
                    fileTranspiler.resolveSymbol(call.sourceCalleeName() ?: callee.getReferencedName())
                }

                is KtDotQualifiedExpression -> {
                    val name = (callee.selectorExpression as? KtNameReferenceExpression)?.getReferencedName()
                    // Try to resolve the full expression (e.g. dota.createUnitByName)
                    fileTranspiler.resolveSymbol(callee.text)
                        ?: name?.let { fileTranspiler.resolveSymbol(it) }
                    // If it's something like dota.createUnitByName, it might be an import.
                    // resolveSymbol(callee.text) should have handled it if it's in allFiles.
                    // If not, we try the short name.
                }

                else -> {
                    null
                }
            }

        return when (resolved) {
            is KtNamedFunction -> resolved.valueParameters.map { it.name }
            is KtClass -> resolved.primaryConstructorParameters.map { it.name }
            is KtConstructor<*> -> resolved.valueParameters.map { it.name }
            null -> resolveViaClasspath(call, fileTranspiler)
            else -> emptyList()
        }
    }

    private fun resolveViaClasspath(
        call: KtCallExpression,
        fileTranspiler: KtFileTranspiler,
    ): List<String?> {
        val calleeText = call.sourceCalleeName() ?: call.calleeExpression?.text ?: return emptyList()
        val fqn = fileTranspiler.resolveFqn(calleeText, fileTranspiler.file) ?: return emptyList()

        return try {
            val cls = Class.forName(fqn)
            // It's a class/constructor
            val params =
                cls.constructors
                    .firstOrNull()
                    ?.parameters
                    ?.map { it.name }
            if (params != null) {
                params
            } else {
                // Try to find as a top-level function in a Kt file
                val pkg = fqn.substringBeforeLast('.')
                val simpleName = fqn.substringAfterLast('.')
                val ktClsName = "$pkg.${simpleName.replaceFirstChar { it.titlecase() }}Kt"
                val ktCls = Class.forName(ktClsName)
                ktCls.methods
                    .find { it.name == simpleName }
                    ?.parameters
                    ?.map { it.name } ?: emptyList()
            }
        } catch (_: Exception) {
            // Try to find as a top-level function in a Kt file directly if Class.forName(fqn) failed
            try {
                val pkg = fqn.substringBeforeLast('.')
                val simpleName = fqn.substringAfterLast('.')
                val ktClsName = "$pkg.${simpleName.replaceFirstChar { it.uppercase() }}Kt"
                val ktCls = Class.forName(ktClsName)
                ktCls.methods
                    .find { it.name == simpleName }
                    ?.parameters
                    ?.map { it.name } ?: emptyList()
            } catch (_: Exception) {
                emptyList()
            }
        }
    }
}
