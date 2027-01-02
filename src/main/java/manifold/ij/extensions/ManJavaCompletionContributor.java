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

import com.intellij.codeInsight.completion.*;
import com.intellij.codeInsight.lookup.LookupElement;
import com.intellij.codeInsight.lookup.LookupElementBuilder;
import com.intellij.icons.AllIcons;
import com.intellij.openapi.module.ModuleUtil;
import com.intellij.openapi.module.Module;
import com.intellij.psi.*;
import com.intellij.psi.impl.light.LightRecordField;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.psi.impl.source.PsiClassReferenceType;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.psi.search.PsiShortNamesCache;
import com.intellij.util.Consumer;
import manifold.ext.params.rt.params;
import manifold.ij.core.*;
import manifold.ij.psi.ManLightClassBuilder;
import manifold.ij.psi.ManLightFieldBuilder;
import manifold.ij.psi.ManLightMethodBuilder;
import manifold.ij.psi.ManPsiElementFactory;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static manifold.ij.core.TupleNamedArgsUtil.getParamNames;

/**
 * Filters out extension methods not accessible from the call-site.
 * Also changes icons for properties.
 */
public class ManJavaCompletionContributor extends CompletionContributor
{
  @Override
  public void fillCompletionVariants( @NotNull CompletionParameters parameters, @NotNull CompletionResultSet result )
  {
    if( !ManProject.isManifoldInUse( parameters.getOriginalFile() ) )
    {
      // Manifold jars are not used in the project
      return;
    }

    // Record fields are treated as public val properties
    addRecordFields( parameters.getPosition(), result );

    // Record-style enum properties, e.g. Day.MONDAY.dayOfTheWeek
    addEnumRecordStyleProperties( parameters.getPosition(), result );

    // Record-style enum fields via `this.`, e.g. this.dayOfTheWeek inside the enum's own methods
    addEnumRecordStyleThisFields( parameters.getPosition(), result );

    // provide arg name completion for calls to methods having optional params
    addArgumentNames( parameters.getPosition(), result );

    result.runRemainingContributors( parameters, new MyConsumer( parameters, result ) );
    result.stopHere();
  }

  private void addArgumentNames( @NotNull PsiElement position, CompletionResultSet result )
  {
    if( isInTupleValue( position ) )
    {
      // don't include arg name completion when in the value expr part
      return;
    }

    PsiElement callExpr = findCallExpr( position );
    if( callExpr == null )
    {
      return;
    }

    List<PsiElement> candidates =
      callExpr instanceof PsiCallExpression
      ? makeCallExprCadidates( callExpr )
      : callExpr instanceof PsiAnonymousClass
        ? makeAnonymousClassCandidate( (PsiAnonymousClass)callExpr )
        : makeEnumConstantCandidate( (PsiEnumConstant)callExpr );
    Set<String> paramNames = new HashSet<>();
    for( PsiElement elem : candidates )
    {
      if( elem instanceof PsiMethod method )
      {
        PsiAnnotation anno = method.getAnnotation( params.class.getTypeName() );
        if( anno != null )
        {
          PsiParameterList paramList = method.getParameterList();
          if( paramList.getParametersCount() == 1 )
          {
            PsiParameter parameter = paramList.getParameter( 0 );
            PsiType paramType = parameter == null ? null : parameter.getType();
            if( paramType instanceof PsiClassType psiClassType )
            {
              PsiClass psiClass = psiClassType.resolve();
              if( psiClass != null )
              {
                PsiAnnotation annoOnClass = psiClass.getAnnotation( params.class.getTypeName() );
                if( annoOnClass != null )
                {
                  paramNames.addAll( getParamNames( psiClass, true ) );
                }
              }
            }
          }
        }
      }
    }
    for( String paramName : paramNames )
    {
      result.addElement( LookupElementBuilder.create( paramName + ":" )
        .withIcon( AllIcons.Nodes.Parameter ) );
    }
  }

  private static List<PsiElement> makeCallExprCadidates( PsiElement callExpr )
  {
    return Arrays.stream( PsiResolveHelper.getInstance( callExpr.getProject() )
                            .getReferencedMethodCandidates( (PsiCallExpression)callExpr, false ) )
      .map( c -> c.getElement() ).collect( Collectors.toList() );
  }

  private List<PsiElement> makeEnumConstantCandidate( PsiEnumConstant callExpr )
  {
    PsiExpressionList exprList = callExpr.getArgumentList();
    if( exprList != null )
    {
      JavaResolveResult[] results = PsiResolveHelper.getInstance( callExpr.getProject() ).multiResolveConstructor(
        (PsiClassType)callExpr.getType(), exprList, callExpr );
      return Arrays.stream( results ).map( r -> r.getElement() ).collect( Collectors.toList() );
    }
    return null;
  }

  private List<PsiElement> makeAnonymousClassCandidate( PsiAnonymousClass callExpr )
  {
    PsiExpressionList exprList = callExpr.getArgumentList();
    if( exprList != null )
    {
      JavaResolveResult[] results = PsiResolveHelper.getInstance( callExpr.getProject() ).multiResolveConstructor(
        callExpr.getBaseClassType(), exprList, callExpr );
      return Arrays.stream( results ).map( r -> r.getElement() ).collect( Collectors.toList() );
    }
    return null;
  }

  private boolean isInTupleValue( PsiElement position )
  {
    if( position == null )
    {
      return false;
    }
    if( position instanceof ManPsiTupleValueExpression )
    {
      return true;
    }
    PsiElement parent = position.getParent();
    if( isInTupleValue( parent ) )
    {
      if( parent instanceof ManPsiTupleValueExpression )
      {
        ManPsiTupleValueExpression itemExpr = (ManPsiTupleValueExpression)parent;
        return itemExpr.getValue() != null && itemExpr.getValue().getTextRange().contains( position.getTextRange() );
      }
      return true;
    }
    return false;
  }

  private PsiElement findCallExpr( PsiElement position )
  {
    if( position == null )
    {
      return null;
    }
    if( position instanceof PsiCall || position instanceof PsiAnonymousClass )
    {
      return position;
    }
    if( position instanceof PsiClass )
    {
      return null;
    }
    return findCallExpr( position.getParent() );
  }

  /**
   * Adds record-style enum properties to completion, e.g. typing
   * {@code Day.MONDAY.} proposes {@code dayOfTheWeek} and {@code value}.
   *
   * <p>The qualifier is resolved to the enum constant, the enum class is looked up,
   * and each record component is added as a property lookup element. Selecting the
   * element resolves via {@code ManResolveCache} to a light method that navigates
   * to the record component declaration.
   */
  private void addEnumRecordStyleProperties( @NotNull PsiElement position, CompletionResultSet result )
  {
    // Check if enum feature is enabled for this module
    Module module = ModuleUtil.findModuleForPsiElement( position );
    if( module != null )
    {
      ManModule manModule = ManProject.getModule( module );
      if( manModule != null && !manModule.isEnumEnabled() )
      {
        return;
      }
    }

    PsiElement parent = position.getParent();
    if( !(parent instanceof PsiReferenceExpression ref) )
    {
      return;
    }

    PsiExpression qualifier = ref.getQualifierExpression();
    if( qualifier == null )
    {
      return;
    }

    // resolve the qualifier to find the enum class, e.g. DayOfWeek.MONDAY -> DayOfWeek
    PsiClass enumClass = resolveEnumClass( qualifier );
    if( enumClass == null || !enumClass.isEnum() )
    {
      return;
    }

    List<PsiElement> components = ManEnumRecordStyleNavigator.getEnumRecordComponents( enumClass );
    if( components == null )
    {
      return;
    }

    for( PsiElement component : components )
    {
      PsiIdentifier nameId = ManEnumRecordStyleNavigator.findNameIdentifier( component );
      if( nameId == null )
      {
        continue;
      }

      PsiType componentType = ManEnumRecordStyleNavigator.resolveComponentType( component );
      if( componentType == null )
      {
        result.addElement( LookupElementBuilder.create( nameId.getText() )
          .withIcon( AllIcons.Nodes.PropertyRead )
          .withLookupString( nameId.getText() ) );
        continue;
      }

      // create a light method so the inserted property carries the component's type,
      // enabling further chaining like DayOfWeek.MONDAY.value.length()
      PsiMethod lightMethod =
          ManEnumRecordStyleNavigator.createNavigationMethod( component, enumClass, ref.getManager(), componentType );
      if( lightMethod != null )
      {
        // Present the accessor as a property: insert just the name without parentheses.
        // This allows both property access (Day.MONDAY.dayOfTheWeek) and method call
        // (Day.MONDAY.dayOfTheWeek()) to work, as the resolve cache handles both cases.
        String methodName = nameId.getText();
        result.addElement(
          LookupElementBuilder.create( methodName )
            .withIcon( AllIcons.Nodes.PropertyRead )
            .withLookupString( methodName )
            .withPsiElement( lightMethod ) );
      }
    }
  }

  /**
   * Adds record-style enum fields to completion when typing {@code this.} inside a
   * method of a record-style enum, e.g. {@code this.dayOfTheWeek} or {@code this.value}.
   *
   * <p>Inside the enum's own methods, the record-style parameters are accessed as fields
   * (not via accessor methods). This method detects the {@code this.} qualifier, finds the
   * containing enum class, and adds each record component as a field lookup element with
   * navigation to the actual record component declaration in the source.
   */
  private void addEnumRecordStyleThisFields( @NotNull PsiElement position, CompletionResultSet result )
  {
    // Check if enum feature is enabled for this module
    Module module = ModuleUtil.findModuleForPsiElement( position );
    if( module != null )
    {
      ManModule manModule = ManProject.getModule( module );
      if( manModule != null && !manModule.isEnumEnabled() )
      {
        return;
      }
    }

    PsiElement parent = position.getParent();
    if( !(parent instanceof PsiReferenceExpression ref) )
    {
      return;
    }

    PsiExpression qualifier = ref.getQualifierExpression();
    if( !(qualifier instanceof PsiThisExpression) )
    {
      return;
    }

    // find the containing enum class
    PsiClass enumClass = PsiTreeUtil.getParentOfType( position, PsiClass.class );
    if( enumClass == null || !enumClass.isEnum() )
    {
      return;
    }

    List<PsiElement> components = ManEnumRecordStyleNavigator.getEnumRecordComponents( enumClass );
    if( components == null )
    {
      return;
    }

    for( PsiElement component : components )
    {
      PsiIdentifier nameId = ManEnumRecordStyleNavigator.findNameIdentifier( component );
      if( nameId == null )
      {
        continue;
      }

      String fieldName = nameId.getText();
      PsiType componentType = ManEnumRecordStyleNavigator.resolveComponentType( component );

      // create a light field so the completion carries the component's type and
      // navigation lands on the actual record component declaration
      ManLightFieldBuilder lightField = ManPsiElementFactory.instance()
        .createLightField( position.getManager(), fieldName, componentType, false );
      lightField.withContainingClass( enumClass )
        .withNavigationElement( component );

      result.addElement(
        LookupElementBuilder.create( lightField )
          .withIcon( AllIcons.Nodes.Field )
          .withLookupString( fieldName ) );
    }
  }

  /**
   * Resolves an expression to a class, handling enum constant qualifiers like
   * {@code DayOfWeek.MONDAY} (resolves to {@code DayOfWeek}) as well as plain
   * class references.
   *
   * <p>Uses the same short-name lookup strategy as {@code ManEnumRecordStyleNavigator}
   * rather than relying on type inference, because the IDE cannot infer the type of
   * enum constants in record-style enums (the unexpanded source has no constructor
   * matching the constant arguments).
   */
  private static @Nullable PsiClass resolveEnumClass( @NotNull PsiExpression qualifier )
  {
    // plain class reference, e.g. DayOfWeek.
    PsiType type = qualifier.getType();
    if( type instanceof PsiClassReferenceType refType )
    {
      PsiClass resolved = refType.resolve();
      if( resolved != null )
      {
        return resolved;
      }
    }

    // enum constant reference, e.g. DayOfWeek.MONDAY.
    // walk down the qualifier chain to find the base class name, then look it up by short name
    if( qualifier instanceof PsiReferenceExpression ref )
    {
      PsiExpression innerQualifier = ref.getQualifierExpression();
      if( innerQualifier != null )
      {
        String baseName = getBaseQualifierName( innerQualifier );
        if( baseName != null )
        {
          PsiClass[] classes = PsiShortNamesCache.getInstance( qualifier.getProject() )
            .getClassesByName( baseName, qualifier.getResolveScope() );
          for( PsiClass enumClass : classes )
          {
            if( enumClass.isEnum() )
            {
              return enumClass;
            }
          }
        }
      }
    }
    return null;
  }

  /**
   * Walks down the qualifier chain of an expression to find the base class name.
   * For example, given {@code DayOfWeek.MONDAY}, returns {@code "DayOfWeek"}.
   */
  private static @Nullable String getBaseQualifierName( @NotNull PsiExpression expr )
  {
    PsiExpression current = expr;
    while( current instanceof PsiReferenceExpression ref )
    {
      PsiExpression innerQualifier = ref.getQualifierExpression();
      if( innerQualifier == null )
      {
        return ref.getReferenceName();
      }
      current = innerQualifier;
    }
    return null;
  }

  private void addRecordFields( @NotNull PsiElement position, CompletionResultSet result )
  {
    PsiElement parent = position.getParent();
    if( parent instanceof PsiReferenceExpression ref )
    {
      PsiElement qualifier = ref.getQualifier();
      PsiType type = qualifier instanceof PsiReferenceExpression refq ? refq.getType() : null;
      if( type instanceof PsiClassReferenceType refType )
      {
        PsiClass psiClass = refType.resolve();
        if( psiClass != null && psiClass.isRecord() )
        {
          for( PsiField c : psiClass.getFields() )
          {
            if( c instanceof LightRecordField )
            {
              result.addElement( LookupElementBuilder.create( c )
                .withIcon( AllIcons.Nodes.PropertyRead ) );
            }
          }
        }
      }
    }
  }

  static class MyConsumer implements Consumer<CompletionResult>
  {
    private final CompletionResultSet _result;
    private final Module _module;

    MyConsumer( CompletionParameters parameters, CompletionResultSet result )
    {
      _result = result;
      _module = findModule( parameters );
    }

    private Module findModule( CompletionParameters parameters )
    {
      PsiElement position = parameters.getPosition();
      Module module = ModuleUtil.findModuleForPsiElement( position.getParent() );
      if( module == null )
      {
        module = ModuleUtil.findModuleForPsiElement( position );
      }
      return module;
    }

    @Override
    public void consume( CompletionResult completionResult )
    {
      LookupElement lookupElement = completionResult.getLookupElement();
      if( !exclude( lookupElement ) )
      {
        _result.passResult( completionResult );
      }
    }

    private boolean exclude( LookupElement lookupElement )
    {
      if( _module == null )
      {
        return false;
      }

      PsiElement psiElem = lookupElement.getPsiElement();
      if( psiElem instanceof ManLightMethodBuilder manMethod )
      {
        ManModule module = ManProject.getModule( _module );
        if( module != null && !module.isExtEnabled() )
        {
          // module not using manifold-ext-rt
          return true;
        }

        if( manMethod.getAnnotation( params.class.getTypeName() ) != null )
        {
          // don't show generated params method, it navs to the original method
          return true;
        }

        return manMethod.getModules().stream()
          .map( ManModule::getIjModule )
          .noneMatch( methodModule -> GlobalSearchScope.moduleWithDependenciesAndLibrariesScope( _module ).isSearchInModuleContent( methodModule ) );
      }

      //todo: if property is on extension method, filter based on that
      if( psiElem instanceof ManLightFieldBuilder lightField )
      {
        // enum record-style properties are a language feature, not gated by manifold-props
        PsiClass containingClass = lightField.getContainingClass();
        if( containingClass != null && containingClass.isEnum() )
        {
          return false;
        }

        ManModule module = ManProject.getModule( _module );
        if( module != null && !module.isPropertiesEnabled() )
        {
          // module not using manifold-props
          return true;
        }
      }

      if( psiElem instanceof ManLightClassBuilder &&
        ((ManLightClassBuilder)psiElem).getName().startsWith( "$" ) )
      {
        // a "params class" inner class, should never see these in completion
        return true;
      }

      return false;
    }
  }
}
