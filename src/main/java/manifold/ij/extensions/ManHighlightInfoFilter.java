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

import com.intellij.codeInsight.daemon.impl.HighlightInfo;
import com.intellij.codeInsight.daemon.impl.HighlightInfoFilter;
import com.intellij.lang.Language;
import com.intellij.lang.annotation.HighlightSeverity;
import com.intellij.lang.java.JavaLanguage;
import com.intellij.openapi.module.Module;
import com.intellij.openapi.project.Project;
import com.intellij.psi.*;
import com.intellij.psi.impl.source.PsiClassReferenceType;
import com.intellij.psi.impl.source.PsiJavaFileBaseImpl;
import com.intellij.psi.impl.source.tree.java.*;
import com.intellij.psi.infos.MethodCandidateInfo;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.psi.tree.IElementType;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.psi.util.PsiUtil;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.intellij.psi.util.TypeConversionUtil;
import com.intellij.refactoring.util.RefactoringUtil;
import manifold.ext.parts.rt.api.link;
import manifold.ext.parts.rt.api.part;
import manifold.ext.props.rt.api.get;
import manifold.ext.props.rt.api.override;
import manifold.ext.props.rt.api.set;
import manifold.ext.props.rt.api.val;
import manifold.ext.props.rt.api.var;
import manifold.ext.rt.api.Jailbreak;
import manifold.ij.core.*;
import manifold.ij.psi.ManExtensionMethodBuilder;
import manifold.ij.psi.ManLightMethodBuilder;
import manifold.ij.template.psi.ManTemplateJavaFile;
import manifold.ij.util.ManPsiUtil;
import manifold.internal.javac.ManAttr;
import manifold.rt.api.util.ManClassUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;


import static com.intellij.psi.impl.source.tree.ChildRole.OPERATION_SIGN;
import static manifold.ij.extensions.ManAugmentProvider.KEY_MAN_INTERFACE_EXTENSIONS;


/**
 * Unfortunately IJ doesn't provide a way to augment a type with interfaces, so we are stuck with suppressing errors
 */
public class ManHighlightInfoFilter implements HighlightInfoFilter
{

  private static final Set<String> PROPERTY_ANNO_FQNS =
    Set.of( val.class.getTypeName(), var.class.getTypeName(), set.class.getTypeName(), get.class.getTypeName() );

  /**
   * Override to filter errors related to type incompatibilities arising from a
   * manifold extension adding an interface to an existing classpath class (as opposed
   * to a source file).  Basically suppress "incompatible type errors" or similar
   * involving a structural interface extension.
   */
  @Override
  public boolean accept( @NotNull HighlightInfo hi, @Nullable PsiFile file )
  {
    if( file == null )
    {
      return true;
    }

    if( !ManProject.isManifoldInUse( file ) )
    {
      // Manifold jars are not used in the project
      return true;
    }

    if( hi.getDescription() == null )
    {
      return true;
    }

    //
    // Handle Warnings OR Errors...
    //

    if( filterComparedUsingEquals( hi, file ) )
    {
      return false;
    }

    if( filterCanBeReplacedWith( hi, file ) )
    {
      return false;
    }

    if( filterCastingStructuralInterfaceWarning( hi, file ) )
    {
      return false;
    }

    if( filterArrayIndexIsOutOfBounds( hi, file ) )
    {
      return false;
    }

    if( filterTemplateUnnecessarySemicolon( hi, file ) )
    {
      return false;
    }

    if( filterCallToToStringOnArray( hi, file ) )
    {
      return false;
    }

    if( filterUpdatedButNeverQueried( hi, file ) )
    {
      return false;
    }

    PsiElement firstElem = file.findElementAt( hi.getStartOffset() );

    if( filterFieldIsNeverUsed( hi, firstElem ) )
    {
      return false;
    }

    if( filterNullMarkedFieldInitializationWarning( hi, firstElem ) )
    {
      return false;
    }

    if( filterSynchronizationOnPropertyFieldWarning( hi, firstElem ) )
    {
      return false;
    }

    if( filterCastingThisIsRedundant( hi, firstElem ) )
    {
      return false;
    }

    PsiElement elem = firstElem == null ? null : firstElem.getParent();
    if( elem != null )
    {
      if( filterLinkFieldIsNeverUsedError( hi, elem ) )
      {
        return false;
      }
    }

    if( hi.getSeverity() != HighlightSeverity.ERROR )
    {
      return true;
    }
    //
    // Handle only Errors...
    //

    if( filterUnhandledCheckedExceptions( hi, file ) )
    {
      return false;
    }

    if( firstElem == null )
    {
      return true;
    }

    Language language = firstElem.getLanguage();
    if( !language.is( JavaLanguage.INSTANCE ) && !language.isKindOf( JavaLanguage.INSTANCE ) )
    {
      return true;
    }

    if( filterAmbiguousMethods( hi, firstElem ) )
    {
      return false;
    }

    if( elem == null )
    {
      return true;
    }

    if( filterIllegalEscapedCharDollars( hi, firstElem, elem ) )
    {
      return false;
    }

    if( filterCannotAssignToFinalIfJailbreak( hi, firstElem ) )
    {
      return false;
    }

    if( filterUnclosedComment( hi, firstElem ) )
    {
      return false;
    }

    if( filterOperatorCannotBeApplied( hi, elem, firstElem ) )
    {
      return false;
    }

    if( filterPrefixExprCannotBeApplied( hi, elem, firstElem ) ||
        filterPostfixExprCannotBeApplied( hi, elem, firstElem ) )
    {
      return false;
    }

    if( filterIncompatibleTypesWithCompoundAssignmentOperatorOverload( hi, elem, firstElem ) )
    {
      return false;
    }

    if( filterOperatorCannotBeAppliedToWithCompoundAssignmentOperatorOverload( hi, elem, firstElem ) )
    {
      return false;
    }

    if( filterOperatorCannotBeAppliedToWithBinaryOperatorOverload( hi, elem ) )
    {
      return false;
    }

    if( filterNotInitializedOnChainedAssignment( hi, elem ) )
    {
      return false;
    }

    // handle indexed operator overloading
    if( filterArrayTypeExpected( hi, elem, firstElem ) )
    {
      return false;
    }
    if( filterVariableExpected( hi, elem, firstElem ) )
    {
      return false;
    }
    if( filterIncompatibleTypesWithArrayAccess( hi, elem, firstElem ) )
    {
      return false;
    }

    if( filterAnyAnnoTypeError( hi, elem, firstElem ) )
    {
      return false;
    }

    if( filterIncompatibleReturnType( hi, elem, firstElem ) )
    {
      return false;
    }

    if( filterForeachExpressionErrors( hi, elem, firstElem ) )
    {
      return false;
    }

    if( filterInnerClassReferenceError( hi, elem, firstElem ) )
    {
      return false;
    }

    if( filterUsageOfApiNewerThanError( hi, elem, firstElem ) )
    {
      return false;
    }

    if( filterParamsClassErrors( hi, elem, firstElem ) )
    {
      return false;
    }

    if( filterMethodRefWithOptionalParams( hi, elem, firstElem ) )
    {
      return false;
    }

    if( filterCannotResolveMethodRefWithOptionalParams( hi, elem, firstElem ) )
    {
      return false;
    }

    if( filterIncompatibleTypesWithMethodRefWithOptionalParams( hi, elem, firstElem ) )
    {
      return false;
    }

    if( filterFieldIsNotInitializedInInterfaceError( hi, elem ) )
    {
      return false;
    }

    //##
    //## structural interface extensions cannot be added to the psiClass, so for now we suppress "incompatible type
    //## errors" or similar involving a structural interface extension :(
    //##
    Boolean x = acceptInterfaceError( hi, firstElem, elem );
    if( x != null )
    {
      return x;
    }

    return true;
  }

  private boolean filterTemplateUnnecessarySemicolon( HighlightInfo hi, PsiFile file )
  {
    String description = hi.getDescription();
    return (file instanceof ManTemplateJavaFile || !(file instanceof PsiJavaFileBaseImpl)) &&
            (description.contains( "Unnecessary semicolon" ) ||
             description.contains( "不必要的分号" ));
  }

  // Operator overloading: Filter warning messages like "Number objects are compared using '==', not 'equals()'"
  private boolean filterComparedUsingEquals( HighlightInfo hi, PsiFile file )
  {
    if( hi != null )
    {
      String description = hi.getDescription();
      if( description != null &&
        ((description.contains( "compared using '=='" ) ||
           description.contains( "compared using '!='" )) ||
         (description.contains( "使用 '==' 而不是" ) ||
           description.contains( "使用 '!=' 而不是" ))) )
      {
        PsiElement firstElem = file.findElementAt( hi.getStartOffset() );
        if( firstElem != null )
        {
          PsiElement parent = firstElem.getParent();
          if( parent instanceof PsiBinaryExpressionImpl )
          {
            PsiType type = ManJavaResolveCache.getTypeForOverloadedBinaryOperator( (PsiBinaryExpression)parent );
            return type != null;
          }
        }
      }
    }
    return false;
  }

  // Filter warning messages like "1 Xxx can be replaced with Xxx" where '1 Xxx' is a binding expression
  private boolean filterCanBeReplacedWith( HighlightInfo hi, PsiFile file )
  {
    if( hi != null )
    {
      String description = hi.getDescription();
      if( description != null && description.contains( "can be replaced with" ) ||
          description != null && description.contains( "可被替换为" ) )
      {
        PsiElement firstElem = file.findElementAt( hi.getStartOffset() );
        while( !(firstElem instanceof PsiBinaryExpressionImpl)  )
        {
          if( firstElem == null )
          {
            return false;
          }
          firstElem = firstElem.getParent();
        }

        // a null operator indicates a biding expression
        PsiElement child = ((PsiBinaryExpressionImpl)firstElem).findChildByRoleAsPsiElement( OPERATION_SIGN );
        return child == null;
      }
    }
    return false;
  }

  // Filter warning messages like "1 Xxx can be replaced with Xxx" where '1 Xxx' is a binding expression
  private boolean filterCastingStructuralInterfaceWarning( HighlightInfo hi, PsiFile file )
  {
    if( hi != null )
    {
      String description = hi.getDescription();
      if( description != null && (description.startsWith( "Casting '" ) || description.startsWith( "将 '" )) &&
        (description.endsWith( "will produce 'ClassCastException' for any non-null value" ) ||
         description.endsWith( "会为任意非 null 值生成 'ClassCastException'" )) )
      {
        PsiTypeElement typeElem = findTypeElement( file.findElementAt( hi.getStartOffset() ) );
        return isStructuralType( typeElem );
      }
    }
    return false;
  }

  // allow unary operator overload
  private boolean filterOperatorCannotBeApplied( HighlightInfo hi, PsiElement elem, PsiElement firstElem )
  {
    String description = hi.getDescription();
    return firstElem instanceof PsiJavaToken &&
           (((PsiJavaToken)firstElem).getTokenType() == JavaTokenType.MINUS ||
            ((PsiJavaToken)firstElem).getTokenType() == JavaTokenType.TILDE ||
            ((PsiJavaToken)firstElem).getTokenType() == JavaTokenType.EXCL) &&
           elem instanceof ManPsiPrefixExpressionImpl &&
           (description.contains( "Operator" ) && description.contains( "cannot be applied to" ) ||
            description.contains( "运算符" ) && description.contains( "不能应用于" )) &&
           ((ManPsiPrefixExpressionImpl)elem).getTypeForUnaryOverload() != null;
  }

  // allow unary inc/dec operator overload
  private boolean filterPrefixExprCannotBeApplied( HighlightInfo hi, PsiElement elem, PsiElement firstElem )
  {
    return elem instanceof ManPsiPrefixExpressionImpl &&
           (hi.getDescription().contains( "Operator '-' cannot be applied to" ) ||
            hi.getDescription().contains( "Operator '--' cannot be applied to" ) ||
            hi.getDescription().contains( "Operator '++' cannot be applied to" ) ||

            hi.getDescription().contains( "运算符 '-' 不能应用于" ) ||
            hi.getDescription().contains( "运算符 '--' 不能应用于" ) ||
            hi.getDescription().contains( "运算符 '++' 不能应用于" )) &&
           ((ManPsiPrefixExpressionImpl)elem).isOverloaded();
  }
  private boolean filterPostfixExprCannotBeApplied( HighlightInfo hi, PsiElement elem, PsiElement firstElem )
  {
    return isInOverloadPostfixExpr( elem ) &&
           (hi.getDescription().contains( "Operator '-' cannot be applied to" ) ||
            hi.getDescription().contains( "Operator '--' cannot be applied to" ) ||
            hi.getDescription().contains( "Operator '++' cannot be applied to" ) ||

            hi.getDescription().contains( "运算符 '-' 不能应用于" ) ||
            hi.getDescription().contains( "运算符 '--' 不能应用于" ) ||
            hi.getDescription().contains( "运算符 '++' 不能应用于" ));
  }

  private boolean isInOverloadPostfixExpr( PsiElement elem )
  {
    if( elem == null )
    {
      return false;
    }
    if( elem instanceof ManPsiPostfixExpressionImpl )
    {
      return ((ManPsiPostfixExpressionImpl)elem).isOverloaded();
    }
    return isInOverloadPostfixExpr( elem.getParent() );
  }

  // allow compound assignment operator overloading
  private boolean filterIncompatibleTypesWithCompoundAssignmentOperatorOverload( HighlightInfo hi, PsiElement elem, PsiElement firstElem )
  {
    return elem.getParent() instanceof PsiAssignmentExpressionImpl &&
           (hi.getDescription().contains( "Incompatible types" ) ||
            hi.getDescription().contains( "不兼容的类型" )) &&
           ManJavaResolveCache.getTypeForOverloadedBinaryOperator( (PsiExpression)elem.getParent() ) != null;
  }
  private boolean filterOperatorCannotBeAppliedToWithCompoundAssignmentOperatorOverload( HighlightInfo hi, PsiElement elem, PsiElement firstElem )
  {
    if( firstElem.getParent() instanceof PsiAssignmentExpressionImpl )
    {
      return (hi.getDescription().contains( "' cannot be applied to " ) ||  // eg. "Operator '+' cannot be applied to 'java.math.BigDecimal'"
              hi.getDescription().contains( "' 不能应用于 " )) &&  // eg. "运算符 '+' 不能应用于 'java.math.BigDecimal'"
              ManJavaResolveCache.getTypeForOverloadedBinaryOperator( (PsiExpression)firstElem.getParent() ) != null;
    }
    return false;
  }

  private boolean filterOperatorCannotBeAppliedToWithBinaryOperatorOverload( HighlightInfo hi, PsiElement elem )
  {
    PsiPolyadicExpression pexpr = getEnclosingPolyadicExpr(elem);
    if( pexpr != null )
    {
      return (hi.getDescription().contains( "' cannot be applied to " ) ||  // eg. "Operator '+' cannot be applied to 'java.math.BigDecimal'"
              hi.getDescription().contains( "' 不能应用于 " )) &&  // eg. "运算符 '+' 不能应用于 'java.math.BigDecimal'"
             checkPolyadicOperatorApplicable( pexpr );
    }
    return false;
  }

  private boolean filterNotInitializedOnChainedAssignment( HighlightInfo hi, PsiElement elem )
  {
    if( isChainedAssignment( elem ) )
    {
      return hi.getDescription().contains( " might not have been initialized" ) ||
             hi.getDescription().contains( "' 不能应用于 " ) ||

             hi.getDescription().startsWith( "Variable expected" ) ||
             hi.getDescription().startsWith( "应为变量" );
    }
    return false;
  }

  private boolean isChainedAssignment( PsiElement elem )
  {
    return elem.getParent() instanceof PsiAssignmentExpression parent &&
        parent.getParent() instanceof PsiAssignmentExpression;
  }

  private static PsiPolyadicExpression getEnclosingPolyadicExpr( PsiElement elem )
  {
    if( elem == null )
    {
      return null;
    }

    if( elem instanceof PsiPolyadicExpression e )
    {
      return e;
    }

    return getEnclosingPolyadicExpr( elem.getParent() );
  }

  private static boolean checkPolyadicOperatorApplicable( @NotNull PsiPolyadicExpression expression )
  {
    PsiExpression[] operands = expression.getOperands();

    PsiType lType = operands[0].getType();
    IElementType operationSign = expression.getOperationTokenType();
    for( int i = 1; i < operands.length; i++ )
    {
      PsiExpression operand = operands[i];
      PsiType rType = operand.getType();
      if( !TypeConversionUtil.isBinaryOperatorApplicable( operationSign, lType, rType, false ) )
      {
        if( expression instanceof PsiBinaryExpression &&
                ManJavaResolveCache.getTypeForOverloadedBinaryOperator( expression ) != null )
        {
          continue;
        }
        else if( isInsideBindingExpression( expression ) )
        {
          // filter errors on binding expressions because they report errors on the '*" operator, those are properly
          // reported in our MiscAnnotator
          continue;
        }
        PsiJavaToken token = expression.getTokenBeforeOperand( operand );
        assert token != null : expression;

        // the error is legit, operator is indeed invalid
        return false;
      }
      lType = TypeConversionUtil.calcTypeForBinaryExpression( lType, rType, operationSign, true );
    }

    // filter the error, it is a valid operator via overload
    return true;
  }

  private static boolean isInsideBindingExpression( PsiElement expression )
  {
    if( !(expression instanceof PsiBinaryExpression) )
    {
      return false;
    }

    if( ManJavaResolveCache.isBindingExpression( (PsiBinaryExpression)expression ) )
    {
      return true;
    }

    return isInsideBindingExpression( expression.getParent() );
  }

  // support indexed operator overloading
  private boolean filterArrayTypeExpected( HighlightInfo hi, PsiElement elem, PsiElement firstElem )
  {
    PsiArrayAccessExpressionImpl arrayAccess;
    return (arrayAccess = getArrayAccessExpression( elem )) != null &&
      (hi.getDescription().startsWith( "Array type expected" ) ||
       hi.getDescription().startsWith( "应为数组类型" )) &&
      arrayAccess.getIndexExpression() != null &&
      ManJavaResolveCache.getBinaryType( ManJavaResolveCache.INDEXED_GET,
        arrayAccess.getArrayExpression().getType(), arrayAccess.getIndexExpression().getType(), arrayAccess ) != null;
  }
  private boolean filterIncompatibleTypesWithArrayAccess( HighlightInfo hi, PsiElement elem, PsiElement firstElem )
  {
    return elem.getParent() instanceof PsiArrayAccessExpression &&
            (hi.getDescription().contains( "Incompatible types" ) ||
                    hi.getDescription().contains( "不兼容的类型" )) &&
            ((ManPsiArrayAccessExpressionImpl) elem.getParent()).getType() != null &&
            ((ManPsiArrayAccessExpressionImpl) elem.getParent()).getType().isValid();
  }

  private PsiArrayAccessExpressionImpl getArrayAccessExpression( PsiElement elem )
  {
    if( elem == null )
    {
      return null;
    }

    if( elem instanceof PsiArrayAccessExpressionImpl )
    {
      return (PsiArrayAccessExpressionImpl)elem;
    }

    return getArrayAccessExpression( elem.getParent() );
  }

  private boolean filterVariableExpected( HighlightInfo hi, PsiElement elem, PsiElement firstElem )
  {
    PsiArrayAccessExpressionImpl arrayAccess = null;
    for( PsiElement csr = getArrayAccessExpression( elem ); csr instanceof PsiArrayAccessExpressionImpl; csr = csr.getParent() )
    {
      // use outermost index expression e.g., matrix[x][y] = 6
      arrayAccess = (PsiArrayAccessExpressionImpl)csr;
    }
    return arrayAccess != null &&
      (hi.getDescription().startsWith( "Variable expected" ) ||
       hi.getDescription().contains( "variable expected on left" ) ||
       hi.getDescription().contains( "应为变量" )) &&
      arrayAccess.getIndexExpression() != null &&
      ManJavaResolveCache.getBinaryType( ManJavaResolveCache.INDEXED_SET,
        arrayAccess.getArrayExpression().getType(), arrayAccess.getIndexExpression().getType(), arrayAccess ) != null;
  }
  private boolean filterArrayIndexIsOutOfBounds( HighlightInfo hi, PsiFile file )
  {
    String description = hi.getDescription();
    if( description == null ||
        !description.startsWith( "Array index is out of bounds" ) &&
        !description.startsWith( "数组索引超出范围" ) )
    {
      return false;
    }

    PsiArrayAccessExpressionImpl arrayAccess = getArrayAccessExpression( file.findElementAt( hi.getStartOffset() ) );
    if( arrayAccess == null )
    {
      return false;
    }
    return arrayAccess.getIndexExpression() != null &&
      ManJavaResolveCache.getBinaryType( ManJavaResolveCache.INDEXED_GET,
        arrayAccess.getArrayExpression().getType(), arrayAccess.getIndexExpression().getType(), arrayAccess ) != null;
  }

  private boolean filterAnyAnnoTypeError( HighlightInfo hi, PsiElement elem, PsiElement firstElem )
  {
    // for use with properties e.g., @val(annos = @Foo) String name;

    return elem instanceof PsiAnnotation &&
      (hi.getDescription().startsWith( "Incompatible types" ) ||
       hi.getDescription().startsWith( "不兼容的类型" )) &&
      hi.getDescription().contains( manifold.rt.api.anno.any.class.getTypeName() );
  }

  private boolean filterUpdatedButNeverQueried( HighlightInfo hi, PsiFile file )
  {
    // for use with string templates when variable is referenced in the string

    PsiElement elem = file.findElementAt( hi.getStartOffset() );
    if( elem == null )
    {
      return false;
    }

    if( (hi.getDescription().contains( "updated, but never queried" ) || hi.getDescription().contains( "更新，但从未被查询" )) ||

        (hi.getDescription().contains( "changed" ) && hi.getDescription().contains( "is never used" )) || //todo: chinese

        (hi.getDescription().startsWith( "The value ") && hi.getDescription().endsWith( "is never used")) ) //todo: chinese
    {
      elem = resolveRef( elem ); // mainly for "is never used" cases
      if( elem == null )
      {
        return false;
      }
      ManStringLiteralTemplateUsageProvider finder = new ManStringLiteralTemplateUsageProvider();
      return finder.isImplicitUsage( elem );
    }

    return false;
  }

  @Nullable
  private static PsiElement resolveRef( PsiElement elem )
  {
    if( elem instanceof PsiIdentifier )
    {
      PsiElement parent = elem.getParent();
      if( parent instanceof PsiReferenceExpressionImpl )
      {
        elem = ((PsiReferenceExpressionImpl)parent).resolve();
        if( elem == null )
        {
          return null;
        }
      }
    }
    return elem;
  }

  private boolean filterIncompatibleReturnType( HighlightInfo hi, PsiElement elem, PsiElement firstElem )
  {
    // filter method override "incompatible return type" error involving 'auto'

    return elem.getText().equals( ManClassUtil.getShortClassName( ManAttr.AUTO_TYPE ) ) &&
      (hi.getDescription().contains( "incompatible return type" ) ||
       hi.getDescription().contains( "返回类型不兼容" ));
  }

  private boolean filterInnerClassReferenceError( HighlightInfo hi, PsiElement elem, PsiElement firstElem )
  {
    // filter "Non-static field 'x' cannot be referenced from a static context" when 'x' is a valid inner class

    String desc = hi.getDescription();
    if( elem instanceof PsiReferenceExpressionImpl )
    {
      if( desc.startsWith( "Non-static field" ) && desc.contains( "cannot be referenced from a static context" ) )
      {
        return isInnerClass( (PsiReferenceExpressionImpl)elem, firstElem );
      }
      else if( desc.contains( "Static method may be invoked on containing interface class only" ) ||
        desc.contains( "Expected class or package" ) )
      {
        PsiElement parent = elem.getParent().getParent();
        if( parent instanceof PsiReferenceExpression )
        {
          PsiElement ref = parent.getFirstChild();
          if( ref instanceof PsiReferenceExpression )
          {
            return isInnerClass( (PsiReferenceExpressionImpl)ref, ((PsiReferenceExpressionImpl)ref).getReferenceNameElement() );
          }
        }
      }
    }
    return false;
  }

  private static Pattern paramsClassPattern = Pattern.compile( "\\$([a-zA-Z_$][a-zA-Z_$0-9]*)_(_[a-zA-Z_$][a-zA-Z_$0-9]*)" );
  private boolean filterParamsClassErrors( HighlightInfo hi, PsiElement elem, PsiElement firstElem )
  {
    if( containedInTupleExpr( elem, elem ) )
    {
      if( hi.getDescription().contains( "<lambda parameter>" ) )
      {
        // bogus error wrt lambda arg to optional params method
        return true;
      }

      // pattern for matching manifold-params generated params class names such as $mymethodname__param1_param2.
      // basically, filtering out error messages concerning params method bc we do error checking on args wrt original
      // user-defined method, not generated one
      Matcher m = paramsClassPattern.matcher( hi.getDescription() );
      return m.find();
    }

    // allow for @Override on opt params method if it has at least on telescoping method that that overrides
    if( elem instanceof PsiAnnotation &&
      Override.class.getTypeName().equals( ((PsiAnnotation)elem).getQualifiedName() ) )
    {
      PsiMethod enclosingMethod = RefactoringUtil.getEnclosingMethod( elem );
      if( enclosingMethod != null && ParamsMaker.hasOptionalParams( enclosingMethod ) )
      {
        PsiClass psiClass = enclosingMethod.getContainingClass();
        if( psiClass != null )
        {
          // opt params method has at least one telescoping overload that overrides a super method
          return psiClass.getMethods().stream()
            .anyMatch( m -> m instanceof ManExtensionMethodBuilder manMeth &&
              manMeth.getTargetMethod().equals( enclosingMethod ) &&
              !manMeth.findSuperMethods().isEmpty() );
        }
      }
    }

    return false;
  }

  /**
   * Filter "Bad return type in method reference" errors when the method reference targets a method
   * with optional parameters. In this case, the method reference is valid because Manifold generates
   * telescoping methods that allow the method to be called with fewer arguments.
   */
  private boolean filterMethodRefWithOptionalParams( HighlightInfo hi, PsiElement elem, PsiElement firstElem )
  {
    String description = hi.getDescription();
    if( description == null )
    {
      return false;
    }

    // Check for "Bad return type in method reference" error
    if( !description.contains( "Bad return type in method reference" ) &&
        !description.contains( "方法引用中的返回类型错误" ) )
    {
      return false;
    }

    // Find the method reference expression
    PsiElement methodRefElem = findMethodReferenceExpression( elem );

    // Resolve the method reference to get the target method. Note: resolve() returns the Manifold-generated
    // telescoping method (which has only the required params), not the original optional-params method.
    return methodRefElem instanceof PsiMethodReferenceExpression methodRef
        && methodRef.resolve() instanceof ManExtensionMethodBuilder;
  }

  private PsiElement findMethodReferenceExpression( PsiElement elem )
  {
    PsiElement csr = elem;
    while( csr != null )
    {
      if( csr instanceof PsiMethodReferenceExpression )
      {
        return csr;
      }
      csr = csr.getParent();
    }
    return null;
  }

  /**
   * Filter "Cannot resolve method" errors when the method reference targets a method or constructor with
   * optional parameters. In this case, IntelliJ fails to resolve the method reference (resolve() returns null)
   * because it does not see a matching telescoping method, even though the reference is valid since Manifold
   * generates telescoping methods that allow the method to be called with fewer arguments.
   *
   * <p>Unlike {@link #filterMethodRefWithOptionalParams}, which handles the "Bad return type in method reference"
   * case where resolve() returns the generated telescoping method, this handles the case where resolution fails
   * entirely. Since resolve() returns null, we locate the target method/constructor by name and check whether it
   * has optional parameters, so that genuine "Cannot resolve method" errors are still reported.
   */
  private boolean filterCannotResolveMethodRefWithOptionalParams( HighlightInfo hi, PsiElement elem, PsiElement firstElem )
  {
    String description = hi.getDescription();
    if( description == null )
    {
      return false;
    }

    // Check for "Cannot resolve method" error
    if( !description.startsWith( "Cannot resolve method" ) &&
        !description.startsWith( "无法解析方法" ) )
    {
      return false;
    }

    // Find the method reference expression
    PsiElement methodRefElem = findMethodReferenceExpression( elem );
    if( !(methodRefElem instanceof PsiMethodReferenceExpression methodRef) )
    {
      return false;
    }

    // If the reference resolves normally, it is not a resolution failure and should not be filtered here
    if( methodRef.resolve() != null )
    {
      return false;
    }

    // Determine the target method/constructor and check whether it has optional parameters
    PsiMethod targetMethod = resolveMethodRefTarget( methodRef );
    return targetMethod != null && ParamsMaker.hasOptionalParams( targetMethod );
  }

  /**
   * Resolves the target method or constructor of a method reference expression by name, without relying on
   * {@link PsiMethodReferenceExpression#resolve()} (which returns null when resolution fails).
   *
   * <p>For a constructor reference such as {@code Foo::new}, the reference name is {@code new} and the qualifier
   * resolves to the target class. For a method reference such as {@code bar::process} or {@code Foo::staticMethod},
   * the reference name is the method name and the qualifier identifies the receiver/type.
   */
  private @Nullable PsiMethod resolveMethodRefTarget( PsiMethodReferenceExpression methodRef )
  {
    // PsiMethodReferenceExpression extends PsiReferenceExpression, so the reference name and qualifier
    // are accessed directly on the method reference expression
    String methodName = methodRef.getReferenceName();
    if( methodName == null )
    {
      return null;
    }

    PsiExpression qualifier = methodRef.getQualifierExpression();
    if( qualifier == null )
    {
      // unqualified reference (e.g. within the same class); cannot reliably determine the target
      return null;
    }

    // Determine the target class from the qualifier. For a constructor reference, the qualifier is a reference
    // to a class (not an expression with an inferred type), so getType() returns null
    // and we must resolve the qualifier reference directly to a PsiClass. For an instance/method reference such
    // as bar::process, the qualifier has a type, so we resolve the class from that type.
    PsiClass targetClass = null;
    PsiType qualifierType = qualifier.getType();
    if( qualifierType != null )
    {
      targetClass = PsiUtil.resolveClassInType( qualifierType );
    }
    if( targetClass == null && qualifier instanceof PsiReferenceExpression qualifierRef )
    {
      PsiElement resolved = qualifierRef.resolve();
      if( resolved instanceof PsiClass resolvedClass )
      {
        targetClass = resolvedClass;
      }
    }
    if( targetClass == null )
    {
      return null;
    }

    if( "new".equals( methodName ) )
    {
      // constructor reference: find a constructor of the target class with optional parameters
      for( PsiMethod ctor : targetClass.getConstructors() )
      {
        if( ParamsMaker.hasOptionalParams( ctor ) )
        {
          return ctor;
        }
      }
      return null;
    }

    // method reference: find a method with the given name that has optional parameters
    for( PsiMethod method : targetClass.findMethodsByName( methodName, true ) )
    {
      if( ParamsMaker.hasOptionalParams( method ) )
      {
        return method;
      }
    }
    return null;
  }

  /**
   * Filter "Incompatible types" errors where the found type is a method reference that targets a method or
   * constructor with optional parameters. In this case, IntelliJ cannot convert the method reference to the
   * target functional interface (because it does not see a matching telescoping method), so it reports the
   * assignment as an incompatible-types error, e.g.:
   *
   * <pre>Incompatible types. Found: '&lt;method reference&gt;', required: 'java.util.function.BiFunction&lt;...&gt;'</pre>
   *
   * <p>The distinguishing marker is the {@code Found: '<method reference>'} portion of the message, which only
   * appears when the expression is a method reference. We only suppress the error when the method reference's
   * target actually has optional parameters, so genuine incompatible-types errors are still reported.
   */
  private boolean filterIncompatibleTypesWithMethodRefWithOptionalParams( HighlightInfo hi, PsiElement elem, PsiElement firstElem )
  {
    String description = hi.getDescription();
    if( description == null )
    {
      return false;
    }

    // Check for "Incompatible types" error involving a method reference
    if( !(description.contains( "Incompatible types" ) || description.contains( "不兼容的类型" )) ||
        !description.contains( "<method reference>" ) )
    {
      return false;
    }

    // Find the method reference expression
    PsiElement methodRefElem = findMethodReferenceExpression( elem );
    if( !(methodRefElem instanceof PsiMethodReferenceExpression methodRef) )
    {
      return false;
    }

    // Determine the target method/constructor and check whether it has optional parameters
    PsiMethod targetMethod = resolveMethodRefTarget( methodRef );
    return targetMethod != null && ParamsMaker.hasOptionalParams( targetMethod );
  }

  private boolean filterFieldIsNotInitializedInInterfaceError( HighlightInfo hi, PsiElement elem )
  {
    PsiField psiField = getPsiField( elem );
    if( psiField == null )
    {
      return false;
    }
    return descriptionStartsAndEndsWith( hi, "Field '", "' might not have been initialized")
           && isElementInInterface( elem ) && hasPropertyAnnotation( psiField );
  }

  private boolean filterLinkFieldIsNeverUsedError( HighlightInfo hi, PsiElement elem )
  {
    PsiField psiField = getPsiField( elem );
    if( psiField == null )
    {
      return false;
    }

    return (descriptionStartsAndEndsWith( hi, "Private field ", " is never used" ) ||
            hi.getDescription().equals( "Field can be converted to a local variable" ) ||
            descriptionStartsAndEndsWith( hi, "Private field ", " is assigned but never accessed" )) &&
           psiField.hasAnnotation( link.class.getTypeName() );
  }

  // suppress the warning for `((A)this).foo()` when foo() may be defined in multiple interfaces of a part's delegation surface
  private boolean filterCastingThisIsRedundant( HighlightInfo hi, PsiElement elem )
  {
    if( descriptionStartsAndEndsWith( hi, "Casting 'this' to ", " is redundant" ) )
    {
      PsiClass containingClass = PsiUtil.getContainingClass( elem );
      return containingClass != null && containingClass.hasAnnotation( part.class.getTypeName() );
    }
    return false;
  }

  private boolean filterFieldIsNeverUsed( HighlightInfo hi, @Nullable PsiElement elem )
  {
    if( elem == null || !descriptionStartsAndEndsWith( hi, "Field '", "' is never used" ) )
    {
      return false;
    }
    PsiField psiField = getPsiField( elem );
    if( psiField == null )
    {
      return false;
    }
    return hasPropertyAnnotation( psiField ) && hasAnnotation( psiField, override.class );
  }

  private boolean filterNullMarkedFieldInitializationWarning( HighlightInfo hi, @Nullable PsiElement elem )
  {
    PsiField psiField = getPsiField( elem );
    if( psiField == null )
    {
      return false;
    }
    return elem != null && hi.getDescription().equals( "@NullMarked fields must be initialized" )
           && isElementInInterface( elem ) && hasPropertyAnnotation( psiField );
  }

  private boolean filterSynchronizationOnPropertyFieldWarning( HighlightInfo hi, @Nullable PsiElement elem )
  {
    if( elem == null || !hi.getDescription().startsWith( "Synchronization on a non-final field '" ) )
    {
      return false;
    }
    PsiReferenceExpression reference = PsiTreeUtil.getParentOfType( elem, PsiReferenceExpression.class );
    if( reference == null )
    {
      return false;
    }
    PsiElement resolved = reference.resolve();
    if( !(resolved instanceof PsiField field) )
    {
      return false;
    }
    return hasAnnotation( field, val.class ) || hasAnnotation( field, get.class );
  }

  private boolean descriptionStartsAndEndsWith( HighlightInfo hi, String start, String end )
  {
    return hi.getDescription().startsWith( start ) && hi.getDescription().endsWith( end );
  }

  private boolean isElementInInterface( PsiElement element )
  {
    PsiClass psiClass = PsiTreeUtil.getParentOfType( element, PsiClass.class );
    return psiClass != null && psiClass.isInterface();
  }

  private @Nullable PsiField getPsiField( PsiElement elem )
  {
    PsiElement element = elem;
    while( element != null && !( element instanceof PsiField) )
    {
      element = element.getParent();
    }
    return (PsiField) element;
  }

  private boolean hasAnnotation( @Nullable PsiField field, Class<?> annoType )
  {
    return field != null && Arrays.stream( field.getAnnotations() )
      .anyMatch( anno -> annoType.getTypeName().equals( anno.getQualifiedName() ) );
  }

  private boolean hasPropertyAnnotation( PsiField field )
  {
    return Arrays.stream( field.getAnnotations() ).anyMatch( this::isPropertyAnnotation );
  }

  private boolean isPropertyAnnotation( PsiAnnotation anno )
  {
    return PROPERTY_ANNO_FQNS.contains( anno.getQualifiedName() );
  }

  private static boolean containedInTupleExpr( PsiElement origin, PsiElement elem )
  {
    if( elem == null )
    {
      return false;
    }
    if( elem instanceof ManPsiTupleExpression )
    {
      return elem.getTextRange().contains( origin.getTextRange() );
    }
    return containedInTupleExpr( origin, elem.getParent() );
  }

  private boolean filterUsageOfApiNewerThanError( HighlightInfo hi, PsiElement elem, PsiElement firstElem )
  {
    // filter "Usage of API..." error when `--release` version is older than API version and where the method call is an extension method

    if( hi.getDescription().startsWith( "Usage of API documented as" ) && elem instanceof PsiReferenceExpression ref )
    {
      PsiElement methodCall = ref.resolve();
      // the extension method supersedes the API in this case
      return methodCall instanceof ManExtensionMethodBuilder;
    }
    return false;
  }

  private static boolean isInnerClass( PsiReferenceExpressionImpl elem, PsiElement firstElem )
  {
    PsiReferenceExpressionImpl refExpr = elem;
    PsiElement qualifier = refExpr.getQualifier();
    if( qualifier instanceof PsiReferenceExpression )
    {
      PsiReference ref = refExpr.getQualifier().getReference();
      if( ref != null )
      {
        PsiElement qualRef = ref.resolve();
        if( qualRef instanceof PsiClass )
        {
          for( PsiClass innerClass : ((PsiClass)qualRef).getInnerClasses() )
          {
            String typeName = innerClass.getName();
            if( typeName != null && typeName.equals( firstElem.getText() ) )
            {
              // ref is inner class
              return true;
            }
          }
        }
      }
    }
    return false;
  }

  private boolean filterForeachExpressionErrors( HighlightInfo hi, PsiElement elem, PsiElement firstElem )
  {
    if( !hi.getDescription().contains( "foreach not applicable to type" ) &&
        !hi.getDescription().contains( "oreach 不适用于类型" ) )
    {
      return false;
    }

    PsiForeachStatement foreachStmt = getForeachStmt( elem );
    if( foreachStmt != null )
    {
      PsiExpression expr = foreachStmt.getIteratedValue();
      if( expr.getType() instanceof PsiClassReferenceType refType )
      {
        PsiClass psiClass = refType.resolve();
        if( psiClass != null )
        {
          for( PsiMethod m: psiClass.findMethodsByName( "iterator", true ) )
          {
            if( !m.hasParameters() && m.getReturnType() != null )
            {
              //## todo: determine the parameterized return type and match it against the foreach stmt's var type
              return true;
            }
          }
        }
      }
    }
    return false;
  }

  private PsiForeachStatement getForeachStmt( PsiElement elem )
  {
    if( elem == null )
    {
      return null;
    }
    if( elem instanceof PsiForeachStatement )
    {
      return (PsiForeachStatement)elem;
    }
    return getForeachStmt( elem.getParent() );
  }

  private boolean filterUnclosedComment( HighlightInfo hi, PsiElement firstElem )
  {
    // Preprocessor directives mask away text source in the lexer as comment tokens, obviously these will not
    // be closed with a normal comment terminator such as '*/'
    return firstElem instanceof PsiComment &&
           firstElem.getText().startsWith( "#" );
  }

  private boolean filterUnhandledCheckedExceptions( @NotNull HighlightInfo hi, @Nullable PsiFile file )
  {
    // Note the message can be singular or plural e.g., "Unhandled exception[s]:"
    if( hi.getDescription().contains( "Unhandled exception" ) ||
        hi.getDescription().contains( "未处理的异常" ) || hi.getDescription().contains( "未处理 异常" ) )
    {
      Module fileModule = ManProject.getIjModule( file );
      if( fileModule != null )
      {
        ManModule manModule = ManProject.getModule( fileModule );
        return manModule.isExceptionsEnabled();
      }
    }
    return false;
  }

  private boolean filterCallToToStringOnArray( @NotNull HighlightInfo hi, @Nullable PsiFile file )
  {
    if( hi.getDescription().contains( "Call to 'toString()' on array" ) )
    {
      Module fileModule = ManProject.getIjModule( file );
      if( fileModule != null )
      {
        ManModule manModule = ManProject.getModule( fileModule );
        return manModule.isExtEnabled();
      }
    }
    return false;
  }

  private boolean filterCannotAssignToFinalIfJailbreak( HighlightInfo hi, PsiElement firstElem )
  {
    if( !hi.getDescription().startsWith( "Cannot assign a value to final variable" ) &&
        !hi.getDescription().startsWith( "无法将值赋给 final 变量" ) )
    {
      return false;
    }

    PsiElement parent = firstElem.getParent();
    PsiType type = null;
    if( parent instanceof PsiReferenceExpression )
    {
      type = ((PsiReferenceExpression)parent).getType();
    }
    return type != null && type.findAnnotation( Jailbreak.class.getTypeName() ) != null;
  }

  private boolean filterAmbiguousMethods( HighlightInfo hi, PsiElement elem )
  {
    if( !hi.getDescription().startsWith( "Ambiguous method call" ) &&
        !hi.getDescription().startsWith( "方法调用不明确" ) )
    {
      return false;
    }

    while( !(elem instanceof PsiMethodCallExpression) )
    {
      elem = elem.getParent();
      if( elem == null )
      {
        return false;
      }
    }

    PsiReferenceExpression methodExpression = ((PsiMethodCallExpression)elem).getMethodExpression();
    JavaResolveResult[] javaResolveResults = methodExpression.multiResolve( false );
    for( JavaResolveResult result: javaResolveResults )
    {
      if( result instanceof MethodCandidateInfo )
      {
        PsiElement psiMethod = result.getElement();
        if( psiMethod instanceof ManLightMethodBuilder )
        {
          return true;
        }
      }
    }
    return false;
  }

  private boolean filterIllegalEscapedCharDollars( @NotNull HighlightInfo hi, PsiElement firstElem, PsiElement elem )
  {
    return firstElem instanceof PsiJavaToken &&
           ((PsiJavaToken)firstElem).getTokenType() == JavaTokenType.STRING_LITERAL &&
           (hi.getDescription().contains( "Illegal escape character" ) ||
            hi.getDescription().contains( "字符串文字中的非法转义字符" )) &&
           elem.getText().contains( "\\$" );
  }

  @Nullable
  private Boolean acceptInterfaceError( @NotNull HighlightInfo hi, PsiElement firstElem, PsiElement elem )
  {
    if( elem instanceof PsiTypeCastExpression )
    {
      PsiTypeElement castType = ((PsiTypeCastExpression)elem).getCastType();
      if( isStructuralType( castType ) )
      {
//        if( TypeUtil.isStructurallyAssignable( castType.getType(), ((PsiTypeCastExpression)elem).getType(), false ) )
//        {
        // ignore incompatible cast type involving structure
        return false;
//        }
      }
    }
    else if( isTypeParameterStructural( hi, firstElem ) )
    {
      return false;
    }
    else if( firstElem instanceof PsiIdentifier )
    {
      PsiTypeElement lhsType = findTypeElement( firstElem );
      if( isStructuralType( lhsType ) )
      {
        PsiType initType = findInitializerType( firstElem );
        if( initType != null )
        {
//          if( TypeUtil.isStructurallyAssignable( lhsType.getType(), initType, false ) )
//          {
            // ignore incompatible type in assignment involving structure
            return false;
//          }
        }
      }
    }
    else if( hi.getDescription().contains( "cannot be applied to" ) ||
             hi.getDescription().contains( "不能应用于" ) )
    {
      PsiMethodCallExpression methodCall = findMethodCall( firstElem );
      if( methodCall != null )
      {
        PsiMethod psiMethod = methodCall.resolveMethod();
        if( psiMethod != null )
        {
          PsiParameter[] parameters = psiMethod.getParameterList().getParameters();
          PsiType[] argTypes = methodCall.getArgumentList().getExpressionTypes();
          for( int i = 0; i < parameters.length; i++ )
          {
            PsiParameter param = parameters[i];
            if( argTypes.length <= i )
            {
              return true;
            }
            if( !isStructuralType( param.getTypeElement() ) )
            {
              if( argTypes[i] == null || !param.getType().isAssignableFrom( argTypes[i] ) )
              {
                return true;
              }
            }
//            else
//            {
//              boolean nominal = false;//typeExtensionNominallyExtends( methodCall.getArgumentList().getExpressionTypes()[i], param.getTypeElement() );
//              if( !TypeUtil.isStructurallyAssignable( param.getType(), methodCall.getArgumentList().getExpressionTypes()[i], !nominal ) )
//              {
//                return true;
//              }
//            }
          }
          return true;
        }
      }
    }
    return null;
  }

  private boolean isTypeParameterStructural( @NotNull HighlightInfo hi, PsiElement firstElem )
  {
    if( firstElem == null )
    {
      return false;
    }

    String prefix = "is not within its bound; should ";
    int iPrefix = hi.getDescription().indexOf( prefix );
    if( iPrefix < 0 )
    {
      return false;
    }

    String fqn = hi.getDescription().substring( iPrefix + prefix.length() );
    fqn = fqn.substring( fqn.indexOf( '\'' ) + 1, fqn.lastIndexOf( '\'' ) );
    int iAngle = fqn.indexOf( '<' );
    if( iAngle > 0 )
    {
      fqn = fqn.substring( 0, iAngle );
    }
    // punting on generics for now, using just raw types (waiting patiently for jetbrains to add interfaces as augments...)
    PsiClass iface = JavaPsiFacade.getInstance( firstElem.getProject() ).findClass( fqn, GlobalSearchScope.allScope( firstElem.getProject() ) );
    //PsiReferenceExpression expr = (PsiReferenceExpression)PsiElementFactory.SERVICE.getInstance( firstElem.getProject() ).createExpressionFromText( fqn, firstElem );
    return isExtendedWithInterface( firstElem, iface );
  }

  private boolean isExtendedWithInterface( PsiElement firstElem, PsiClass iface )
  {
    if( iface == null || !ManPsiUtil.isStructuralInterface( iface ) )
    {
      return false;
    }

    PsiTypeElement typeElement = findTypeElement( firstElem );
    if( typeElement == null )
    {
      return false;
    }

    PsiType elemType = typeElement.getType();
    PsiClass psiClass = PsiUtil.resolveClassInType( elemType );
    if( psiClass == null )
    {
      while( elemType instanceof PsiCapturedWildcardType )
      {
        elemType = ((PsiCapturedWildcardType)elemType).getWildcard();
      }

      if( elemType instanceof PsiWildcardType )
      {
        PsiType bound = ((PsiWildcardType)elemType).getBound();
        if( bound == null )
        {
          bound = PsiType.getJavaLangObject( firstElem.getManager(), firstElem.getResolveScope() );
        }
        psiClass = PsiUtil.resolveClassInType( bound );
      }

      if( psiClass == null )
      {
        return false;
      }
    }

    return isExtendedWithInterface( psiClass, iface );
  }

  /**
   * This method checks if the given psiClass or anything in its hierarchy is extended with the structural iface
   * via the KEY_MAN_INTERFACE_EXTENSIONS user data, which is added during augmentation as a hack to provide info
   * about extension interfaces.
   */
  private boolean isExtendedWithInterface( PsiClass psiClass, PsiClass psiInterface )
  {
    if( psiClass == null )
    {
      return false;
    }

    psiClass.getMethods(); // force the ManAugmentProvider to add the KEY_MAN_INTERFACE_EXTENSIONS data, if it hasn't yet
    List<String> ifaceExtenions = psiClass.getUserData( KEY_MAN_INTERFACE_EXTENSIONS );
    if( ifaceExtenions == null || ifaceExtenions.isEmpty() )
    {
      return false;
    }

    Project project = psiClass.getProject();
    PsiClassType typeIface = JavaPsiFacade.getInstance( project ).getElementFactory().createType( psiInterface );

    for( String fqnExt: ifaceExtenions )
    {
      PsiClass psiExt = JavaPsiFacade.getInstance( project ).findClass( fqnExt, GlobalSearchScope.allScope( project ) );
      if( psiExt != null )
      {
        PsiClassType typeExt = JavaPsiFacade.getInstance( project ).getElementFactory().createType( psiExt );
        if( typeIface.isAssignableFrom( typeExt ) )
        {
          return true;
        }
      }
    }

    for( PsiClassType extendsType: psiClass.getExtendsListTypes() )
    {
      PsiClass extendsPsi = extendsType.resolve();
      if( isExtendedWithInterface( extendsPsi, psiInterface ) )
      {
        return true;
      }
    }
    for( PsiClassType implementsType: psiClass.getImplementsListTypes() )
    {
      PsiClass implementsPsi = implementsType.resolve();
      if( isExtendedWithInterface( implementsPsi, psiInterface ) )
      {
        return true;
      }
    }
    return false;
  }

  private boolean isInvalidStaticMethodOnInterface( HighlightInfo hi )
  {
    return hi.getDescription().contains( "Static method may be invoked on containing interface class only" );
  }

  private PsiType findInitializerType( PsiElement firstElem )
  {
    PsiElement csr = firstElem;
    while( csr != null && !(csr instanceof PsiLocalVariableImpl) )
    {
      csr = csr.getParent();
    }
    if( csr != null )
    {
      PsiExpression initializer = ((PsiLocalVariableImpl)csr).getInitializer();
      return initializer == null ? null : initializer.getType();
    }
    return null;
  }

//## todo: implementing this is not efficient to say the least, so for now we will always check for structural assignability
//  private boolean typeExtensionNominallyExtends( PsiType psiType, PsiTypeElement typeElement )
//  {
//    if( !(psiType instanceof PsiClassType) )
//    {
//      return false;
//    }
//
//    PsiClassType rawType = ((PsiClassType)psiType).rawType();
//    rawType.getSuperTypes()
//    ManModule module = ManProject.getModule( typeElement );
//    for( ITypeManifold sp : module.getTypeManifolds() )
//    {
//      if( sp.getContributorKind() == Supplemental )
//      {
//
//      }
//    }
//  }

//  private int findArgPos( PsiMethodCallExpression methodCall, PsiElement firstElem )
//  {
//    PsiExpression[] args = methodCall.getArgumentList().getExpressions();
//    for( int i = 0; i < args.length; i++ )
//    {
//      PsiExpression arg = args[i];
//      PsiElement csr = firstElem;
//      while( csr != null && csr != firstElem )
//      {
//        csr = csr.getParent();
//      }
//      if( csr == firstElem )
//      {
//        return i;
//      }
//    }
//    throw new IllegalStateException();
//  }

  private boolean isStructuralType( PsiTypeElement typeElem )
  {
    if( typeElem != null )
    {
      PsiClass psiClass = PsiUtil.resolveClassInType( typeElem.getType() );
      if( psiClass == null )
      {
        return false;
      }
      return ExtensionClassAnnotator.isStructuralInterface( psiClass );
    }
    return false;
  }

  private PsiTypeElement findTypeElement( PsiElement elem )
  {
    PsiElement csr = elem;
    while( csr != null && !(csr instanceof PsiTypeElement) )
    {
      csr = csr.getParent();
    }
    return (PsiTypeElement)csr;
  }

  private PsiMethodCallExpression findMethodCall( PsiElement elem )
  {
    PsiElement csr = elem;
    while( csr != null && !(csr instanceof PsiMethodCallExpression) )
    {
      csr = csr.getParent();
    }
    return (PsiMethodCallExpression)csr;
  }
}
