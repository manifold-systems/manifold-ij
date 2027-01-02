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

package manifold.ij.util;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiClassType;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiExpression;
import com.intellij.psi.PsiExpressionList;
import com.intellij.psi.PsiJavaCodeReferenceElement;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiModifier;
import com.intellij.psi.PsiNewExpression;
import com.intellij.psi.PsiParameter;
import com.intellij.psi.PsiMethodCallExpression;
import com.intellij.psi.PsiSubstitutor;
import com.intellij.psi.PsiType;
import com.intellij.psi.PsiTypeParameter;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.psi.util.PsiUtil;
import manifold.ij.core.ManPsiTupleExpression;
import manifold.ij.core.ManPsiTupleValueExpression;
import manifold.ij.psi.ManExtensionMethodBuilder;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Shared resolution logic for lambda expressions used as named arguments within a Manifold tuple expression, e.g.:
 * <pre>{@code new Foo(fooFunction: s -> s.length());}</pre>
 * where {@code Foo} declares {@code public Foo(Function<String, Integer> fooFunction, boolean bar = false)}.
 *
 * <p>The standard Java resolver cannot type the lambda parameter {@code s} in this case because the lambda is
 * wrapped in a {@link ManPsiTupleValueExpression} and the resolver does not know how to map the tuple back to the
 * {@code Function<String, Integer>} parameter of the target constructor/method. This utility resolves the
 * functional interface type from the target method/constructor (matching the tuple label against the target
 * parameter name), substitutes the type arguments (e.g. {@code String}, {@code Integer}), and determines the
 * concrete type of the lambda parameter.
 */
public class ManTupleLambdaUtil
{
  /**
   * Pattern for matching Manifold-generated params class names such as {@code $mymethodname__param1_param2}.
   */
  private static final Pattern PARAMS_CLASS_PATTERN =
    Pattern.compile( "\\$([a-zA-Z_$][a-zA-Z_$0-9]*)_(_[a-zA-Z_$][a-zA-Z_$0-9]*)" );

  private ManTupleLambdaUtil()
  {
  }

  /**
   * Returns true if the given class is a Manifold-generated params class, identified by its {@code $...__...}
   * name pattern.
   */
  public static boolean isParamsClass( @Nullable PsiClass psiClass )
  {
    return psiClass != null && isParamsClass(psiClass.getName());
  }

  /**
   * Returns true if the given class name is a Manifold-generated params class name,
   * identified by its {@code $...__...} name pattern.
   */
  public static boolean isParamsClass( @Nullable String className )
  {
    return className != null && PARAMS_CLASS_PATTERN.matcher( className ).find();
  }


  /**
   * If the given method is a Manifold-generated params class constructor/method (e.g. {@code $constructor__fooFunction}),
   * resolves and returns the original user-defined method/constructor it was generated from. Otherwise returns the
   * method unchanged.
   *
   * <p>Manifold generates a params class (named via {@code $<methodName>_<paramNames>}) whose constructor mirrors the
   * original method's parameters. A tuple expression's type may resolve to this generated params class, so the
   * functional interface type needed to infer lambda parameter types must be obtained from the original method.
   */
  @Nullable
  public static PsiMethod resolveOriginalMethod( @Nullable PsiMethod method )
  {
    if( method == null )
    {
      return null;
    }

    // Manifold extension methods (telescoping/forwarding methods) carry a reference to their target method
    if( method instanceof ManExtensionMethodBuilder extMethod )
    {
      return extMethod.getTargetMethod();
      //return target != null ? target : method;
    }

    PsiClass containingClass = method.getContainingClass();
    if( !isParamsClass( containingClass ) )
    {
      return method;
    }

    // The params class is planted with the original method as its navigation element
    PsiElement navElem = containingClass.getNavigationElement();
    if( navElem instanceof PsiMethod navMethod )
    {
      return navMethod;
    }

    // Fall back to matching the original constructor by parameter count
    if( method.isConstructor() )
    {
      PsiClass outerClass = containingClass.getContainingClass();
      if( outerClass != null )
      {
        int argCount = method.getParameterList().getParameters().length;
        for( PsiMethod ctor : outerClass.getConstructors() )
        {
          if( ctor.getParameterList().getParameters().length == argCount )
          {
            return ctor;
          }
        }
      }
    }

    return method;
  }

  /**
   * Resolves the target method/constructor that the given tuple expression is an argument of, unwrapping
   * Manifold-generated params classes to the original user-defined method/constructor.
   *
   * <p>When the tuple is an argument of a {@code new} expression, constructor selection prefers a constructor
   * that declares a parameter whose name matches the tuple's label (named argument, e.g. {@code fooFunction: ...}),
   * falling back to argument-count matching. Label matching is needed because a tuple is a single argument even
   * when the target constructor declares multiple parameters (e.g. optional params), so argument-count matching
   * alone would reject the correct constructor.
   *
   * @param tupleExpr the tuple expression, whose parent must be the argument list of a method call or new expression
   * @return the target method/constructor, or {@code null} if it cannot be resolved
   */
  @Nullable
  public static PsiMethod resolveTargetMethod( @NotNull ManPsiTupleExpression tupleExpr )
  {
    // Find the call expression (method call or new expression) that contains the tuple
    PsiElement argList = tupleExpr.getParent();
    if( !(argList instanceof PsiExpressionList argListExpr) )
    {
      return null;
    }

    PsiElement parent = argList.getParent();
    PsiMethod targetMethod = null;

    if( parent instanceof PsiMethodCallExpression methodCallExpr )
    {
      targetMethod = methodCallExpr.resolveMethod();
    }
    else if( parent instanceof PsiNewExpression newExpr )
    {
      PsiJavaCodeReferenceElement classRef = newExpr.getClassOrAnonymousClassReference();
      if( classRef != null )
      {
        PsiElement resolvedClass = classRef.resolve();
        if( resolvedClass instanceof PsiClass psiClass )
        {
          targetMethod = findConstructor( psiClass, tupleExpr, argListExpr.getExpressions().length );
        }
      }
    }

    // If the target is a Manifold-generated params class constructor, resolve to the original method
    return resolveOriginalMethod( targetMethod );
  }

  /**
   * Finds the constructor of the given class that the tuple expression targets. Prefers a constructor that declares
   * a parameter whose name matches the tuple's label (named argument); falls back to a constructor whose parameter
   * count matches the argument count.
   *
   * @param psiClass the class whose constructors are searched
   * @param tupleExpr the tuple expression being passed as an argument
   * @param argCount the number of arguments in the enclosing argument list
   * @return the matching constructor, or {@code null} if none matches
   */
  @Nullable
  private static PsiMethod findConstructor( @NotNull PsiClass psiClass, @NotNull ManPsiTupleExpression tupleExpr, int argCount )
  {
    // Prefer a constructor with a parameter whose name matches the tuple's label (named argument). This handles
    // optional params, where the tuple is a single argument but the constructor declares multiple parameters.
    String label = getTupleLabel( tupleExpr );
    if( label != null )
    {
      for( PsiMethod constructor : psiClass.getConstructors() )
      {
        if( findParamTypeByName( constructor, label ) != null )
        {
          return constructor;
        }
      }
    }

    // Fall back to matching the argument count
    for( PsiMethod constructor : psiClass.getConstructors() )
    {
      if( constructor.getParameterList().getParameters().length == argCount )
      {
        return constructor;
      }
    }

    return null;
  }

  /**
   * Returns the label text of the first labeled tuple value in the given tuple expression, or {@code null} if the
   * tuple has no labeled values.
   */
  @Nullable
  private static String getTupleLabel( @NotNull ManPsiTupleExpression tupleExpr )
  {
    List<PsiExpression> valueExprs = tupleExpr.getValueExpressions();
    if( valueExprs == null )
    {
      return null;
    }
    for( PsiExpression valueExpr : valueExprs )
    {
      if( valueExpr instanceof ManPsiTupleValueExpression tupleValue && tupleValue.getLabel() != null )
      {
        return tupleValue.getLabel().getText();
      }
    }
    return null;
  }

  /**
   * Resolves the functional interface type (e.g. {@code Function<String, Integer>}) that the given lambda is being
   * assigned to, by looking at the target method/constructor parameter whose name matches the tuple value's label
   * (named argument, e.g. {@code fooFunction: s -> ...}).
   *
   * <p>Label matching is used rather than positional matching because it is robust for optional params, where the
   * tuple is a single argument but the target method/constructor declares multiple parameters (some with defaults),
   * so positional matching would not line up and could silently return the wrong type. There is deliberately no
   * positional fallback -- using a wrong type is worse than returning {@code null}.
   *
   * @param tupleValue the named tuple value expression whose value is the lambda
   * @return the parameter type (expected to be a functional interface), or {@code null} if it cannot be resolved
   */
  @Nullable
  public static PsiType resolveFunctionalInterfaceType( @NotNull ManPsiTupleValueExpression tupleValue )
  {
    ManPsiTupleExpression tupleExpr = PsiTreeUtil.getParentOfType( tupleValue, ManPsiTupleExpression.class );
    if( tupleExpr == null )
    {
      return null;
    }

    PsiMethod targetMethod = resolveTargetMethod( tupleExpr );
    if( targetMethod == null )
    {
      return null;
    }

    String label = tupleValue.getLabel() == null ? null : tupleValue.getLabel().getText();
    if( label == null )
    {
      return null;
    }

    PsiType paramType = findParamTypeByName( targetMethod, label );

    // The parameter type should be a functional interface (e.g., Function<String, Integer>)
    if( PsiUtil.resolveClassInType( paramType ) == null )
    {
      return null;
    }

    return paramType;
  }

  /**
   * Finds the type of the parameter whose name matches the given tuple label (named argument).
   *
   * @param targetMethod the resolved target method/constructor
   * @param paramName    the tuple label / parameter name to match
   * @return the parameter type, or {@code null} if not found
   */
  @Nullable
  public static PsiType findParamTypeByName( @NotNull PsiMethod targetMethod, @NotNull String paramName )
  {
    for( PsiParameter param : targetMethod.getParameterList().getParameters() )
    {
      if( paramName.equals( param.getName() ) )
      {
        return param.getType();
      }
    }
    return null;
  }

  /**
   * Resolves the concrete type of the lambda parameter at the given index from the functional interface type
   * (e.g. {@code Integer} for the second parameter of {@code BiFunction<String, Integer, Boolean>}) by finding
   * the functional interface's abstract method and substituting the type arguments.
   *
   * <p>The lambda's parameters map positionally to the abstract method's parameters, so {@code paramIndex} is an
   * index into the abstract method's parameter list -- not into the functional interface's type arguments. For
   * example, in {@code BiFunction<String, Integer, Boolean> apply(T t, U u)}, the lambda's second parameter is
   * {@code U}, which is the second type argument but the second method parameter; an interface whose abstract
   * method declares its parameters in a different order than its type arguments would break a naive
   * type-argument-index lookup.
   *
   * @param functionalInterfaceType the functional interface type, e.g. from {@link #resolveFunctionalInterfaceType}
   * @param paramIndex              the index of the lambda parameter within the abstract method's parameter list
   * @return the concrete type of the lambda parameter, or {@code null} if it cannot be resolved
   */
  @Nullable
  public static PsiType resolveLambdaParameterType( @Nullable PsiType functionalInterfaceType, int paramIndex )
  {
    PsiClass functionalInterface = PsiUtil.resolveClassInType( functionalInterfaceType );
    if( functionalInterface == null )
    {
      return null;
    }

    // Find the functional interface's abstract method (e.g., apply, accept, call).
    PsiMethod abstractMethod = null;
    for( PsiMethod method : functionalInterface.getMethods() )
    {
      if( method.hasModifierProperty( PsiModifier.ABSTRACT ) )
      {
        abstractMethod = method;
        break;
      }
    }

    PsiParameter[] abstractParams = abstractMethod == null ? new PsiParameter[0] : abstractMethod.getParameterList().getParameters();
    if( abstractParams.length == 0 || paramIndex < 0 || paramIndex >= abstractParams.length )
    {
      return null;
    }

    PsiType lambdaParamType = abstractParams[paramIndex].getType();

    // If the functional interface type is parameterized (e.g., Function<String, Integer>), substitute the type
    // variables (T, R) with the actual type arguments (String, Integer) so the lambda parameter type resolves to
    // String rather than T.
    if( functionalInterfaceType instanceof PsiClassType classType && classType.resolve() == functionalInterface )
    {
      PsiType[] typeArgs = classType.getParameters();
      PsiTypeParameter[] typeParams = functionalInterface.getTypeParameters();
      if( typeArgs.length > 0 && typeParams.length > 0 )
      {
        Map<PsiTypeParameter, PsiType> typeParamMap = new HashMap<>();
        for( int i = 0; i < typeParams.length && i < typeArgs.length; i++ )
        {
          typeParamMap.put( typeParams[i], typeArgs[i] );
        }
        PsiSubstitutor substitutor = PsiSubstitutor.EMPTY.putAll( typeParamMap );
        lambdaParamType = substitutor.substitute( lambdaParamType );
      }
    }

    return lambdaParamType;
  }
}