package manifold.ij.extensions.highlightInfoFilter;

import com.intellij.codeInsight.daemon.impl.HighlightInfo;
import com.intellij.psi.PsiAnnotation;
import com.intellij.psi.PsiBinaryExpression;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiClassType;
import com.intellij.psi.PsiCodeBlock;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiExpression;
import com.intellij.psi.PsiLambdaExpression;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiMethodCallExpression;
import com.intellij.psi.PsiMethodReferenceExpression;
import com.intellij.psi.PsiModifier;
import com.intellij.psi.PsiParameter;
import com.intellij.psi.PsiPrimitiveType;
import com.intellij.psi.PsiReferenceExpression;
import com.intellij.psi.PsiReturnStatement;
import com.intellij.psi.PsiSubstitutor;
import com.intellij.psi.PsiType;
import com.intellij.psi.PsiTypeParameter;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.psi.util.PsiUtil;
import com.intellij.psi.util.TypeConversionUtil;
import com.intellij.refactoring.util.RefactoringUtil;
import manifold.ij.core.ManPsiTupleExpression;
import manifold.ij.core.ManPsiTupleValueExpression;
import manifold.ij.extensions.ParamsMaker;
import manifold.ij.psi.ManExtensionMethodBuilder;
import manifold.ij.util.ManTupleLambdaUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;

/**
 * Filters false errors reported by the standard Java highlighter for Manifold named parameters (tuple
 * expressions), where a lambda or method reference is passed as a named argument, e.g.:
 * <pre>{@code new Foo(fooFunction: s -> s.length());}</pre>
 * <pre>{@code new Foo(fooFunction: String::length);}</pre>
 *
 * <p>The standard Java parser and resolver do not understand Manifold's named-argument syntax within tuple
 * expressions, so they report spurious errors such as:
 * <ul>
 *   <li>errors mentioning Manifold-generated params classes (e.g. {@code $mymethod__param1_param2}) -- argument
 *       checking is done against the original user-defined method, not the generated one</li>
 *   <li>{@code Method reference expression is not expected here} / {@code Unexpected lambda expression} --
 *       parser artifacts on lambda and method reference values</li>
 *   <li>{@code Cannot resolve method 'length()'} for calls inside a lambda body, because the lambda parameter
 *       has no inferred type in this context</li>
 *   <li>{@code @method does not override or implement a method from a supertype} on {@code @Override} for
 *       optional params methods that have a telescoping overload which does override</li>
 * </ul>
 *
 * <p>An error is filtered only when the underlying code actually resolves, so genuine errors (for example,
 * calling a method that does not exist on the lambda parameter's type) are preserved.
 *
 * <p>How each kind of error is handled:
 * <ul>
 *   <li><b>Params-class errors</b> -- suppressed when they name a Manifold-generated params class, since
 *       argument checking is performed against the original user-defined method.</li>
 *   <li><b>{@code @Override} on optional params methods</b> -- allowed when the method has at least one
 *       telescoping overload that overrides a super method (see
 *       {@link #filterOverrideOnOptionalParamsMethod}).</li>
 *   <li><b>Method references</b> -- parser artifacts on a labeled tuple value are always suppressed;
 *       {@code Cannot resolve method} errors are suppressed only when the method reference resolves.</li>
 *   <li><b>Lambdas</b> -- the logic depends on the lambda body type; see
 *       {@link #filterNamedArgumentMethodRefOrLambdaError}. {@code Cannot resolve method} errors are suppressed
 *       only when the call inside the body resolves after inferring the lambda parameter types from the target
 *       functional interface (see {@link ManTupleLambdaUtil#resolveFunctionalInterfaceType} and
 *       {@link ManTupleLambdaUtil#resolveLambdaParameterType}).</li>
 * </ul>
 *
 * <h2>Examples</h2>
 *
 * <p>Given this constructor with optional parameters:
 * <pre>{@code
 * public static class Foo {
 *     public Foo(Function<String, Integer> fooFunction = String::length,
 *                BiFunction<String, Integer, String> fooBiFunction = String::substring,
 *                Consumer<String> fooConsumer = System.out::println,
 *                Supplier<String> fooSupplier = () -> "5",
 *                Runnable fooRunnable = () -> {}) {
 *     }
 * }
 * }</pre>
 *
 * <h3>No errors -- supplying named parameters</h3>
 * <pre>{@code
 * new Foo(fooFunction: (s) -> s.length() * 2);       // s is String, returns int -> Integer
 * new Foo(fooFunction: (s) -> 2);                     // s is String, returns int literal -> Integer
 * new Foo(fooFunction: String::length);               // method reference
 * new Foo(fooBiFunction: (s, t) -> s.substring(t));   // s is String, t is Integer
 * new Foo(fooBiFunction: (s, t) -> { return s.substring(t); });  // block lambda
 * new Foo(fooConsumer: s -> System.out.println(s.length() * 2)); // void lambda
 * new Foo(fooConsumer: String::length);               // method reference
 * new Foo(fooSupplier: () -> "2");                    // no-arg lambda returning String
 * new Foo(fooConsumer: s -> {});                      // empty void lambda
 * new Foo(fooRunnable: () -> {});                     // void no-arg lambda
 *
 * // method reference stored in a variable
 * Function<String, Integer> fooFunction = String::length;
 * new Foo(fooFunction: fooFunction);                  // variable reference
 * }</pre>
 *
 * <h3>Real errors -- default values</h3>
 * <p>Type mismatches in the default values of optional parameters are still flagged:
 * <pre>{@code
 * public static class Foo {
 *     public Foo(Function<String, Integer> fooFunction = String::chars,             // IntStream is not assignable to Integer
 *                BiFunction<String, Integer, Integer> fooBiFunction = String::substring,  // String is not assignable to Integer
 *                Supplier<String> fooSupplier = () -> 5) {                          // int is not assignable to String
 *     }
 * }
 * }</pre>
 *
 * <h3>Real errors -- supplying named parameters</h3>
 * <p>Genuine type errors in supplied arguments are preserved:
 * <pre>{@code
 * new Foo(fooFunction: (s) -> "2");                   // String is not assignable to Integer
 * new Foo(fooBiFunction: (s, t) -> 2);                // int is not assignable to String
 * new Foo(fooBiFunction: (s, t) -> t);                // Integer is not assignable to String
 * new Foo(fooBiFunction: (s, t) -> s.length() * 2);   // int is not assignable to String
 * new Foo(fooConsumer: s -> "2");                      // Consumer expects void, not String
 * new Foo(fooSupplier: () -> 2);                       // int is not assignable to String
 * new Foo(fooFunction: Function.identity());           // Function<T,T> is not Function<String,Integer>
 * new Foo(fooConsumer: s -> s.length() * 2);           // expression lambda returns int, Consumer expects void
 * }</pre>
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

    return filterOverrideOnOptionalParamsMethod( elem ) ||
           filterNamedArgumentMethodRefOrLambdaError( description, firstElem );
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
   * <p>For method references: parser artifacts ("Method reference expression is not expected here") are always
   * suppressed on a labeled tuple value. "Cannot resolve method" errors are suppressed only when the method
   * reference actually resolves.
   *
   * <p>For lambdas: the suppression logic depends on the lambda body type:
   * <ul>
   *   <li>If the body contains a method call, attempts to resolve it by inferring lambda parameter types from
   *       the functional interface context</li>
   *   <li>If the body is a literal, reference expression, or code block, checks that the lambda's return type
   *       is compatible with the target functional interface (see {@link #lambdaReturnTypeMatches})</li>
   *   <li>If the body is a binary expression, suppresses "Unexpected lambda expression" errors</li>
   * </ul>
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

    // Find the lambda or method reference from the firstElem
    // The firstElem might be a token inside the lambda (e.g., LPARENTH of parameter list)
    PsiLambdaExpression lambda = PsiTreeUtil.getParentOfType( firstElem, PsiLambdaExpression.class );
    PsiMethodReferenceExpression methodRef = PsiTreeUtil.getParentOfType( firstElem, PsiMethodReferenceExpression.class );

    if( lambda == null && methodRef == null )
    {
      return false;
    }

    // Check if we're inside a tuple expression with a named argument
    ManPsiTupleExpression tupleExpr = PsiTreeUtil.getParentOfType( firstElem, ManPsiTupleExpression.class );
    if( tupleExpr == null )
    {
      return false;
    }

    // Find the tuple value that contains this lambda or method reference
    for( PsiElement child : tupleExpr.getChildren() )
    {
      if( child instanceof ManPsiTupleValueExpression tupleValue && tupleValue.getLabel() != null )
      {
        PsiExpression value = tupleValue.getValue();
        if( value == lambda || value == methodRef )
        {
          if( value instanceof PsiMethodReferenceExpression methodRefValue )
          {
            // For "Cannot resolve method" errors, verify the method reference actually resolves
            return !isCannotResolveMethodError || methodRefValue.resolve() != null;
          }
          if( value instanceof PsiLambdaExpression lambdaValue )
          {
            // Resolve the functional interface type and inferred lambda parameter types once and share them
            // across the method-call resolution and the return-type check below.
            LambdaContext ctx = new LambdaContext( lambdaValue, tupleValue );
            if( !ctx.isValid() )
            {
              return false;
            }

            // check if the method call inside the lambda body actually resolves.
            // If it doesn't, it's a real error that should remain.
            PsiMethodCallExpression methodCall = PsiTreeUtil.getParentOfType( firstElem, PsiMethodCallExpression.class );
            if( methodCall != null && ctx.resolveMethodCall( methodCall ) == null )
            {
              return false;
            }
            return lambdaReturnTypeMatches( lambdaValue, ctx );
          }
        }
      }
    }
    return false;
  }

  /**
   * Checks whether the given lambda's body type-checks against the return type of the target functional interface
   * resolved from the named tuple value (e.g. {@code String} for {@code Supplier<String>}).
   *
   * <p>For an expression lambda, the body's type must be assignable to the functional interface's return type.
   * For a block lambda, the return statements are checked instead. If the lambda's return type cannot be
   * determined, the error is not suppressed (conservative).
   *
   * @return true if the lambda body is compatible with the target return type, false otherwise
   */
  private static boolean lambdaReturnTypeMatches( PsiLambdaExpression lambda, LambdaContext ctx )
  {
    PsiType returnType = ctx.getReturnType();
    if( returnType == null )
    {
      return false;
    }

    if( lambda.getParameterList().getParameters().length == 0 &&
      lambda.getBody() instanceof PsiLambdaExpression )
    {
      // nested lambda -- cannot determine its type here, do not suppress
      return false;
    }

    if( lambda.getBody() instanceof PsiCodeBlock block )
    {
      // Block lambda: check that every return statement's expression is assignable to the return type
      for( PsiReturnStatement statement : PsiTreeUtil.collectElementsOfType( block, PsiReturnStatement.class ) )
      {
        PsiExpression value = statement.getReturnValue();
        if( value == null )
        {
          continue; // bare return; -- not a type mismatch
        }

        // Try to infer the type of the return value expression
        PsiType valueType = ctx.inferExpressionType( value );
        if( valueType == null || !TypeConversionUtil.isAssignable( returnType, valueType ) )
        {
          return false;
        }
      }
      return true;
    }

    // Expression lambda: the body's type must be assignable to the return type
    PsiExpression expressionBody = lambda.getBody() instanceof PsiExpression expr ? expr : null;
    return switch (expressionBody) {
      case null -> false;
      // For method call expressions, check the method call's type directly
      case PsiMethodCallExpression methodCall -> {
        // If the method call has a type, use it directly
        PsiType methodCallType = methodCall.getType();
        if (methodCallType != null) {
          yield TypeConversionUtil.isAssignable(returnType, methodCallType);
        }
        PsiMethod resolvedMethod = ctx.resolveMethodCall(methodCall);
        if (resolvedMethod == null) {
          yield false;
        }
        PsiType methodReturnType = resolvedMethod.getReturnType();
        yield methodReturnType != null && TypeConversionUtil.isAssignable(returnType, methodReturnType);
      }
      // For binary expressions, we need to infer the type from the operands
      case PsiBinaryExpression binaryExpr -> {
        PsiType bodyType = ctx.inferBinaryExpressionType(binaryExpr);
        yield bodyType != null && TypeConversionUtil.isAssignable(returnType, bodyType);
      }
      default -> {
        PsiType bodyType = expressionBody.getType();
        yield bodyType != null && TypeConversionUtil.isAssignable( returnType, bodyType );
      }
    };
  }

  /**
   * Checks if the given type is a numeric type (int, long, float, double, etc.).
   *
   * @param type the type to check
   * @return true if the type is numeric, false otherwise
   */
  private static boolean isNumericType( PsiType type )
  {
    if( type instanceof PsiPrimitiveType )
    {
      String typeName = type.getCanonicalText();
      return "int".equals( typeName ) ||
             "long".equals( typeName ) ||
             "float".equals( typeName ) ||
             "double".equals( typeName ) ||
             "short".equals( typeName ) ||
             "byte".equals( typeName );
    }
    return false;
  }

  /**
   * Holds the resolved functional-interface context for a single lambda used as a named tuple argument
   * (e.g. the {@code (s, t) -> s.substring(t)} in {@code new Foo(fooBiFunction: (s, t) -> s.substring(t))}).
   *
   * <p>The standard Java resolver cannot infer the types of a lambda's parameters in this context, so calls
   * such as {@code s.substring(t)} inside the body are reported as unresolvable. This context supplies the
   * missing information by resolving the target functional interface type (e.g.
   * {@code BiFunction<String, Integer, String>}) from the named tuple value and deriving from it:
   * <ul>
   *   <li>the concrete types of the lambda's parameters (via {@link #getInferredParamTypes()})</li>
   *   <li>the functional interface's return type with type arguments substituted (via {@link #getReturnType()})</li>
   *   <li>resolution of method calls and expressions appearing in the lambda body (via
   *       {@link #resolveMethodCall}, {@link #inferExpressionType} and {@link #inferBinaryExpressionType})</li>
   * </ul>
   *
   * <p>Each of these is computed lazily and cached, so the (relatively expensive) resolution is performed at
   * most once per filter pass even though several checks share the same context.
   */
  private static final class LambdaContext
  {
    private final PsiLambdaExpression _lambda;

    private final @Nullable PsiType _functionalInterfaceType;
    private @Nullable PsiType[] _inferredParamTypes;
    private @Nullable PsiType _returnType;
    private boolean _inferredParamTypesResolved;
    private boolean _returnTypeResolved;

    LambdaContext( PsiLambdaExpression lambda, ManPsiTupleValueExpression tupleValue )
    {
      _lambda = lambda;
      // Resolve the functional interface type (e.g. Function<String, Integer>) from the tuple's target
      // method/constructor, matching the tuple label against the target parameter name. This handles
      // Manifold-generated params classes (e.g. `$constructor__fooFunction`), whose constructor has no
      // abstract method, by unwrapping to the original user-defined method/constructor.
      _functionalInterfaceType = ManTupleLambdaUtil.resolveFunctionalInterfaceType( tupleValue );
    }

    /**
     * Returns true if the target functional interface type could be resolved from the named tuple value.
     * When false, none of the inferred types are available and the caller should not suppress the error.
     */
    boolean isValid()
    {
      return _functionalInterfaceType != null;
    }

    /**
     * Returns the inferred concrete types of all lambda parameters from the functional interface type,
     * computing them at most once.
     */
    @NotNull
    PsiType[] getInferredParamTypes()
    {
      if( !_inferredParamTypesResolved )
      {
        PsiParameter[] params = _lambda.getParameterList().getParameters();
        if( params.length == 0 )
        {
          _inferredParamTypes = new PsiType[0];
        }
        else
        {
          PsiType[] inferredTypes = new PsiType[params.length];
          for( int i = 0; i < params.length; i++ )
          {
            inferredTypes[i] = ManTupleLambdaUtil.resolveLambdaParameterType(_functionalInterfaceType, i );
          }
          _inferredParamTypes = inferredTypes;
        }
        _inferredParamTypesResolved = true;
      }
      return _inferredParamTypes;
    }

    /**
     * Returns the target functional interface's return type with type arguments substituted (e.g. {@code String}
     * for {@code Supplier<String>}), computed at most once. Returns null if it cannot be determined.
     */
    @Nullable
    PsiType getReturnType()
    {
      if( !_returnTypeResolved )
      {
        _returnTypeResolved = true;
        _returnType = computeReturnType();
      }
      return _returnType;
    }

    @Nullable
    private PsiType computeReturnType()
    {
      PsiClass functionalInterface = PsiUtil.resolveClassInType( _functionalInterfaceType );
      if( functionalInterface == null )
      {
        return null;
      }

      // Find the functional interface's abstract method (e.g., get for Supplier) and its return type
      PsiMethod abstractMethod = null;
      for( PsiMethod method : functionalInterface.getMethods() )
      {
        if( method.hasModifierProperty( PsiModifier.ABSTRACT ) )
        {
          abstractMethod = method;
          break;
        }
      }
      if( abstractMethod == null )
      {
        return null;
      }

      PsiType returnType = abstractMethod.getReturnType();
      if( _functionalInterfaceType instanceof PsiClassType classType && classType.resolve() == functionalInterface )
      {
        // Substitute the type variables (T) with the actual type arguments (String)
        PsiType[] typeArgs = classType.getParameters();
        PsiTypeParameter[] typeParams = functionalInterface.getTypeParameters();
        if( typeArgs.length > 0 && typeParams.length > 0 )
        {
          Map<PsiTypeParameter, PsiType> typeParamMap = new HashMap<>();
          for( int i = 0; i < typeParams.length && i < typeArgs.length; i++ )
          {
            typeParamMap.put( typeParams[i], typeArgs[i] );
          }
          returnType = PsiSubstitutor.EMPTY.putAll( typeParamMap ).substitute( returnType );
        }
      }
      return returnType;
    }

    /**
     * Resolves a method call appearing in the lambda body. First attempts the standard resolution; if that
     * fails (which it does for calls on lambda parameters, since their types are not inferred), it infers the
     * type of the parameter the call is invoked on from the functional interface context and finds a matching
     * method on that type.
     *
     * @return the resolved method, or null if the method call cannot be resolved
     */
    @Nullable
    PsiMethod resolveMethodCall( PsiMethodCallExpression methodCall )
    {
      // First, try the standard resolution
      PsiMethod resolved = methodCall.resolveMethod();
      if( resolved != null )
      {
        return resolved;
      }

      // Infer the concrete type of the lambda parameter that the method call is invoked on (e.g. String for the
      // first parameter of Function<String, Integer>, Integer for the second parameter of
      // BiFunction<String, Integer, Boolean>), substituting type arguments
      int paramIndex = getLambdaParamIndexForMethodCall( methodCall );
      if( paramIndex < 0 )
      {
        return null;
      }
      PsiType lambdaParamType = ManTupleLambdaUtil.resolveLambdaParameterType(_functionalInterfaceType, paramIndex );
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
     * Infers the type of a binary expression by checking if it contains method calls that can be resolved
     * with inferred lambda parameter types.
     *
     * @return the inferred type of the binary expression, or null if it cannot be determined
     */
    @Nullable
    PsiType inferBinaryExpressionType( PsiBinaryExpression binaryExpr )
    {
      PsiType leftType = inferExpressionType( binaryExpr.getLOperand() );
      PsiType rightType = inferExpressionType( binaryExpr.getROperand() );

      // For arithmetic operations, if both operands are numeric, the result is numeric
      if( leftType != null && rightType != null && isNumericType( leftType ) && isNumericType( rightType ) )
      {
        // Simplified binary numeric promotion: same types stay the same, otherwise the left type is returned
        return leftType;
      }

      return null;
    }

    /**
     * Infers the type of an expression, using inferred lambda parameter types if necessary.
     *
     * @return the inferred type, or null if it cannot be determined
     */
    @Nullable
    PsiType inferExpressionType( PsiExpression expression )
    {
      // If it's a method call, try to resolve it
      if( expression instanceof PsiMethodCallExpression methodCall )
      {
        PsiMethod resolvedMethod = resolveMethodCall( methodCall );
        if( resolvedMethod != null )
        {
          return resolvedMethod.getReturnType();
        }
      }

      // If it's a reference to a lambda parameter, use the inferred type
      if( expression instanceof PsiReferenceExpression ref && ref.resolve() instanceof PsiParameter param )
      {
        PsiParameter[] lambdaParams = _lambda.getParameterList().getParameters();
        PsiType[] inferredParamTypes = getInferredParamTypes();
        for( int i = 0; i < lambdaParams.length; i++ )
        {
          if( lambdaParams[i] == param && i < inferredParamTypes.length )
          {
            return inferredParamTypes[i];
          }
        }
      }

      // Fall back to the standard type resolution
      return expression.getType();
    }

    /**
     * Finds a method on the given class whose name and parameter types match the given method call.
     *
     * @return the matching method, or null if no method matches
     */
    @Nullable
    private PsiMethod findMatchingMethod( PsiClass paramClass, PsiMethodCallExpression methodCall )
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
          PsiType argType = inferExpressionType( expressions[i] );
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
    private int getLambdaParamIndexForMethodCall( PsiMethodCallExpression methodCall )
    {
      PsiParameter[] params = _lambda.getParameterList().getParameters();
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
}