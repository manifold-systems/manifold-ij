package manifold.ij.extensions.highlightInfoFilter;

import com.intellij.codeInsight.daemon.impl.HighlightInfo;
import com.intellij.psi.PsiAnnotation;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiExpression;
import com.intellij.psi.PsiLambdaExpression;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiMethodCallExpression;
import com.intellij.psi.PsiMethodReferenceExpression;
import com.intellij.psi.PsiParameter;
import com.intellij.psi.PsiReferenceExpression;
import com.intellij.psi.PsiType;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.psi.util.PsiUtil;
import com.intellij.psi.util.TypeConversionUtil;
import com.intellij.refactoring.util.RefactoringUtil;
import manifold.ij.core.ManPsiTupleExpression;
import manifold.ij.core.ManPsiTupleValueExpression;
import manifold.ij.extensions.ParamsMaker;
import manifold.ij.psi.ManExtensionMethodBuilder;
import manifold.ij.util.ManTupleLambdaUtil;
import org.jetbrains.annotations.Nullable;

/**
 * Filters false errors reported by the standard Java highlighter for Manifold named parameters (tuple expressions),
 * e.g.:
 * <pre>{@code new Foo(fooFunction: s -> s.length());}</pre>
 * <pre>{@code new Foo(fooFunction: String::length);}</pre>
 *
 * <p>The standard Java parser and resolver do not understand Manifold's named argument syntax within tuple
 * expressions, so they report spurious errors such as:
 * <ul>
 *   <li>errors mentioning Manifold-generated params classes (e.g. {@code $mymethod__param1_param2}) -- argument
 *       checking is done against the original user-defined method, not the generated one</li>
 *   <li>"Method reference expression is not expected here" / "Unexpected lambda expression" -- parser artifacts on
 *       lambda and method reference values</li>
 *   <li>"Cannot resolve method 'length()'" for calls inside a lambda body, because the lambda parameter has no
 *       inferred type in this context</li>
 *   <li>"@method does not override or implement a method from a supertype" on {@code @Override} for optional
 *       params methods that have a telescoping overload which does override</li>
 * </ul>
 *
 * <p>Parser artifacts are always suppressed when they occur on a labeled tuple value. "Cannot resolve method"
 * errors are suppressed only when the underlying code actually resolves: the method reference must resolve, or the
 * method call inside the lambda body must resolve after inferring the lambda parameter types from the target
 * functional interface (see {@link ManTupleLambdaUtil#resolveFunctionalInterfaceType} and
 * {@link ManTupleLambdaUtil#resolveLambdaParameterType}). Genuine errors, such as calling a method that does not
 * exist on the lambda parameter's type, are preserved.
 */
public class NamedParamsFilter {

  private NamedParamsFilter()
  {
  }

  /**
   * returns true if the given highlight info is a false error caused by Manifold's named parameter support
   * and should be suppressed.
   *
   * @param hi        the highlight info to filter
   * @param elem      the element at the highlight start offset
   * @param firstElem the first element at the highlight start offset
   * @return true if the error should be suppressed, false otherwise
   */
  public static boolean filter( HighlightInfo hi, PsiElement elem, PsiElement firstElem )
  {
    String description = hi.getDescription();
    if( description == null )
    {
      return false;
    }

    return filterParamsClassErrors( description, elem ) ||
           filterOverrideOnOptionalParamsMethod( elem ) ||
           filterNamedArgumentMethodRefOrLambdaError( description, firstElem );
  }

  //##
  //## errors concerning Manifold-generated params classes (e.g. $mymethodname__param1_param2)
  //##

  /**
   * Suppresses errors mentioning Manifold-generated params classes or lambda parameters within a tuple expression.
   * Argument checking is done against the original user-defined method, not the generated params class, so errors
   * naming the generated class are false positives.
   */
  private static boolean filterParamsClassErrors( String description, PsiElement elem )
  {
    if( !containedInTupleExpr( elem ) )
    {
      return false;
    }

    if( description.contains( "<lambda parameter>" ) )
    {
      // bogus error wrt lambda arg to optional params method
      return true;
    }

    // pattern for matching manifold-params generated params class names such as $mymethodname__param1_param2
    return ManTupleLambdaUtil.isParamsClass( description );
  }

  /**
   * Returns true if the given element is contained within a Manifold tuple expression.
   */
  private static boolean containedInTupleExpr( PsiElement elem )
  {
    return PsiTreeUtil.getParentOfType( elem, ManPsiTupleExpression.class ) != null;
  }

  //##
  //## @Override on optional params methods
  //##

  /**
   * Allows {@code @Override} on an optional params method if it has at least one telescoping overload that
   * overrides a super method -- the standard resolver only sees the generated params method, which does not
   * override anything.
   */
  private static boolean filterOverrideOnOptionalParamsMethod( PsiElement elem )
  {
    if( !( elem instanceof PsiAnnotation ) ||
      !Override.class.getTypeName().equals( ((PsiAnnotation)elem).getQualifiedName() ) )
    {
      return false;
    }

    PsiMethod enclosingMethod = RefactoringUtil.getEnclosingMethod( elem );
    if( enclosingMethod == null || !ParamsMaker.hasOptionalParams( enclosingMethod ) )
    {
      return false;
    }

    PsiClass psiClass = enclosingMethod.getContainingClass();
    if( psiClass == null )
    {
      return false;
    }

    // opt params method has at least one telescoping overload that overrides a super method
    return psiClass.getMethods().stream()
      .anyMatch( m -> m instanceof ManExtensionMethodBuilder manMeth &&
        manMeth.getTargetMethod().equals( enclosingMethod ) &&
        !manMeth.findSuperMethods().isEmpty() );
  }

  //##
  //## lambdas and method references as named tuple arguments
  //##

  /**
   * Suppresses false errors reported by the standard Java highlighter when a method reference or lambda expression
   * is used as a named argument in a tuple expression (e.g., {@code new Foo(fooFunction: String::length)} or
   * {@code new Foo(fooFunction: s -> s.length())}).
   *
   * <p>Parser artifacts ("Method reference expression is not expected here", "Unexpected lambda expression") are
   * always suppressed on a labeled tuple value. "Cannot resolve method" errors are suppressed only when the
   * underlying code actually resolves (see {@link #resolveMethodCallInLambda}).
   */
  private static boolean filterNamedArgumentMethodRefOrLambdaError( String description, PsiElement firstElem )
  {
    // Check for the specific error messages related to method references and lambdas in named arguments
    boolean isMethodRefError = description.contains( "Method reference expression is not expected here" ) ||
      description.contains( "方法引用表达式不应出现在这里" );
    boolean isUnexpectedLambdaError = description.contains( "Unexpected lambda expression" ) ||
      description.contains( "意外的 lambda 表达式" );
    boolean isCannotResolveMethodError = description.startsWith( "Cannot resolve method" ) ||
      description.startsWith( "无法解析方法" );

    if( !isMethodRefError && !isUnexpectedLambdaError && !isCannotResolveMethodError )
    {
      return false;
    }

    // Check if we're inside a tuple expression with a named argument
    // The structure is: ManPsiTupleExpression -> ManPsiTupleValueExpression -> value (which could be a method ref or lambda)
    ManPsiTupleExpression tupleExpr = PsiTreeUtil.getParentOfType( firstElem, ManPsiTupleExpression.class );
    if( tupleExpr == null )
    {
      return false;
    }

    // Check the tuple expression's children for a labeled tuple value with a method ref or lambda
    for( PsiElement child : tupleExpr.getChildren() )
    {
      if( child instanceof ManPsiTupleValueExpression tupleValue && tupleValue.getLabel() != null )
      {
        PsiExpression value = tupleValue.getValue();
        if( value instanceof PsiMethodReferenceExpression methodRef )
        {
          // For "Cannot resolve method" errors, verify the method reference actually resolves
          return !isCannotResolveMethodError || methodRef.resolve() != null;
        }
        if( value instanceof PsiLambdaExpression lambda )
        {
          if( !isCannotResolveMethodError )
          {
            // Parser artifacts like "Unexpected lambda expression" are always suppressed
            return true;
          }
          // For "Cannot resolve method" errors, check if the method call inside the lambda body
          // actually resolves. If it does, the error is a parser artifact from the named argument
          // syntax. If it doesn't, it's a real error that should remain.
          // We need to infer the lambda parameter types from the context to resolve the method call.
          PsiMethodCallExpression methodCall = PsiTreeUtil.getParentOfType( firstElem, PsiMethodCallExpression.class );
          if( methodCall == null )
          {
            return false;
          }
          // Try to resolve the method call by inferring lambda parameter types
          return resolveMethodCallInLambda( methodCall, lambda, tupleValue ) != null;
        }
      }
    }
    return false;
  }

  /**
   * Attempts to resolve a method call inside a lambda body by inferring the lambda parameter types
   * from the functional interface context.
   *
   * @param methodCall the method call expression to resolve
   * @param lambda     the lambda expression containing the method call
   * @param tupleValue the named tuple value expression whose value is the lambda
   * @return the resolved method, or null if the method call cannot be resolved
   */
  @Nullable
  private static PsiMethod resolveMethodCallInLambda( PsiMethodCallExpression methodCall, PsiLambdaExpression lambda,
    ManPsiTupleValueExpression tupleValue )
  {
    // First, try the standard resolution
    PsiMethod resolved = methodCall.resolveMethod();
    if( resolved != null )
    {
      return resolved;
    }

    // Resolve the functional interface type (e.g. Function<String, Integer>) from the tuple's target
    // method/constructor, matching the tuple label against the target parameter name. This handles
    // Manifold-generated params classes (e.g. `$constructor__fooFunction`), whose constructor has no
    // abstract method, by unwrapping to the original user-defined method/constructor.
    PsiType functionalInterfaceType = ManTupleLambdaUtil.resolveFunctionalInterfaceType( tupleValue );
    if( functionalInterfaceType == null )
    {
      return null;
    }

    // Infer the concrete type of the lambda parameter that the method call is invoked on (e.g. String for the
    // first parameter of Function<String, Integer>, Integer for the second parameter of
    // BiFunction<String, Integer, Boolean>), substituting type arguments
    int paramIndex = getLambdaParamIndexForMethodCall( lambda, methodCall );
    if( paramIndex < 0 )
    {
      return null;
    }
    PsiType lambdaParamType = ManTupleLambdaUtil.resolveLambdaParameterType( functionalInterfaceType, paramIndex );
    if( lambdaParamType == null )
    {
      return null;
    }

    // Resolve the class of the lambda parameter type (e.g., String)
    PsiClass paramClass = PsiUtil.resolveClassInType( lambdaParamType );
    if( paramClass == null )
    {
      return null;
    }

    return findMatchingMethod( paramClass, methodCall );
  }

  /**
   * Finds a method on the given class whose name and parameter types match the given method call.
   *
   * @return the matching method, or null if no method matches
   */
  @Nullable
  private static PsiMethod findMatchingMethod( PsiClass paramClass, PsiMethodCallExpression methodCall )
  {
    String methodName = methodCall.getMethodExpression().getReferenceName();
    if( methodName == null )
    {
      return null;
    }

    PsiExpression[] expressions = methodCall.getArgumentList().getExpressions();

    for( PsiMethod method : paramClass.findMethodsByName( methodName, true ) )
    {
      PsiParameter[] methodParams = method.getParameterList().getParameters();

      // Check parameter count
      if( methodParams.length != expressions.length )
      {
        continue;
      }

      // Check parameter types
      boolean matches = true;
      for( int i = 0; i < methodParams.length; i++ )
      {
        PsiType argType = expressions[i].getType();
        if( argType == null || !TypeConversionUtil.isAssignable( methodParams[i].getType(), argType ) )
        {
          matches = false;
          break;
        }
      }

      if( matches )
      {
        return method;
      }
    }

    return null;
  }

  /**
   * Returns the index of the lambda parameter that the given method call is invoked on, or -1 if the call's
   * qualifier does not resolve to one of the lambda's parameters. For example, in {@code (t, s) -> s.length() * 2}
   * the call {@code s.length()} is invoked on the lambda's second parameter, so the index is 1.
   */
  private static int getLambdaParamIndexForMethodCall( PsiLambdaExpression lambda, PsiMethodCallExpression methodCall )
  {
    PsiParameter[] params = lambda.getParameterList().getParameters();
    if( params.length == 0 )
    {
      return -1;
    }

    PsiExpression qualifier = methodCall.getMethodExpression().getQualifierExpression();
    if( qualifier == null )
    {
      // unqualified call -- not invoked on a lambda parameter
      return -1;
    }

    PsiElement resolved = qualifier instanceof PsiReferenceExpression ref ? ref.resolve() : null;
    if( resolved instanceof PsiParameter resolvedParam )
    {
      for( int i = 0; i < params.length; i++ )
      {
        if( params[i] == resolvedParam )
        {
          return i;
        }
      }
    }
    return -1;
  }
}