package com.dguner.lombokbuilderhelper;

import com.intellij.ide.hierarchy.HierarchyNodeDescriptor;
import com.intellij.ide.hierarchy.call.CallHierarchyNodeDescriptor;
import com.intellij.ide.hierarchy.call.CallReferenceProcessor;
import com.intellij.ide.hierarchy.call.JavaCallHierarchyData;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiReference;
import java.util.List;
import org.jetbrains.annotations.NotNull;

/**
 * Injects the constructors of a {@code @Builder}/{@code @SuperBuilder} class as
 * double-click navigable child nodes while the platform builds the caller tree for the
 * builder entry method.
 * <p>
 * The platform hard-codes {@code navigateToReference=true} for members contributed through
 * {@link com.intellij.ide.hierarchy.call.CallHierarchyElementProvider} but never adds
 * references to them, so double-clicking those nodes does nothing. Nodes added here use
 * {@code navigateToReference=false}: double-click then delegates to the element's own
 * {@code navigate()}, which lands on a hand-written constructor's source location or, for
 * lombok-synthesized constructors (e.g. from {@code @NoArgsConstructor}), on the annotation
 * that generated them.
 * <p>
 * This processor runs first and always returns {@code true}, so the built-in Java reference
 * processing is never intercepted. When the builder entry method has no references at all
 * this processor never fires; the fallback nodes created by
 * {@link BuilderCallHierarchyElementProvider} keep the tree populated (though those are not
 * double-click navigable).
 */
public class BuilderCallReferenceProcessor implements CallReferenceProcessor {

    @Override
    public boolean process(@NotNull PsiReference reference, @NotNull JavaCallHierarchyData data) {
        final PsiMethod methodToFind = data.getMethodToFind();
        if (methodToFind == null || methodToFind.isConstructor()
                || !LombokBuilderPsiUtil.isLombokLight(methodToFind)) {
            return true; // never intercept the built-in reference processing
        }
        final PsiClass containingClass = methodToFind.getContainingClass();
        if (containingClass == null || !LombokBuilderPsiUtil.isBuilderClass(containingClass)) {
            return true;
        }
        // structural check that the searched method really is the builder entry
        // (static, zero-arg, matching the resolved builderMethodName)
        final PsiMethod builderEntry = LombokBuilderPsiUtil.findBuilderEntryMethod(containingClass);
        if (builderEntry == null || !builderEntry.getName().equals(methodToFind.getName())) {
            return true;
        }
        // pre-populate the result map with navigable constructor nodes; the platform's own
        // contribution via CallHierarchyElementProvider is idempotent (computeIfAbsent),
        // so these take precedence when any reference was processed
        final List<PsiMethod> constructors =
                LombokBuilderPsiUtil.collectInjectableConstructors(containingClass);
        for (PsiMethod constructor : constructors) {
            data.getResultMap().computeIfAbsent(constructor, member ->
                    new CallHierarchyNodeDescriptor(data.getProject(),
                            (HierarchyNodeDescriptor) data.getNodeDescriptor(),
                            member, false, false));
        }
        return true;
    }
}
