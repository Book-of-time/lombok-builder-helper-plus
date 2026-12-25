package com.dguner.lombokbuilderhelper;

import com.intellij.codeInspection.AbstractBaseJavaLocalInspectionTool;
import com.intellij.codeInspection.LocalQuickFix;
import com.intellij.codeInspection.ProblemDescriptor;
import com.intellij.codeInspection.ProblemHighlightType;
import com.intellij.codeInspection.ProblemsHolder;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.project.Project;
import com.intellij.psi.JavaElementVisitor;
import com.intellij.psi.JavaPsiFacade;
import com.intellij.psi.PsiAnnotation;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiElementFactory;
import com.intellij.psi.PsiElementVisitor;
import com.intellij.psi.PsiField;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.PsiLocalVariable;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiMethodCallExpression;
import com.intellij.psi.PsiModifier;
import com.intellij.psi.PsiModifierList;
import com.intellij.psi.PsiPackage;
import com.intellij.psi.PsiPrimitiveType;
import com.intellij.psi.PsiReference;
import com.intellij.psi.PsiReturnStatement;
import com.intellij.psi.impl.source.tree.java.PsiIdentifierImpl;
import com.intellij.psi.impl.source.tree.java.PsiMethodCallExpressionImpl;
import com.intellij.psi.impl.source.tree.java.PsiReferenceExpressionImpl;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.psi.search.searches.ReferencesSearch;
import com.intellij.psi.util.PsiUtil;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Objects;
import java.util.Queue;
import java.util.Set;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;

public class LombokBuilderInspection extends AbstractBaseJavaLocalInspectionTool {
    public static final String QUICK_FIX_NAME = "Add all mandatory fields";
    private static final Logger LOG =
            Logger.getInstance("#com.dguner.lombokbuilderhelper.LombokBuilderInspection");
    private final LbiQuickFix myQuickFix = new LbiQuickFix();

    /** JSpecify annotation that marks an enclosing scope (package/class) as null-marked. */
    private static final String JSPECIFY_NULL_MARKED = "org.jspecify.annotations.NullMarked";
    /** JSpecify annotation that suppresses a NullMarked default inherited from the enclosing scope. */
    private static final String JSPECIFY_NULL_UNMARKED = "org.jspecify.annotations.NullUnmarked";
    /** JSpecify annotation that explicitly marks a field as nullable. */
    private static final String JSPECIFY_NULLABLE = "org.jspecify.annotations.Nullable";

    private List<String> processMissingFields(PsiElement expression, List<String> mandatoryFields) {
        Queue<PsiElement> queue = new LinkedList<>();
        Set<PsiElement> seenElements = new HashSet<>();
        queue.offer(expression);

        while (!queue.isEmpty()) {
            PsiElement cur = queue.poll();
            if (cur != null) {
                seenElements.add(cur);
                if (cur instanceof PsiIdentifierImpl) {
                    mandatoryFields.remove(cur.getText());
                }

                if (cur instanceof PsiMethodCallExpressionImpl) {
                    PsiMethod resolvedMethod = ((PsiMethodCallExpressionImpl) cur).resolveMethod();
                    if (resolvedMethod != null) {
                        // If the resolved method is not a lombok method, add the return statement to the queue
                        // to visit its nodes too
                        if (!Objects.equals(resolvedMethod.getClass().getName(),
                                "de.plushnikov.intellij.plugin.psi.LombokLightMethodBuilder")) {
                            for (PsiReturnStatement returnStatement : PsiUtil.findReturnStatements(
                                    resolvedMethod)) {
                                queue.offer(returnStatement.getReturnValue());
                            }
                            // If we are calling build on an element that was a result of a toBuilder call we assume
                            // that the builder already has all mandatory fields set
                        } else if (Objects.equals(resolvedMethod.getName(), "toBuilder")) {
                            mandatoryFields.clear();
                            break;
                        }
                    }
                }

                if (cur instanceof PsiReferenceExpressionImpl) {
                    PsiElement resolvedElement = ((PsiReferenceExpressionImpl) cur).resolve();
                    if (resolvedElement instanceof PsiLocalVariable) {
                        PsiElement initializer =
                                ((PsiLocalVariable) resolvedElement).getInitializer();
                        if (!seenElements.contains(initializer)) {
                            queue.offer(initializer);
                        }

                        Arrays.stream(ReferencesSearch.search(resolvedElement,
                                GlobalSearchScope.fileScope(resolvedElement.getContainingFile()),
                                false).toArray(PsiReference.EMPTY_ARRAY)).forEach(reference -> {
                            if (reference.getElement().getTextRange().getStartOffset()
                                    < cur.getTextRange().getStartOffset()) {
                                PsiElement referenceParent = reference.getElement().getParent();
                                if (!seenElements.contains(referenceParent)) {
                                    queue.offer(referenceParent);
                                }
                            }
                        });
                    }
                }

                for (PsiElement child : cur.getChildren()) {
                    if (!seenElements.contains(child) && (child instanceof PsiIdentifierImpl
                            || child instanceof PsiMethodCallExpressionImpl
                            || child instanceof PsiReferenceExpressionImpl)) {
                        queue.offer(child);
                    }
                }
            }
        }

        return mandatoryFields;
    }

    private PsiClass getContainingBuilderClass(PsiMethod element) {
        PsiClass aClass = element.getContainingClass();
        while (aClass != null && !isClassBuilder(aClass)) {
            aClass = aClass.getContainingClass();
        }

        return aClass;
    }

    private boolean isClassBuilder(PsiClass aClass) {
        // lombok 1.18.48 promoted @SuperBuilder from lombok.experimental to the main package,
        // so both qualified names must be recognized
        final Set<String> builderClassQualifiedNames = Set.of(
                "lombok.Builder",
                "lombok.SuperBuilder",
                "lombok.experimental.SuperBuilder");
        return Arrays.stream(aClass.getAnnotations())
                .anyMatch(annotation -> builderClassQualifiedNames.contains(
                        annotation.getQualifiedName()));
    }

    private List<String> getMandatoryFields(PsiClass aClass) {
        final Set<String> nonNullAnnotations = Set.of(
            "lombok.NonNull",
            "org.jetbrains.annotations.NotNull",
            "org.jspecify.annotations.NonNull",
            "javax.validation.constraints.NotNull",
            "jakarta.validation.constraints.NotNull"
        );
        final String defaultBuilderValueAnnotation = "lombok.Builder.Default";
        return Arrays.stream(aClass.getAllFields())
                .filter(field -> isMandatoryField(field, nonNullAnnotations,
                        defaultBuilderValueAnnotation))
                .map(PsiField::getName).collect(Collectors.toList());
    }

    /**
     * Determines whether a field must be explicitly set on the builder call.
     * <p>
     * A field is mandatory when it is non-static, has no {@code lombok.Builder.Default}
     * annotation, and is known to be non-null when left unset. Mandatory triggers:
     * <ol>
     * <li>primitive typed fields always carry a defined value</li>
     * <li>an explicit non-null annotation (see the {@code nonNullAnnotations} set)</li>
     * <li>JSpecify {@code NullMarked} inference: when the declaring class (or its package)
     * is null-marked, fields without any nullness annotation are implicitly non-null</li>
     * </ol>
     * {@code lombok.Builder.Default} is the only exemption: only fields carrying it
     * (and static fields) may be omitted.
     */
    private boolean isMandatoryField(PsiField field, Set<String> nonNullAnnotations,
            String defaultBuilderValueAnnotation) {
        final PsiAnnotation[] annotations = field.getAnnotations();
        final PsiModifierList modifiers = field.getModifierList();
        final boolean isStaticField =
                modifiers != null && modifiers.hasModifierProperty(PsiModifier.STATIC);
        if (isStaticField) {
            return false;
        }
        // lombok.Builder.Default is the only exemption: the field has a builder-provided default
        final boolean hasBuilderDefault = Arrays.stream(annotations).anyMatch(annotation ->
                Objects.equals(annotation.getQualifiedName(), defaultBuilderValueAnnotation));
        if (hasBuilderDefault) {
            return false;
        }
        // Primitive typed fields always carry a defined value
        if (field.getType() instanceof PsiPrimitiveType) {
            return true;
        }
        // Explicit non-null annotation (Lombok, JetBrains, validation, JSpecify NonNull)
        if (Arrays.stream(annotations).anyMatch(annotation ->
                nonNullAnnotations.contains(annotation.getQualifiedName()))) {
            return true;
        }
        // An explicitly nullable field is always optional, even in a NullMarked context
        if (Arrays.stream(annotations).anyMatch(annotation -> Objects.equals(
                annotation.getQualifiedName(), JSPECIFY_NULLABLE))) {
            return false;
        }
        // JSpecify NullMarked inference: inside a null-marked scope, unannotated
        // reference typed fields are implicitly non-null
        final PsiClass declaringClass = field.getContainingClass();
        return declaringClass != null && isNullMarkedContext(declaringClass);
    }

    /**
     * Resolves the effective JSpecify nullness marking for a class by walking the enclosing
     * class chain (innermost first). A {@code NullMarked} or {@code NullUnmarked} annotation
     * on the nearest enclosing class wins; if no class-level marking is found, the package
     * level marking declared in {@code package-info.java} decides.
     */
    private boolean isNullMarkedContext(PsiClass aClass) {
        PsiClass current = aClass;
        while (current != null) {
            final PsiAnnotation[] annotations = current.getAnnotations();
            final boolean marked = Arrays.stream(annotations).anyMatch(annotation ->
                    Objects.equals(annotation.getQualifiedName(), JSPECIFY_NULL_MARKED));
            final boolean unmarked = Arrays.stream(annotations).anyMatch(annotation ->
                    Objects.equals(annotation.getQualifiedName(), JSPECIFY_NULL_UNMARKED));
            if (marked) {
                return true;
            }
            if (unmarked) {
                return false;
            }
            current = current.getContainingClass();
        }
        return isPackageNullMarked(aClass);
    }

    /**
     * Checks whether the package of the given class carries {@code @NullMarked}
     * on its {@code package-info.java}.
     */
    private boolean isPackageNullMarked(PsiClass aClass) {
        final PsiFile containingFile = aClass.getContainingFile();
        if (containingFile instanceof PsiJavaFile) {
            final PsiPackage aPackage = JavaPsiFacade.getInstance(aClass.getProject())
                    .findPackage(((PsiJavaFile) containingFile).getPackageName());
            return aPackage != null && aPackage.getAnnotation(JSPECIFY_NULL_MARKED) != null;
        }
        return false;
    }

    @NotNull
    @Override
    public PsiElementVisitor buildVisitor(@NotNull final ProblemsHolder holder,
            boolean isOnTheFly) {
        return new JavaElementVisitor() {
            private static final String DESCRIPTION_TEMPLATE =
                    "Lombok builder is missing non nullable fields";

            @Override
            public void visitMethodCallExpression(PsiMethodCallExpression expression) {
                super.visitMethodCallExpression(expression);
                PsiMethod resolvedMethod = expression.resolveMethod();

                if (resolvedMethod != null && Objects.equals(resolvedMethod.getClass().getName(),
                        "de.plushnikov.intellij.plugin.psi.LombokLightMethodBuilder")
                        && Objects.equals(resolvedMethod.getName(), "build")) {
                    PsiClass builderClass = getContainingBuilderClass(resolvedMethod);
                    if (builderClass != null && processMissingFields(expression,
                            getMandatoryFields(builderClass)).size() > 0) {
                        holder.registerProblem(expression, DESCRIPTION_TEMPLATE,
                                ProblemHighlightType.GENERIC_ERROR, myQuickFix);
                    }
                }
            }
        };
    }

    private class LbiQuickFix implements LocalQuickFix {
        @Override
        public void applyFix(@NotNull Project project, @NotNull ProblemDescriptor descriptor) {
            PsiMethodCallExpression expression =
                    (PsiMethodCallExpression) descriptor.getPsiElement();
            PsiMethod resolvedMethod = expression.resolveMethod();

            if (resolvedMethod != null) {
                List<String> missingFields = processMissingFields(expression,
                        getMandatoryFields(getContainingBuilderClass(resolvedMethod)));

                if (!missingFields.isEmpty()) {
                    String errorText = expression.getText();

                    PsiElementFactory factory =
                            JavaPsiFacade.getInstance(project).getElementFactory();
                    PsiMethodCallExpression fixedMethodExpression =
                            (PsiMethodCallExpression) factory.createExpressionFromText(
                                    errorText.replace(".build()",
                                            "." + String.join("().", missingFields) + "().build()"),
                                    null);

                    expression.replace(fixedMethodExpression);
                }
            } else {
                LOG.error("Resolved method null when applying fix");
            }
        }

        @NotNull
        public String getFamilyName() {
            return QUICK_FIX_NAME;
        }
    }
}
