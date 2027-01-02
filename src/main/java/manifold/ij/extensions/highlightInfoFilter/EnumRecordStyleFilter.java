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

package manifold.ij.extensions.highlightInfoFilter;

import com.intellij.codeInsight.daemon.impl.HighlightInfo;
import com.intellij.psi.*;
import com.intellij.psi.search.PsiShortNamesCache;
import com.intellij.psi.tree.IElementType;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.psi.util.PsiUtil;
import com.intellij.psi.util.TypeConversionUtil;
import manifold.ij.core.ManModule;
import manifold.ij.core.ManProject;
import manifold.ij.extensions.EnumRecordStyleAnnotator;
import manifold.ij.extensions.ManEnumRecordStyleNavigator;
import manifold.ij.extensions.ManHighlightInfoFilter;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Suppresses IDE errors on record-style enum declarations, e.g.:
 * <pre>
 * enum Day(int dayOfTheWeek, String value)
 * {
 *     MONDAY( 1, "Mon" ),
 *     TUESDAY( 2, "Tue" );
 * }
 * </pre>
 *
 * <p>Manifold expands the record-style parameter list into private fields, a
 * constructor, and accessor methods, but the IDE sees the unexpanded source.
 * This filter suppresses:
 * <ul>
 *   <li>"Expected no arguments but found N" on enum constant arguments, e.g.
 *       {@code MONDAY( 1, "Mon" )}. The IDE sees the unexpanded source and thinks
 *       the enum constructor takes no arguments. This error is always suppressed
 *       when the argument count matches the declared record-style parameter count,
 *       because the real issue (if any) is a type mismatch, not an argument count
 *       problem. Type mismatches are reported separately by {@link EnumRecordStyleAnnotator}
 *       with a proper message pointing to the specific argument and its expected
 *       parameter name.</li>
 *   <li>"Record header declared for non-record" on the record-style parameter
 *       list itself, since the IDE parser sees a record header on an enum,
 *       which is not a record</li>
 *   <li>"Cannot resolve symbol 'dayOfTheWeek'" on bare references to generated
 *       record-style fields inside a user-written constructor or accessor, e.g.
 *       {@code return dayOfTheWeek;}, since the IDE parser does not expand the
 *       record-style parameter list into fields. Suppressed unless the usage is
 *       positively type-incompatible with the field's declared record-style type</li>
 *   <li>"Expression expected", "Reference to variable expected on left-hand side of
 *       assignment", and "Incompatible types" on {@code this.fieldName} references inside a
 *       user-written constructor or accessor, e.g. {@code this.dayOfTheWeek}, since the IDE
 *       parser does not expand the record-style parameter list into fields. These are only
 *       suppressed when the usage is type-compatible with the field's declared record-style
 *       type, so genuine type errors (e.g. {@code this.value = 5} where {@code value} is
 *       declared {@code String}) are still reported</li>
 * </ul>
 *
 * @see ManEnumRecordStyleNavigator
 */
public class EnumRecordStyleFilter
{
  private EnumRecordStyleFilter()
  {
  }

  /**
   * Returns {@code true} if the given highlight is a bogus error on a record-style enum
   * declaration and should be suppressed. Called from {@link ManHighlightInfoFilter#accept}.
   *
   * @param hi     the highlight info to inspect
   * @param elem   the PSI element at the highlight's start offset (or its parent)
   * @param module the ManModule for the file containing the highlight, resolved once by the
   *               caller to avoid repeated PSI tree walks via {@link ManProject#getModule}
   */
  public static boolean filter( @NotNull HighlightInfo hi, @NotNull PsiElement elem, @Nullable ManModule module )
  {
    if( module == null || !module.isEnumEnabled() )
    {
      return false;
    }

    String desc = hi.getDescription();

    // Dispatch to the per-case filter. Each case method re-checks its own message via the
    // shared isEnum*Description predicate, so each is self-contained and can be reused
    // independently of the dispatcher.
    if( isEnumConstantArgsDescription( desc ) )
    {
      return filterEnumConstantArgsError( elem );
    }
    if( isRecordHeaderDescription( desc ) )
    {
      return filterRecordHeaderError( elem );
    }
    if( isUnresolvedSymbolDescription( desc ) )
    {
      return filterUnresolvedSymbolError( elem );
    }
    if( isFieldRefDescription( desc ) || isIncompatibleTypesDescription( desc ) )
    {
      return filterFieldRefError( desc, elem );
    }
    if( isMissingImplementationDescription( desc ) )
    {
      return filterMissingImplementationError( elem );
    }

    return false;
  }

  /**
   * Returns {@code true} if the highlight description matches the "Expected no arguments but
   * found N" error reported on enum constant arguments of a record-style enum, e.g.
   * {@code MONDAY( 1, "Mon" )}.
   */
  private static boolean isEnumConstantArgsDescription( String desc )
  {
    return desc.startsWith( "Expected no arguments but found" ) ||
           desc.startsWith( "应为无参数，但找到" );
  }

  /**
   * Returns {@code true} if the highlight description matches the "Record header declared for
   * non-record" error reported on the record-style parameter list of an enum.
   */
  private static boolean isRecordHeaderDescription( String desc )
  {
    return desc.startsWith( "Record header declared for non-record" ) ||
           desc.startsWith( "为非记录声明了记录头" );
  }

  /**
   * Returns {@code true} if the highlight description matches the "Cannot resolve symbol" error
   * reported on enum constant references or bare record-style field references.
   */
  private static boolean isUnresolvedSymbolDescription( String desc )
  {
    return desc.startsWith( "Cannot resolve symbol" ) ||
           desc.startsWith( "无法解析符号" );
  }

  /**
   * Returns {@code true} if the highlight description matches the parse errors reported on
   * references to generated record-style fields ("Expression expected", "Reference to variable
   * expected on left-hand side of assignment").
   */
  private static boolean isFieldRefDescription( String desc )
  {
    return desc.startsWith( "Expression expected" ) ||
           desc.startsWith( "应为表达式" ) ||
           desc.startsWith( "Reference to variable expected on left-hand side of assignment" ) ||
           desc.startsWith( "赋值运算符左侧应为对变量的引用" );
  }

  /**
   * Returns {@code true} if the highlight description matches the "Incompatible types" error,
   * which {@link #filterFieldRefError} handles for record-style field references.
   */
  private static boolean isIncompatibleTypesDescription( String desc )
  {
    return desc.startsWith( "Incompatible types" ) ||
           desc.startsWith( "不兼容的类型" );
  }

  /**
   * Returns {@code true} if the highlight description matches the "must implement abstract
   * method" error reported on a record-style enum that implements an interface whose abstract
   * method name matches one of the enum's record-style parameter names.
   */
  private static boolean isMissingImplementationDescription( String desc )
  {
    return desc.startsWith( "Class '" ) && desc.contains( "' must implement abstract method '" ) ||
           desc.startsWith( "类 '" ) && desc.contains( "' 必须实现抽象方法 '" );
  }

  /**
   * Filters "Expected no arguments but found N" on enum constant arguments, e.g.
   * {@code MONDAY( 1, "Mon" )} in a record-style enum. The IDE sees the unexpanded source and
   * thinks the enum constructor takes no arguments. This error is always suppressed for
   * record-style enums because the message is misleading — the real issue (if any) is a type
   * mismatch, not an argument count problem. Type mismatches are reported separately by
   * {@link EnumRecordStyleAnnotator} with a proper message pointing to the specific argument.
   *
   * <p>Returns {@code true} (suppress) when the enum has a record-style parameter list and the
   * argument count matches the declared parameter count. Returns {@code false} (keep) when the
   * argument count does not match, since that indicates a genuine structural error.
   */
  private static boolean filterEnumConstantArgsError( PsiElement elem )
  {
    PsiEnumConstant enumConstant = PsiTreeUtil.getParentOfType( elem, PsiEnumConstant.class );
    if( enumConstant != null )
    {
      PsiClass enumClass = enumConstant.getContainingClass();
      RecordStyleParams recordParams = getEnumRecordStyleParams( enumClass );
      if( recordParams != null && enumConstant.getArgumentList() != null )
      {
        PsiExpression[] args = enumConstant.getArgumentList().getExpressions();
        if( args.length == recordParams.getParametersCount() )
        {
          // Argument count matches — suppress the "Expected no arguments" error.
          // The IDE sees the unexpanded source and thinks the enum constructor takes no arguments,
          // but Manifold generates a constructor with the declared parameters. Type mismatches
          // (if any) are reported by EnumRecordStyleAnnotator with a proper message.
          return true;
        }
      }
    }
    return false;
  }

  /**
   * Filters "Record header declared for non-record" on the record-style parameter list itself,
   * e.g. the {@code (int dayOfTheWeek, String value)} in
   * {@code enum Day(int dayOfTheWeek, String value)}. The IDE parser sees a record header on an
   * enum, which is not a record, and reports this error. Manifold expands the record-style
   * parameter list, so the error is bogus.
   */
  private static boolean filterRecordHeaderError( PsiElement elem )
  {
    // the error is reported on the record header element of the enum declaration
    PsiClass enumClass = PsiTreeUtil.getParentOfType( elem, PsiClass.class );
    return enumClass != null && enumClass.isEnum() && getEnumRecordStyleParams( enumClass ) != null;
  }

  /**
   * Filters "Cannot resolve symbol 'dayOfTheWeek'" on bare references to generated record-style
   * fields inside a user-written constructor or accessor. The IDE parser does not recognize the
   * record-style enum, so the field does not resolve. Suppressed when the name is a bare reference
   * to a generated record-style field whose usage is not positively type-incompatible; genuine
   * errors are kept.
   */
  private static boolean filterUnresolvedSymbolError( PsiElement elem )
  {
    // `elem` may already be the reference expression (e.g. a bare `dayOfTheWeek` reference),
    // or it may be a child of it, so prefer `elem` when it is the reference itself.
    PsiReferenceExpression refExpr = elem instanceof PsiReferenceExpression ref ? ref
      : PsiTreeUtil.getParentOfType( elem, PsiReferenceExpression.class );
    if( refExpr != null )
    {
      // bare reference with no qualifier, e.g. `return dayOfTheWeek;` inside an accessor.
      // This is a reference to a generated record-style field that the IDE cannot see.
      String refName = refExpr.getReferenceName();
      if( refName != null )
      {
        PsiClass enumClass = PsiUtil.getContainingClass( refExpr );
        PsiType declaredType = getRecordStyleParamType( enumClass, refName );
        if( declaredType != null )
        {
          // bare reference to a generated record-style field. Determine whether the usage is
          // type-compatible with the field's declared record-style type. "Cannot resolve symbol"
          // is a resolution error (the field will be generated), so suppress unless the usage is
          // positively type-incompatible, in which case a genuine type error is being masked.
          Boolean compatible = isFieldRefTypeCompatible( refExpr, declaredType );
          return compatible == null || compatible;
        }
      }
    }
    return false;
  }

  /**
   * Filters errors on a reference to a generated record-style field inside a user-written
   * constructor or accessor of a record-style enum. The IDE parser does not expand the
   * record-style parameter list into fields, so a reference like {@code this.dayOfTheWeek} or a
   * bare {@code dayOfTheWeek} (where {@code dayOfTheWeek} is a record-style parameter name) is
   * reported as an error. Manifold generates those fields, so the error is bogus. Several
   * descriptions arise from this:
   * <ul>
   *   <li>"Expression expected" (e.g. a read like {@code this.dayOfTheWeek} in an expression)</li>
   *   <li>"Reference to variable expected on left-hand side of assignment"
   *       (e.g. a write like {@code this.dayOfTheWeek = ...})</li>
   *   <li>"Incompatible types. Found: 'null', required: 'int'" (e.g. a return like
   *       {@code return this.dayOfTheWeek;} or {@code return dayOfTheWeek;} where the field's
   *       type is unresolved)</li>
   * </ul>
   *
   * <p>Type checking is strict: the error is only suppressed when the usage is actually
   * type-compatible with the declared record-style type of the field. This keeps genuine
   * type errors (e.g. {@code this.value = 5} where {@code value} is declared {@code String})
   * reported.
   *
   * @param desc the highlight description; used to distinguish type errors ("Incompatible types",
   *             which are suppressed only when the usage is positively type-compatible) from
   *             parse errors (suppressed unless the usage is positively type-incompatible)
   */
  private static boolean filterFieldRefError( String desc, PsiElement elem )
  {
    // Resolve the reference expression. The error is typically reported on the `this`
    // expression, whose parent is the `this.fieldName` reference expression, e.g.
    // `this.dayOfTheWeek`. Handle that shape, plus the defensive alternative where `elem` is
    // itself the reference, plus a bare reference with no qualifier (e.g. `return dayOfTheWeek;`).
    // Also handle qualified references like `Day.MONDAY.dayOfTheWeek`.
    PsiReferenceExpression refExpr = null;
    if( elem instanceof PsiThisExpression &&
        elem.getParent() instanceof PsiReferenceExpression parentRef )
    {
      refExpr = parentRef;
    }
    else if( elem instanceof PsiReferenceExpression ref )
    {
      // Handle: qualified `this.fieldName`, bare reference with no qualifier,
      // or qualified reference like `Day.MONDAY.dayOfTheWeek`
      refExpr = ref;
    }

    if( refExpr != null )
    {
      // The error might be reported on a part of the reference chain (e.g. on `Day` in
      // `Day.MONDAY.dayOfTheWeek`). We need to find the full reference expression that
      // contains the property name. Walk up the parent chain to find the outermost
      // reference expression.
      PsiReferenceExpression fullRefExpr = findFullReferenceExpression( refExpr );
      
      String refName = fullRefExpr.getReferenceName();
      if( refName != null )
      {
        // Find the enum class. For references inside the enum (e.g. `this.dayOfTheWeek`),
        // use the containing class. For references outside the enum (e.g. `Day.MONDAY.dayOfTheWeek`),
        // we need to resolve the qualifier to find the enum class.
        PsiClass enumClass = findEnumClassForReference( fullRefExpr );

        PsiType declaredType = getRecordStyleParamType( enumClass, refName );
        if( declaredType != null )
        {
          // the reference refers to a generated record-style field. Determine whether the
          // usage is type-compatible with the field's declared record-style type.
          Boolean compatible = isFieldRefTypeCompatible( fullRefExpr, declaredType );

          boolean isTypeError = isIncompatibleTypesDescription( desc );
          if( isTypeError )
          {
            // type error: suppress only when the usage is positively type-compatible
            return compatible != null && compatible;
          }
          else
          {
            // parse error (field does not exist syntactically): suppress unless the usage is
            // positively type-incompatible, in which case a genuine type error is being masked
            return compatible == null || compatible;
          }
        }
      }
    }
    return false;
  }

  /**
   * Filters "Class 'X' must implement abstract method 'value()' in 'Y'" reported on a
   * record-style enum that implements an interface whose method name matches one of
   * the enum's record-style parameter names.
   */
  private static boolean filterMissingImplementationError( PsiElement elem )
  {
    PsiClass enumClass = elem instanceof PsiClass cls ? cls
      : PsiTreeUtil.getParentOfType( elem, PsiClass.class );
    if( enumClass == null || !enumClass.isEnum() )
    {
      return false;
    }
    RecordStyleParams recordParams = getEnumRecordStyleParams( enumClass );
    if( recordParams == null )
    {
      return false;
    }

    // The description is not directly available here; instead, check whether any record-style
    // parameter name matches an abstract method declared by the implemented interfaces.
    List<String> paramNames = recordParams.getParameterNames();
    for( PsiClass iface : enumClass.getInterfaces() )
    {
      for( PsiMethod method : iface.getMethods() )
      {
        if( method.hasModifierProperty( PsiModifier.ABSTRACT ) &&
            paramNames.contains( method.getName() ) )
        {
          // The enum generates an accessor with this name, so it does implement the interface.
          return true;
        }
      }
    }
    return false;
  }

  /**
   * Finds the full reference expression by walking up the parent chain. For example, if the
   * error is reported on `Day` in `Day.MONDAY.dayOfTheWeek`, this method will walk up to find
   * the complete `Day.MONDAY.dayOfTheWeek` reference expression.
   *
   * @param refExpr the reference expression where the error was reported
   * @return the full reference expression, or the original if no parent reference is found
   */
  private static PsiReferenceExpression findFullReferenceExpression( PsiReferenceExpression refExpr )
  {
    PsiElement parent = refExpr.getParent();
    
    // Walk up the parent chain while the parent is a reference expression
    while( parent instanceof PsiReferenceExpression parentRef )
    {
      refExpr = parentRef;
      parent = parentRef.getParent();
    }
    
    return refExpr;
  }

  /**
   * Finds the enum class for a reference expression. Handles both references inside the enum
   * (e.g. {@code this.dayOfTheWeek}) and references outside the enum (e.g. {@code Day.MONDAY.dayOfTheWeek}).
   *
   * @param refExpr the reference expression
   * @return the enum class, or null if not found
   */
  private static @Nullable PsiClass findEnumClassForReference( PsiReferenceExpression refExpr )
  {
    // First, try to get the containing class (works for references inside the enum)
    PsiClass containingClass = PsiUtil.getContainingClass( refExpr );
    if( containingClass != null && containingClass.isEnum() )
    {
      return containingClass;
    }

    // For references outside the enum (e.g. Day.MONDAY.dayOfTheWeek), we need to resolve
    // the qualifier to find the enum class
    PsiExpression qualifier = refExpr.getQualifierExpression();
    if( qualifier != null )
    {
      // Walk down the qualifier chain to find the base class name
      String baseName = getBaseQualifierName( qualifier );
      if( baseName != null )
      {
        // Look up the enum class by short name
        PsiClass[] classes = PsiShortNamesCache.getInstance( refExpr.getProject() )
          .getClassesByName( baseName, refExpr.getResolveScope() );
        
        for( PsiClass candidate : classes )
        {
          if( candidate.isEnum() )
          {
            return candidate;
          }
        }
      }
    }

    return null;
  }

  /**
   * Returns the declared record-style type of the parameter named {@code name} on the given
   * enum class, e.g. {@code int} for {@code dayOfTheWeek} in
   * {@code enum Day(int dayOfTheWeek, String value)}. Returns {@code null} if the enum has no
   * record-style parameter list, does not declare a parameter with that name, or the class is
   * null / not an enum.
   */
  private static @Nullable PsiType getRecordStyleParamType( @Nullable PsiClass enumClass, @NotNull String name )
  {
    if( enumClass == null || !enumClass.isEnum() )
    {
      return null;
    }
    RecordStyleParams recordParams = getEnumRecordStyleParams( enumClass );
    if( recordParams == null )
    {
      return null;
    }
    List<String> names = recordParams.getParameterNames();
    for( int i = 0; i < names.size(); i++ )
    {
      if( name.equals( names.get( i ) ) )
      {
        return recordParams.getParameterType( i );
      }
    }
    return null;
  }

  /**
   * Determines whether a reference to a generated record-style field is type-compatible with
   * the field's declared record-style type {@code declaredType}, based on the reference's usage
   * context. Handles both qualified references (e.g. {@code this.dayOfTheWeek}) and bare
   * references (e.g. {@code dayOfTheWeek} inside an accessor), since the logic only inspects the
   * reference's parent context.
   *
   * <p>Returns {@link Boolean#TRUE} when the usage is valid given a generated field of
   * {@code declaredType} (so any IDE error on the reference is bogus), {@link Boolean#FALSE}
   * when the usage is genuinely type-incompatible (e.g. assigning an {@code int} to a
   * {@code String} field, so the error should be kept), or {@code null} when the expected type
   * of the usage context cannot be determined.
   */
  private static @Nullable Boolean isFieldRefTypeCompatible( PsiReferenceExpression refExpr, @Nullable PsiType declaredType )
  {
    if( declaredType == null )
    {
      // declared type unknown, cannot type-check
      return null;
    }

    PsiElement parent = refExpr.getParent();

    // assignment target: `fieldName = rhs` or compound `fieldName op= rhs`
    if( parent instanceof PsiAssignmentExpression assign && assign.getLExpression() == refExpr )
    {
      PsiExpression rhs = assign.getRExpression();
      PsiType rhsType = rhs == null ? null : rhs.getType();
      if( rhsType == null )
      {
        return null;
      }

      IElementType opToken = assign.getOperationTokenType();
      if( opToken == JavaTokenType.EQ )
      {
        // simple assignment: `fieldName = rhs` — valid iff rhs is assignable to the field type
        return isAssignableTo( declaredType, rhsType );
      }

      // compound assignment: `fieldName op= rhs` is equivalent to
      // `fieldName = fieldName op rhs`. Valid iff the binary operation is applicable
      // to (fieldType, rhsType) and the result is assignable back to the field type.
      IElementType binaryOp = compoundToBinaryOperator( opToken );
      if( binaryOp == null )
      {
        return null;
      }
      if( !TypeConversionUtil.isBinaryOperatorApplicable( binaryOp, declaredType, rhsType, false ) )
      {
        return false;
      }
      PsiType resultType = TypeConversionUtil.calcTypeForBinaryExpression( declaredType, rhsType, binaryOp, true );
      return resultType != null && isAssignableTo( declaredType, resultType );
    }

    // return value: `return fieldName` — valid iff the field type is assignable to the return type
    if( parent instanceof PsiReturnStatement )
    {
      PsiMethod method = PsiTreeUtil.getParentOfType( refExpr, PsiMethod.class );
      PsiType returnType = method == null ? null : method.getReturnType();
      return returnType != null ? isAssignableTo( returnType, declaredType ) : null;
    }

    // variable initializer: `Type v = fieldName` — valid iff the field type is assignable to the variable type
    if( parent instanceof PsiLocalVariable localVar )
    {
      PsiType varType = localVar.getType();
      return isAssignableTo( varType, declaredType );
    }

    // method argument: `foo( fieldName )` — valid iff the field type is assignable to the parameter type
    if( parent instanceof PsiExpressionList exprList )
    {
      PsiMethod method = PsiTreeUtil.getParentOfType( refExpr, PsiMethod.class );
      if( method != null )
      {
        PsiParameter[] params = method.getParameterList().getParameters();
        int argIndex = exprList.getExpressions().length > 0 ?
          Arrays.asList( exprList.getExpressions() ).indexOf( refExpr ) : -1;
        if( argIndex >= 0 && argIndex < params.length )
        {
          PsiType paramType = params[ argIndex ].getType();
          return isAssignableTo( paramType, declaredType );
        }
      }
    }

    // other contexts: cannot reliably determine the expected type
    return null;
  }

  /**
   * Returns {@code true} if a value of type {@code source} can be assigned to a target of type
   * {@code target}. Uses {@link TypeConversionUtil#isAssignable(PsiType, PsiType)}, which accounts for boxing,
   * unboxing, and widening conversions (e.g. assigning an {@code int} to an {@code Integer}
   * field, or an {@code Integer} to an {@code int} field).
   */
  private static boolean isAssignableTo( @Nullable PsiType target, @Nullable PsiType source )
  {
    if( target == null || source == null )
    {
      return false;
    }
    return TypeConversionUtil.isAssignable( target, source );
  }

  /**
   * Maps a compound assignment operator token (e.g. {@code PLUSEQ} for {@code +=}) to the
   * corresponding binary operator token (e.g. {@code PLUS} for {@code +}). Returns {@code null}
   * if the token is not a recognized compound assignment operator.
   */
  private static @Nullable IElementType compoundToBinaryOperator( IElementType compoundOp )
  {
    if( compoundOp == JavaTokenType.PLUSEQ )
    {
      return JavaTokenType.PLUS;
    }
    if( compoundOp == JavaTokenType.MINUSEQ )
    {
      return JavaTokenType.MINUS;
    }
    if( compoundOp == JavaTokenType.ASTERISKEQ )
    {
      return JavaTokenType.ASTERISK;
    }
    if( compoundOp == JavaTokenType.DIVEQ )
    {
      return JavaTokenType.DIV;
    }
    if( compoundOp == JavaTokenType.PERCEQ )
    {
      return JavaTokenType.PERC;
    }
    if( compoundOp == JavaTokenType.LTLTEQ )
    {
      return JavaTokenType.LTLT;
    }
    if( compoundOp == JavaTokenType.GTGTEQ )
    {
      return JavaTokenType.GTGT;
    }
    if( compoundOp == JavaTokenType.GTGTGTEQ )
    {
      return JavaTokenType.GTGTGT;
    }
    if( compoundOp == JavaTokenType.ANDEQ )
    {
      return JavaTokenType.AND;
    }
    if( compoundOp == JavaTokenType.OREQ )
    {
      return JavaTokenType.OR;
    }
    if( compoundOp == JavaTokenType.XOREQ )
    {
      return JavaTokenType.XOR;
    }
    return null;
  }

  /**
   * Walks down the qualifier chain of a reference expression to find the base class name.
   * For example, given {@code Day.MONDAY}, returns {@code "Day"}. Given {@code a.b.c},
   * returns {@code "a"}. Returns {@code null} if the base cannot be determined.
   */
  private static @Nullable String getBaseQualifierName( PsiExpression qualifier )
  {
    PsiExpression current = qualifier;
    while( current instanceof PsiReferenceExpression ref )
    {
      PsiExpression innerQualifier = ref.getQualifierExpression();
      if( innerQualifier == null )
      {
        // this is the base of the chain, e.g. "Day" in "Day.MONDAY"
        return ref.getReferenceName();
      }
      current = innerQualifier;
    }
    return null;
  }

  /**
   * A lightweight snapshot of a record-style enum's parameter list, holding the declared
   * parameter types and names in declaration order.
   *
   * <p>Instances are built on demand from the live {@code RECORD_COMPONENT} AST elements
   * (see {@link #getEnumRecordStyleParams}) and are not cached, so they always reflect the
   * current source. Reading the type and name straight off the AST components is cheap, which
   * matters because this filter runs once per highlight.
   */
  static final class RecordStyleParams
  {
    private final List<PsiType> myParamTypes;
    private final List<String> myParamNames;

    RecordStyleParams( List<PsiType> paramTypes, List<String> paramNames )
    {
      myParamTypes = paramTypes;
      myParamNames = paramNames;
    }

    int getParametersCount()
    {
      return myParamTypes.size();
    }

    @Nullable
    PsiType getParameterType( int i )
    {
      return i < myParamTypes.size() ? myParamTypes.get( i ) : null;
    }

    @Nullable
    String getParameterName( int i )
    {
      return i < myParamNames.size() ? myParamNames.get( i ) : null;
    }

    List<String> getParameterNames()
    {
      return myParamNames;
    }
  }

  /**
   * Returns the record-style parameter list of an enum declaration, e.g. the
   * {@code (int dayOfTheWeek, String value)} in {@code enum Day(int dayOfTheWeek, String value)}.
   *
   * <p>The IDE parser produces a {@code RECORD_HEADER} element for the parameter
   * list following the enum name. The header contains {@code RECORD_COMPONENT}
   * children. This reads each component's type and name directly off the live AST and
   * returns them as a {@link RecordStyleParams}. Returns {@code null} if the enum has no
   * record-style parameter list.
   */
  static @Nullable RecordStyleParams getEnumRecordStyleParams( @Nullable PsiClass enumClass )
  {
    if( enumClass == null || !enumClass.isEnum() )
    {
      return null;
    }

    // Reuse the navigator's live-AST helpers so the type/name extraction logic stays in one place.
    List<PsiElement> components = ManEnumRecordStyleNavigator.getEnumRecordComponents( enumClass );
    if( components == null || components.isEmpty() )
    {
      return null;
    }

    List<PsiType> paramTypes = new ArrayList<>( components.size() );
    List<String> paramNames = new ArrayList<>( components.size() );
    for( PsiElement component : components )
    {
      PsiType type = ManEnumRecordStyleNavigator.resolveComponentType( component );
      PsiIdentifier nameId = ManEnumRecordStyleNavigator.findNameIdentifier( component );
      paramTypes.add( type );
      paramNames.add( nameId != null ? nameId.getText() : null );
    }
    return new RecordStyleParams( paramTypes, paramNames );
  }

}