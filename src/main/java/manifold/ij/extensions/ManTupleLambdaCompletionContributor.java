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

import java.util.Collections;

import com.intellij.codeInsight.completion.CompletionContributor;
import com.intellij.codeInsight.completion.CompletionParameters;
import com.intellij.codeInsight.completion.CompletionResultSet;
import com.intellij.codeInsight.lookup.LookupElementBuilder;
import com.intellij.icons.AllIcons;
import com.intellij.psi.*;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.psi.util.PsiUtil;
import manifold.ij.core.ManPsiTupleValueExpression;
import manifold.ij.core.ManProject;
import manifold.ij.util.ManTupleLambdaUtil;
import org.jetbrains.annotations.NotNull;

/**
 * Provides content assistance for lambda parameters used as named arguments within a tuple expression, e.g.:
 * <pre>{@code new Foo(fooFunction: s -> s.length() * 2);}</pre>
 * where {@code Foo} declares {@code public Foo(Function<String, Integer> fooFunction, boolean bar = false)}.
 *
 * <p>The standard IDE completion cannot type the lambda parameter {@code s} in this case because the lambda is
 * wrapped in a {@link ManPsiTupleValueExpression} and the resolver does not know how to map the tuple back to the
 * {@code Function<String, Integer>} parameter of the target constructor/method. As a result the lambda parameter
 * has no inferred type and completion offers nothing.
 *
 * <p>This contributor resolves the functional interface type from the target method/constructor, substitutes the
 * type arguments (e.g. {@code String}, {@code Integer}), and offers the members of the lambda parameter's concrete
 * type (e.g. {@code String}) as completion variants.
 */
public class ManTupleLambdaCompletionContributor extends CompletionContributor
{
  @Override
  public void fillCompletionVariants( @NotNull CompletionParameters parameters, @NotNull CompletionResultSet result )
  {
    handleTupleLambdaCompletion( parameters, result );
  }

  private void handleTupleLambdaCompletion( @NotNull CompletionParameters parameters,
                                            @NotNull CompletionResultSet result )
  {
    if( !ManProject.isManifoldInUse( parameters.getOriginalFile() ) )
    {
      return;
    }

    PsiElement position = parameters.getPosition();

    PsiLambdaExpression lambda = PsiTreeUtil.getParentOfType( position, PsiLambdaExpression.class );
    if( lambda == null )
    {
      return;
    }

    ManPsiTupleValueExpression tupleValue = PsiTreeUtil.getParentOfType( lambda, ManPsiTupleValueExpression.class );
    if( tupleValue == null || tupleValue.getLabel() == null )
    {
      // not a named tuple value
      return;
    }

    // Resolve the functional interface type for this lambda from the tuple's target method/constructor
    PsiType functionalInterfaceType = ManTupleLambdaUtil.resolveFunctionalInterfaceType( tupleValue );
    if( functionalInterfaceType == null )
    {
      return;
    }

    // Determine the concrete type of the lambda parameter at the caret's position (e.g. String for the first
    // parameter of Function<String, Integer>, Integer for the second parameter of BiFunction<String, Integer, Boolean>)
    int paramIndex = getLambdaParamIndexAtCaret( lambda, position );
    if( paramIndex < 0 )
    {
      return;
    }
    PsiType lambdaParamType = ManTupleLambdaUtil.resolveLambdaParameterType( functionalInterfaceType, paramIndex );
    if( lambdaParamType == null )
    {
      return;
    }

    PsiClass paramClass = PsiUtil.resolveClassInType( lambdaParamType );
    if( paramClass == null )
    {
      return;
    }

    // Offer the members of the lambda parameter type as completion variants.
    // Note: elements are added to the original result set -- the platform already applies the correct prefix
    // matcher for the completion position, so the variants are filtered and sorted by what the user has typed.
    // Do NOT compute a custom prefix here: walking up from the caret leaf can land on a different reference
    // expression than the one being completed, producing a prefix that filters out all variants.
    //
    // IMPORTANT: do not call result.stopHere() -- ManJavaCompletionContributor (registered with the same
    // order="first") runs first and calls stopHere() after running the remaining contributors, so any
    // elements added after that point would be discarded.
    addMemberVariants( paramClass, result );
  }

  /**
   * Returns the index of the lambda parameter that the caret is positioned on, or -1 if the caret is not on a
   * reference to one of the lambda's parameters. The caret qualifies when it is on the parameter reference itself
   * (`s`) or on a member access chain rooted at it (`s.`, `s.len`, `s.length`). Resolution is used rather than name
   * matching so that shadowing declarations (a field or local variable with the same name as the lambda parameter)
   * are not mistaken for the parameter.
   */
  private static int getLambdaParamIndexAtCaret( @NotNull PsiLambdaExpression lambda, @NotNull PsiElement position )
  {
    PsiParameter[] params = lambda.getParameterList().getParameters();
    if( params.length == 0 )
    {
      return -1;
    }

    java.util.Set<PsiParameter> paramSet = new java.util.HashSet<>();
    Collections.addAll(paramSet, params);

    // walk up from the caret to find a reference expression that resolves to one of the lambda parameters, either
    // directly (`s`) or as the qualifier of a member access (`s.`, `s.len`, `s.length`).
    PsiElement csr = position;
    while( csr != null && csr != lambda )
    {
      if( csr instanceof PsiReferenceExpression ref )
      {
        int index = referencesLambdaParamIndex( ref, paramSet, params );
        if( index >= 0 )
        {
          return index;
        }
      }
      csr = csr.getParent();
    }
    return -1;
  }

  /**
   * Returns the index of the lambda parameter that the given reference expression resolves to (directly or through
   * its qualifier chain, e.g. the qualifier of {@code s.length} is {@code s}), or -1 if it does not resolve to one
   * of the given lambda parameters.
   */
  private static int referencesLambdaParamIndex( PsiReferenceExpression ref, java.util.Set<PsiParameter> params,
                                                 PsiParameter[] paramArray )
  {
    PsiReferenceExpression expr = ref;
    while( expr != null )
    {
      PsiElement resolved = expr.resolve();
      if( resolved instanceof PsiParameter resolvedParam && params.contains( resolvedParam ) )
      {
        for( int i = 0; i < paramArray.length; i++ )
        {
          if( paramArray[i] == resolvedParam )
          {
            return i;
          }
        }
      }
      expr = expr.getQualifier() instanceof PsiReferenceExpression qualRef ? qualRef : null;
    }
    return -1;
  }

  /**
   * Adds completion variants for the members (methods and fields) of the given class, formatted like built-in
   * completion: each variant carries its declaration signature as grayed-out type presentation text and a
   * method/field icon, and methods are added before fields so they appear first in the list.
   */
  private static void addMemberVariants( @NotNull PsiClass paramClass, @NotNull CompletionResultSet result )
  {
    for( PsiMethod method : paramClass.getMethods() )
    {
      // skip constructors and private members
      if( method.isConstructor() || method.hasModifierProperty( PsiModifier.PRIVATE ) )
      {
        continue;
      }
      result.addElement(
        LookupElementBuilder.create( method )
          .withLookupString( method.getName() )
          .withTypeText( getMethodSignature( method ), true )
          .withIcon( AllIcons.Nodes.Method ) );
    }

    for( PsiField field : paramClass.getFields() )
    {
      if( field.hasModifierProperty( PsiModifier.PRIVATE ) )
      {
        continue;
      }
      result.addElement(
        LookupElementBuilder.create( field )
          .withLookupString( field.getName() )
          .withTypeText( field.getType().getPresentableText(), true )
          .withIcon( AllIcons.Nodes.Field ) );
    }
  }

  /**
   * Returns a compact signature string for the given method, e.g. {@code int length()} or {@code void println(String)},
   * used as the grayed-out type presentation text in the completion popup.
   */
  @NotNull
  private static String getMethodSignature( @NotNull PsiMethod method )
  {
    StringBuilder sb = new StringBuilder();
    sb.append( method.getReturnType().getPresentableText() ).append( ' ' ).append( method.getName() ).append( '(' );
    PsiParameter[] params = method.getParameterList().getParameters();
    for( int i = 0; i < params.length; i++ )
    {
      if( i > 0 )
      {
        sb.append( ", " );
      }
      sb.append( params[i].getType().getPresentableText() );
    }
    sb.append( ')' );
    return sb.toString();
  }
}