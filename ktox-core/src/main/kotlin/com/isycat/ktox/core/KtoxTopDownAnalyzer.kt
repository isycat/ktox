package com.isycat.ktox.core

import org.jetbrains.kotlin.com.google.common.collect.HashMultimap
import org.jetbrains.kotlin.com.google.common.collect.Multimap
import org.jetbrains.kotlin.com.intellij.psi.PsiElement
import org.jetbrains.kotlin.container.ComponentProvider
import org.jetbrains.kotlin.container.get
import org.jetbrains.kotlin.descriptors.ClassConstructorDescriptor
import org.jetbrains.kotlin.descriptors.ClassDescriptorWithResolutionScopes
import org.jetbrains.kotlin.descriptors.DeclarationDescriptor
import org.jetbrains.kotlin.descriptors.ModuleDescriptor
import org.jetbrains.kotlin.descriptors.PropertyDescriptor
import org.jetbrains.kotlin.descriptors.SimpleFunctionDescriptor
import org.jetbrains.kotlin.descriptors.TypeAliasDescriptor
import org.jetbrains.kotlin.incremental.KotlinLookupLocation
import org.jetbrains.kotlin.incremental.components.NoLookupLocation
import org.jetbrains.kotlin.name.FqName
import org.jetbrains.kotlin.psi.KtAnonymousInitializer
import org.jetbrains.kotlin.psi.KtClass
import org.jetbrains.kotlin.psi.KtClassOrObject
import org.jetbrains.kotlin.psi.KtDeclaration
import org.jetbrains.kotlin.psi.KtDestructuringDeclaration
import org.jetbrains.kotlin.psi.KtElement
import org.jetbrains.kotlin.psi.KtEnumEntry
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtImportDirective
import org.jetbrains.kotlin.psi.KtNamedDeclaration
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtObjectDeclaration
import org.jetbrains.kotlin.psi.KtPackageDirective
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.kotlin.psi.KtScript
import org.jetbrains.kotlin.psi.KtSecondaryConstructor
import org.jetbrains.kotlin.psi.KtTypeAlias
import org.jetbrains.kotlin.psi.KtVisitorVoid
import org.jetbrains.kotlin.resolve.AnalyzerExtensions
import org.jetbrains.kotlin.resolve.BindingTrace
import org.jetbrains.kotlin.resolve.BodiesResolveContext
import org.jetbrains.kotlin.resolve.BodyResolver
import org.jetbrains.kotlin.resolve.ControlFlowAnalyzer
import org.jetbrains.kotlin.resolve.DeclarationResolver
import org.jetbrains.kotlin.resolve.DescriptorUtils
import org.jetbrains.kotlin.resolve.ExceptionWrappingKtVisitorVoid
import org.jetbrains.kotlin.resolve.FilePreprocessor
import org.jetbrains.kotlin.resolve.QualifiedExpressionResolver
import org.jetbrains.kotlin.resolve.TopDownAnalysisContext
import org.jetbrains.kotlin.resolve.TopDownAnalysisMode
import org.jetbrains.kotlin.resolve.calls.smartcasts.DataFlowInfo
import org.jetbrains.kotlin.resolve.lazy.DeclarationScopeProvider
import org.jetbrains.kotlin.resolve.lazy.FileScopeProvider
import org.jetbrains.kotlin.resolve.lazy.ForceResolveUtil
import org.jetbrains.kotlin.resolve.lazy.LazyDeclarationResolver
import org.jetbrains.kotlin.resolve.lazy.descriptors.LazyClassDescriptor

/**
 * The frontend's declaration analysis without its diagnostic checkers: what `LazyTopDownAnalyzer.analyzeDeclarations`
 * does to RESOLVE a module (descriptors, headers, bodies, the control flow analysis that records whether an expression
 * is used as a value), and nothing of what it does to REPORT on one.
 *
 * A transpiler reads the binding trace and never a diagnostic, and the program it reads compiled on the JVM already,
 * every check passed. The checkers only `report`, never `record` (OverrideResolver, DeclarationsChecker, OverloadResolver,
 * the redeclaration and classifier-usage checks: each read through), so the trace they leave behind is the trace they
 * found. Measured on pocket2's lua module (quiet, a flight recording of the K1 prime): the override check took 25% of
 * the analysis, the declarations checker 21%, overloads, redeclarations and classifier usages 6% more - half of the
 * 14 s the frontend took to type 247 files.
 *
 * The registration of declarations is the analyzer's own, line for line; the body resolution calls the resolver's
 * steps around its declarations checker (the resolver is a Java class whose steps are private, so the one method is
 * reached by reflection, and the resolver as a whole stands in where it cannot be). `-Dktox.k1.checkers=true` runs the
 * frontend's own analyzer instead, for comparison.
 */
internal class KtoxTopDownAnalyzer(
    container: ComponentProvider,
    private val trace: BindingTrace,
) {
    private val declarationResolver: DeclarationResolver = container.get()
    private val moduleDescriptor: ModuleDescriptor = container.get()
    private val lazyDeclarationResolver: LazyDeclarationResolver = container.get()
    private val bodyResolver: BodyResolver = container.get()
    private val fileScopeProvider: FileScopeProvider = container.get()
    private val declarationScopeProvider: DeclarationScopeProvider = container.get()
    private val qualifiedExpressionResolver: QualifiedExpressionResolver = container.get()
    private val filePreprocessor: FilePreprocessor = container.get()
    private val controlFlowAnalyzer: ControlFlowAnalyzer = container.get()
    private val analyzerExtensions: AnalyzerExtensions = container.get()

    /** The resolver's body-resolution steps alone, or null where this compiler's resolver does not spell them so. */
    private val resolveBehaviorDeclarationBodies: java.lang.reflect.Method? =
        try {
            BodyResolver::class.java.getDeclaredMethod("resolveBehaviorDeclarationBodies", BodiesResolveContext::class.java).also {
                it.isAccessible = true
            }
        } catch (e: Throwable) {
            null
        }

    fun analyzeDeclarations(declarations: Collection<PsiElement>): TopDownAnalysisContext {
        val c = TopDownAnalysisContext(TopDownAnalysisMode.TopLevelDeclarations, DataFlowInfo.EMPTY, declarationScopeProvider, null)
        val topLevelFqNames = HashMultimap.create<FqName, KtElement>()
        val properties = ArrayList<KtProperty>()
        val functions = ArrayList<KtNamedFunction>()
        val typeAliases = ArrayList<KtTypeAlias>()
        val destructuringDeclarations = ArrayList<KtDestructuringDeclaration>()

        for (declaration in declarations) {
            var visitor: KtVisitorVoid? = null
            visitor =
                ExceptionWrappingKtVisitorVoid(
                    object : KtVisitorVoid() {
                        private fun registerDeclarations(declarations: List<KtDeclaration>) {
                            for (ktDeclaration in declarations) ktDeclaration.accept(visitor!!)
                        }

                        override fun visitDeclaration(dcl: KtDeclaration) {
                            throw IllegalArgumentException("Unsupported declaration: $dcl ${dcl.text}")
                        }

                        override fun visitScript(script: KtScript) {
                            c.scripts.put(script, lazyDeclarationResolver.getScriptDescriptor(script, KotlinLookupLocation(script)))
                            registerDeclarations(script.declarations)
                        }

                        override fun visitKtFile(file: KtFile) {
                            filePreprocessor.preprocessFile(file)
                            registerDeclarations(file.declarations)
                            val packageDirective = file.packageDirective
                            packageDirective?.accept(this)
                            c.addFile(file)
                            if (packageDirective != null) topLevelFqNames.put(file.packageFqName, packageDirective)
                        }

                        override fun visitPackageDirective(directive: KtPackageDirective) {
                            qualifiedExpressionResolver.resolvePackageHeader(directive, moduleDescriptor, trace)
                        }

                        override fun visitImportDirective(importDirective: KtImportDirective) {
                            fileScopeProvider.getImportResolver(importDirective.containingKtFile).forceResolveImport(importDirective)
                        }

                        override fun visitClassOrObject(classOrObject: KtClassOrObject) {
                            val location =
                                if (classOrObject.isTopLevel()) KotlinLookupLocation(classOrObject) else NoLookupLocation.WHEN_RESOLVE_DECLARATION
                            val descriptor =
                                lazyDeclarationResolver.getClassDescriptor(classOrObject, location) as ClassDescriptorWithResolutionScopes
                            c.declaredClasses.put(classOrObject, descriptor)
                            registerDeclarations(classOrObject.declarations)
                            registerTopLevelFqName(topLevelFqNames, classOrObject, descriptor)
                        }

                        override fun visitClass(klass: KtClass) {
                            visitClassOrObject(klass)
                            for (ktParameter in klass.primaryConstructorParameters) {
                                if (ktParameter.hasValOrVar()) {
                                    c.primaryConstructorParameterProperties.put(
                                        ktParameter,
                                        lazyDeclarationResolver.resolveToDescriptor(ktParameter) as PropertyDescriptor,
                                    )
                                }
                            }
                        }

                        override fun visitSecondaryConstructor(constructor: KtSecondaryConstructor) {
                            c.secondaryConstructors.put(
                                constructor,
                                lazyDeclarationResolver.resolveToDescriptor(constructor) as ClassConstructorDescriptor,
                            )
                        }

                        override fun visitEnumEntry(enumEntry: KtEnumEntry) {
                            visitClassOrObject(enumEntry)
                        }

                        override fun visitObjectDeclaration(declaration: KtObjectDeclaration) {
                            visitClassOrObject(declaration)
                        }

                        override fun visitAnonymousInitializer(initializer: KtAnonymousInitializer) {
                            c.anonymousInitializers.put(
                                initializer,
                                lazyDeclarationResolver.resolveToDescriptor(initializer.containingDeclaration) as ClassDescriptorWithResolutionScopes,
                            )
                        }

                        override fun visitDestructuringDeclaration(destructuringDeclaration: KtDestructuringDeclaration) {
                            if (destructuringDeclaration.containingKtFile.isScript()) destructuringDeclarations.add(destructuringDeclaration)
                        }

                        override fun visitNamedFunction(function: KtNamedFunction) {
                            functions.add(function)
                        }

                        override fun visitProperty(property: KtProperty) {
                            properties.add(property)
                        }

                        override fun visitTypeAlias(typeAlias: KtTypeAlias) {
                            typeAliases.add(typeAlias)
                        }
                    },
                )
            declaration.accept(visitor)
        }

        for (function in functions) {
            val descriptor = lazyDeclarationResolver.resolveToDescriptor(function) as SimpleFunctionDescriptor
            c.functions.put(function, descriptor)
            ForceResolveUtil.forceResolveAllContents(descriptor.annotations)
            for (parameter in descriptor.valueParameters) ForceResolveUtil.forceResolveAllContents(parameter.annotations)
        }
        for (property in properties) {
            val descriptor = lazyDeclarationResolver.resolveToDescriptor(property) as PropertyDescriptor
            c.properties.put(property, descriptor)
            registerTopLevelFqName(topLevelFqNames, property, descriptor)
        }
        for (destructuringDeclaration in destructuringDeclarations) {
            for (entry in destructuringDeclaration.entries) {
                val descriptor = lazyDeclarationResolver.resolveToDescriptor(entry) as PropertyDescriptor
                c.destructuringDeclarationEntries[entry] = descriptor
                ForceResolveUtil.forceResolveAllContents(descriptor.annotations)
                registerTopLevelFqName(topLevelFqNames, entry, descriptor)
            }
        }
        for (typeAlias in typeAliases) {
            val descriptor = lazyDeclarationResolver.resolveToDescriptor(typeAlias) as TypeAliasDescriptor
            c.typeAliases[typeAlias] = descriptor
            ForceResolveUtil.forceResolveAllContents(descriptor.annotations)
            registerTopLevelFqName(topLevelFqNames, typeAlias, descriptor)
        }
        for (classDescriptor in c.allClasses) (classDescriptor as LazyClassDescriptor).resolveMemberHeaders()

        declarationResolver.resolveAnnotationsOnFiles(c, fileScopeProvider)

        // The resolver's steps around its declarations checker: the bodies, then the control flow analysis, whose
        // record of an expression used as a value the lowering reads (USED_AS_EXPRESSION), then the extensions.
        val steps = resolveBehaviorDeclarationBodies
        if (steps != null) {
            steps.invoke(bodyResolver, c)
            controlFlowAnalyzer.process(c)
            analyzerExtensions.process(c)
        } else {
            bodyResolver.resolveBodies(c)
        }

        for (file in c.files + c.scripts.keys.map { it.containingKtFile }) {
            fileScopeProvider.getImportResolver(file).forceResolveNonDefaultImports()
        }
        return c
    }

    private fun registerTopLevelFqName(
        topLevelFqNames: Multimap<FqName, KtElement>,
        declaration: KtNamedDeclaration,
        descriptor: DeclarationDescriptor,
    ) {
        if (DescriptorUtils.isTopLevelDeclaration(descriptor)) {
            declaration.fqName?.let { topLevelFqNames.put(it, declaration) }
        }
    }
}
