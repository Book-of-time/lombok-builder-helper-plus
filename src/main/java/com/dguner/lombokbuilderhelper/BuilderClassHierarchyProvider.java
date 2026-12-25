package com.dguner.lombokbuilderhelper;

import com.intellij.ide.hierarchy.CallHierarchyBrowserBase;
import com.intellij.ide.hierarchy.HierarchyBrowser;
import com.intellij.ide.hierarchy.HierarchyProvider;
import com.intellij.ide.hierarchy.call.CallHierarchyBrowser;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.actionSystem.DataContext;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiMember;
import com.intellij.psi.PsiMethod;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Makes "Call Hierarchy" (Navigate | Call Hierarchy) work for classes annotated with
 * Lombok {@code @Builder}/{@code @SuperBuilder}.
 * <p>
 * The built-in Java provider anchors the hierarchy on a synthesized default constructor,
 * which it refuses to create once the class has any declared constructor - and lombok's
 * generated private constructor counts as one, so the menu stays greyed out. This provider
 * anchors on the lombok-generated builder entry method instead: its callers are exactly the
 * {@code Foo.builder()...build()} construction chains. The generated {@code build()} method
 * is deliberately never used as anchor or injected member, so the build() chain does not
 * duplicate the builder() chain; direct {@code new} call sites of declared or
 * {@code @NoArgsConstructor}-generated constructors are attached under the same root by
 * {@link BuilderCallHierarchyElementProvider}.
 */
public class BuilderClassHierarchyProvider implements HierarchyProvider {

    @Nullable
    @Override
    public PsiElement getTarget(@NotNull DataContext dataContext) {
        final PsiElement element = CommonDataKeys.PSI_ELEMENT.getData(dataContext);
        if (!(element instanceof PsiClass aClass)
                || !LombokBuilderPsiUtil.isBuilderClass(aClass)) {
            return null;
        }
        // Anchor on the lombok-generated builder entry method. Its callers are exactly the
        // construction chains; lombok maps its navigation to the class/@Builder annotation.
        return LombokBuilderPsiUtil.findBuilderEntryMethod(aClass);
    }

    @NotNull
    @Override
    public HierarchyBrowser createHierarchyBrowser(@NotNull PsiElement target) {
        return new CallHierarchyBrowser(target.getProject(), (PsiMember) target);
    }

    @Override
    public void browserActivated(@NotNull HierarchyBrowser hierarchyBrowser) {
        ((CallHierarchyBrowser) hierarchyBrowser)
                .changeView(CallHierarchyBrowserBase.getCallerType());
    }
}
