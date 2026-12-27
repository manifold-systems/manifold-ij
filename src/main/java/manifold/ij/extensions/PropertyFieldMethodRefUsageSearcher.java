/*
 *
 *  * Copyright (c) 2022 - Manifold Systems LLC
 *  *
 *  * Licensed under the Apache License, Version 2.0 (the "License");
 *  * you may not use this file except in compliance with the License.
 *  * You may obtain a copy of the License at
 *  *
 *  *       http://www.apache.org/licenses/LICENSE-2.0
 *  *
 *  * Unless required by applicable law or agreed to in writing, software
 *  * distributed under the License is distributed on an "AS IS" BASIS,
 *  * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *  * See the License for the specific language governing permissions and
 *  * limitations under the License.
 *
 *
 */

package manifold.ij.extensions;

import com.intellij.lang.java.JavaLanguage;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Computable;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.*;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.psi.search.PsiElementProcessor;
import com.intellij.psi.search.PsiSearchHelper;
import com.intellij.psi.search.SearchScope;

import com.intellij.psi.search.searches.ReferencesSearch;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.psi.util.PsiUtil;
import com.intellij.util.Processor;
import com.intellij.util.QueryExecutor;
import manifold.ij.core.ManProject;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Extends {@link ReferencesSearch} to also find method reference expressions (e.g., {@code Person::name})
 * that target property fields. Without this, IntelliJ's find-usages on a property field would miss
 * method reference usages because {@code PsiMethodReferenceExpression} does not create a
 * {@code PsiReference} to the field — it tries to resolve as a method, fails, and the reference
 * is never associated with the field.
 */
public class PropertyFieldMethodRefUsageSearcher implements QueryExecutor<PsiReference, ReferencesSearch.SearchParameters>
{
  @Override
  public boolean execute( @NotNull ReferencesSearch.SearchParameters searchParameters,
                          @NotNull Processor<? super PsiReference> consumer )
  {
    // This query may be executed on a pooled thread without read access (e.g. when the
    // Find Usages popup lists results), so all PSI access must be wrapped in a read action.
    Project project = searchParameters.getProject();
    
    return resolveInReadAction( project, () -> {
      PsiElement element = searchParameters.getElementToSearch();
      if( !(element instanceof PsiField) )
      {
        return true;
      }

      PsiField field = (PsiField)element;
      if( !PropertyInference.isPropertyField( field ) )
      {
        return true;
      }

      PsiClass containingClass = field.getContainingClass();
      if( containingClass == null )
      {
        return true;
      }

      if( !ManProject.isManifoldInUse( project ) )
      {
        return true;
      }

      ManProject manProject = ManProject.manProjectFrom( project );
      if( manProject == null || !manProject.isPropertiesEnabledInAnyModules() )
      {
        return true;
      }

      String className = containingClass.getName();
      if( className == null )
      {
        return true;
      }

      SearchScope searchScope = searchParameters.getEffectiveSearchScope();
      GlobalSearchScope globalScope = searchScope instanceof GlobalSearchScope
        ? (GlobalSearchScope)searchScope
        : GlobalSearchScope.allScope( project );

      // Search for files that contain the class name (as a word), then check for method references
      PsiSearchHelper searchHelper = PsiSearchHelper.getInstance( project );

      final PsiClass targetClass = containingClass;
      final PsiField targetField = field;

      searchHelper.processAllFilesWithWord(
        className,
        globalScope,
        file ->
        {
          if( !(file.getLanguage() instanceof JavaLanguage) )
          {
            return true;
          }

          // Walk the PSI tree looking for method reference expressions
          PsiTreeUtil.processElements( file, elem ->
          {
            if( elem instanceof PsiMethodReferenceExpression )
            {
              checkMethodRef( (PsiMethodReferenceExpression)elem, targetClass, targetField, consumer );
            }
            return true; // continue processing
          } );

          return true;
        },
        false );

      return true;
    } );
  }

  /**
   * Checks if a method reference expression targets the given property field.
   * Must be called from within a read action.
   */
  private void checkMethodRef( PsiMethodReferenceExpression methodRef,
                                PsiClass targetClass,
                                PsiField targetField,
                                Processor<? super PsiReference> consumer )
  {
    // Extract the name after "::" from the method reference expression text
    String text = methodRef.getText();
    int idx = text.indexOf( "::" );
    if( idx < 0 )
    {
      return;
    }
    String refName = text.substring( idx + 2 ).trim();
    if( !targetField.getName().equals( refName ) )
    {
      return;
    }

    // Check if the qualifier resolves to the target class
    PsiExpression qualifier = methodRef.getQualifierExpression();
    if( qualifier == null )
    {
      return;
    }

    PsiClass qualifierClass = resolveQualifierClass( qualifier );
    if( qualifierClass == null )
    {
      return;
    }

    // Check if the qualifier class is the target class or a subclass
    if( !isInheritanceHierarchy( qualifierClass, targetClass ) )
    {
      return;
    }

    // Create a synthetic reference from the method reference to the property field
    PsiReference ref = new MethodRefToFieldReference( methodRef, targetClass, targetField.getName() );
    consumer.process( ref );
  }

  private static <T> T resolveInReadAction( Project p, Computable<T> computable )
  {
    return ApplicationManager.getApplication().isReadAccessAllowed()
           ? computable.compute()
           : DumbService.getInstance( p ).runReadActionInSmartMode( computable );
  }

  @Nullable
  private static PsiClass resolveQualifierClass( PsiExpression qualifier )
  {
    if( qualifier instanceof PsiReferenceExpression )
    {
      PsiElement resolved = ((PsiReferenceExpression)qualifier).resolve();
      if( resolved instanceof PsiClass )
      {
        return (PsiClass)resolved;
      }
    }

    PsiType qualifierType = qualifier.getType();
    if( qualifierType != null )
    {
      return PsiUtil.resolveClassInType( qualifierType );
    }

    return null;
  }

  private static boolean isInheritanceHierarchy( PsiClass candidate, PsiClass target )
  {
    PsiClass current = candidate;
    while( current != null )
    {
      if( current.equals( target ) )
      {
        return true;
      }
      current = current.getSuperClass();
    }
    return false;
  }

  /**
   * A synthetic {@link PsiReference} that represents a method reference expression's usage of a property field.
   * This allows IntelliJ's find-usages to report method references as usages of the property field.
   */
  private static class MethodRefToFieldReference implements PsiReference
  {
    private final PsiMethodReferenceExpression methodRef;
    private final PsiClass targetClass;
    private final String fieldName;

    MethodRefToFieldReference( PsiMethodReferenceExpression methodRef, PsiClass targetClass, String fieldName )
    {
      this.methodRef = methodRef;
      this.targetClass = targetClass;
      this.fieldName = fieldName;
    }

    @NotNull
    @Override
    public PsiElement getElement()
    {
      return methodRef;
    }

    @NotNull
    @Override
    public TextRange getRangeInElement()
    {
      String text = methodRef.getText();
      int idx = text.indexOf( "::" + fieldName );
      if( idx >= 0 )
      {
        return new TextRange( idx + 2, idx + 2 + fieldName.length() );
      }
      return TextRange.EMPTY_RANGE;
    }

    @Override
    public PsiElement resolve()
    {
      PsiField field = targetClass.findFieldByName( fieldName, false );
      if( field != null && PropertyInference.isPropertyField( field ) )
      {
        return field;
      }
      return null;
    }

    @NotNull
    @Override
    public String getCanonicalText()
    {
      String qName = targetClass.getQualifiedName();
      return (qName != null ? qName : targetClass.getName()) + "." + fieldName;
    }

    @Override
    public PsiElement handleElementRename( @NotNull String newElementName )
    {
      return methodRef;
    }

    @Override
    public PsiElement bindToElement( @NotNull PsiElement element )
    {
      return methodRef;
    }

    @Override
    public boolean isReferenceTo( @NotNull PsiElement element )
    {
      return element.equals( resolve() );
    }

    @Override
    public boolean isSoft()
    {
      return false;
    }
  }
}