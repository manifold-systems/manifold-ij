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

import com.intellij.codeInsight.daemon.impl.analysis.JavaHighlightUtil;
import com.intellij.lang.annotation.AnnotationHolder;
import com.intellij.lang.annotation.Annotator;
import com.intellij.lang.annotation.HighlightSeverity;
import com.intellij.psi.*;
import com.intellij.psi.util.TypeConversionUtil;
import manifold.ij.core.ManModule;
import manifold.ij.core.ManProject;
import manifold.ij.extensions.highlightInfoFilter.EnumRecordStyleFilter;
import manifold.ij.extensions.highlightInfoFilter.EnumRecordStyleFilter.RecordStyleParams;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Annotator that reports type mismatches on enum constant arguments in record-style enums.
 *
 * <p>When a record-style enum declares parameters like {@code enum Day(int dayOfTheWeek, String value)},
 * and an enum constant passes arguments of incorrect types (e.g. {@code MONDAY("notAnInt", "Mon")}),
 * this annotator reports a proper error message pointing to the specific argument with the field name,
 * e.g. "Argument type mismatch: expected 'int' for parameter 'dayOfTheWeek', found 'String'".
 *
 * <p>The "Expected no arguments but found N" error from the IDE is suppressed by
 * {@link EnumRecordStyleFilter#filterEnumConstantArgsError}, and this annotator provides the
 * correct type-checking error instead. The IDE error is misleading because it suggests the enum
 * constructor takes no arguments, but the real issue (if any) is a type mismatch.
 *
 * @see EnumRecordStyleFilter
 */
public class EnumRecordStyleAnnotator implements Annotator
{
  @Override
  public void annotate( @NotNull PsiElement element, @NotNull AnnotationHolder holder )
  {
    if( !ManProject.isManifoldInUse( element ) )
    {
      return;
    }

    if( !isEnumEnabled( element ) )
    {
      return;
    }

    checkEnumConstantArgs( element, holder );
  }

  /**
   * Checks enum constant arguments against the declared record-style parameter types.
   * Reports a type mismatch error on the specific argument that doesn't match.
   */
  private void checkEnumConstantArgs( @NotNull PsiElement element, @NotNull AnnotationHolder holder )
  {
    if( !(element instanceof PsiEnumConstant enumConstant) )
    {
      return;
    }

    PsiClass enumClass = enumConstant.getContainingClass();
    if( enumClass == null || !enumClass.isEnum() )
    {
      return;
    }

    // Get the record-style parameters from the enum declaration
    RecordStyleParams recordParams = getEnumRecordStyleParams( enumClass );
    if( recordParams == null )
    {
      // not a record-style enum, nothing to check
      return;
    }

    PsiExpressionList argList = enumConstant.getArgumentList();
    if( argList == null )
    {
      return;
    }

    PsiExpression[] args = argList.getExpressions();

    // Only check when argument count matches — count mismatches are handled differently
    if( args.length != recordParams.getParametersCount() )
    {
      return;
    }

    // Check each argument against its corresponding parameter type
    for( int i = 0; i < args.length; i++ )
    {
      PsiExpression arg = args[i];
      PsiType argType = arg.getType();
      PsiType paramType = recordParams.getParameterType( i );
      String paramName = recordParams.getParameterName( i );

      if( paramType == null || paramName == null )
      {
        continue;
      }

      // Check if the argument type is compatible with the parameter type
      if( !isTypeCompatible( paramType, argType ) )
      {
        String message = String.format(
          "Argument type mismatch: expected '%s' for parameter '%s', found '%s'",
          JavaHighlightUtil.formatType( paramType ),
          paramName,
          argType != null ? JavaHighlightUtil.formatType( argType ) : "unknown"
        );

        holder.newAnnotation( HighlightSeverity.ERROR, message )
          .range( arg )
          .create();
      }
    }
  }

  /**
   * Returns {@code true} if a value of type {@code argType} can be assigned to a parameter
   * of type {@code paramType}. Uses {@link TypeConversionUtil#isAssignable}, which accounts
   * for boxing, unboxing, and widening conversions.
   */
  private static boolean isTypeCompatible( @NotNull PsiType paramType, @Nullable PsiType argType )
  {
    if( argType == null )
    {
      return false;
    }
    return TypeConversionUtil.isAssignable( paramType, argType );
  }

  /**
   * Returns the record-style parameter list of an enum declaration.
   * Delegates to {@link EnumRecordStyleFilter} for the actual parsing logic.
   */
  @Nullable
  private static RecordStyleParams getEnumRecordStyleParams( @Nullable PsiClass enumClass )
  {
    return EnumRecordStyleFilter.getEnumRecordStyleParams( enumClass );
  }

  private static boolean isEnumEnabled( PsiElement element )
  {
    ManModule module = ManProject.getModule( element );
    return module != null && module.isEnumEnabled();
  }
}