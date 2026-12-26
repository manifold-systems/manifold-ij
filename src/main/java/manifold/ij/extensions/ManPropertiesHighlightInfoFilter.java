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
import com.intellij.lang.java.JavaLanguage;
import com.intellij.psi.*;
import com.intellij.psi.impl.light.LightRecordMember;
import manifold.ext.props.rt.api.get;
import manifold.ext.props.rt.api.set;
import manifold.ext.props.rt.api.val;
import manifold.ext.props.rt.api.var;
import manifold.ij.core.ManModule;
import manifold.ij.core.ManProject;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.annotation.Annotation;
import java.util.Arrays;


/**
 * Suppress errors around properties that are not really errors
 */
public class ManPropertiesHighlightInfoFilter implements HighlightInfoFilter
{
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

    if( !(file.getLanguage() instanceof JavaLanguage) )
    {
      return true;
    }

    ManModule module = ManProject.getModule( file );
    if( module != null && !module.isPropertiesEnabled() )
    {
      // project/module not using properties
      return true;
    }

    if( hi.getDescription() == null )
    {
      return true;
    }

    PsiElement firstElem = file.findElementAt( hi.getStartOffset() );
    if( firstElem == null )
    {
      return true;
    }

    PsiElement parent = firstElem.getParent();
    if( parent == null )
    {
      return true;
    }

    if( filterIllegalReferenceTo_var( hi ) )
    {
      return false;
    }

    if( filterAbstractError( hi, firstElem ) )
    {
      return false;
    }

    if( filterFinalError( hi, firstElem ) )
    {
      return false;
    }

    //noinspection RedundantIfStatement
    if( filterCannotAssignToFinalError( hi, firstElem ) )
    {
      return false;
    }

    if( filterRecordComponentPrivateAccess( hi, firstElem ) )
    {
      return false;
    }

    if( filterNonFinalFieldInEnumForVal( hi, firstElem ) )
    {
      return false;
    }

    return true;
  }

  /**
   * Filter errors on method references that target properties (e.g., {@code Person::name} where {@code name}
   * is a property field).
   */
  private boolean filterMethodRefToProperty( HighlightInfo hi, PsiElement firstElem )
  {
    String msg = hi.getDescription();
    if( msg == null )
    {
      return false;
    }

    // Filter errors like:
    // - "Cannot resolve method 'name'"
    // - "Cannot resolve symbol 'name'"
    // - "cannot be applied to"
    // - "No compile-time declaration for the method reference is found"
    // - "Incompatible types" (when method ref target doesn't match expected functional interface)
    // - "Method reference is not applicable" or similar
    if( !(msg.contains( "Cannot resolve method" ) ||
          msg.contains( "Cannot resolve symbol" ) ||
          msg.contains( "无法解析方法" ) ||
          msg.contains( "无法解析符号" ) ||
          msg.contains( "No compile-time declaration for the method reference" ) ||
          msg.contains( "找不到方法引用的编译时声明" ) ||
          msg.contains( "cannot be applied to" ) ||
          msg.contains( "无法应用到" ) ||
          msg.contains( "Incompatible types" ) ||
          msg.contains( "不兼容的类型" ) ||
          msg.contains( "is not applicable" ) ||
          msg.contains( "不适用" )) )
    {
      return false;
    }

    // Check if we're inside a method reference expression, or if the error is on a method call that
    // contains a method reference argument (e.g., Optional.of(p).map(Person::name))
    // Use non-strict mode so that firstElem itself (if it is the method reference) is also checked.
    PsiMethodReferenceExpression methodRef = PsiTreeUtil.getParentOfType( firstElem, PsiMethodReferenceExpression.class, false );
    if( methodRef == null )
    {
      // The error might be on the method call (e.g., .map(...)) rather than the method reference itself.
      // Check if any argument in the enclosing method call is a method reference to a property.
      PsiCallExpression call = PsiTreeUtil.getParentOfType( firstElem, PsiCallExpression.class );
      if( call != null && call.getArgumentList() != null )
      {
        for( PsiExpression arg : call.getArgumentList().getExpressions() )
        {
          // arg itself may be the method reference (e.g., Person::name), or it may contain one
          PsiMethodReferenceExpression argMethodRef = arg instanceof PsiMethodReferenceExpression
            ? (PsiMethodReferenceExpression)arg
            : PsiTreeUtil.getParentOfType( arg, PsiMethodReferenceExpression.class, false );
          if( argMethodRef != null && isMethodRefToProperty( argMethodRef ) )
          {
            return true;
          }
        }
      }
      return false;
    }

    return isMethodRefToProperty( methodRef );
  }

  /**
   * Checks if a method reference expression targets a property field.
   */
  private boolean isMethodRefToProperty( PsiMethodReferenceExpression methodRef )
  {
    // Check if the method reference resolves to a property field
    PsiElement resolved = methodRef.resolve();
    if( resolved instanceof PsiField )
    {
      // The method reference resolved to a field - check if it's a property
      return isPropField( (PsiField)resolved );
    }

    // If resolution failed (null) or resolved to something other than a field, check if the reference name
    // matches a property field in the target class.
    // getReferenceName() returns the identifier after '::' (e.g. 'name' in Person::name).
    String refName = methodRef.getReferenceName();
    if( refName != null )
    {
      // Try to find the property field by name in the qualifier's type
      PsiClass targetClass = getMethodRefTargetClass( methodRef );
      if( targetClass != null )
      {
        for( PsiField field : targetClass.getFields() )
        {
          if( refName.equals( field.getName() ) && isPropField( field ) )
          {
            return true;
          }
        }
      }
    }

    return false;
  }

  /**
   * Resolves the target class of a method reference qualifier. The qualifier may be a type reference
   * (e.g., {@code Person} in {@code Person::name}), in which case {@code getType()} returns null, so it
   * must be resolved as a class reference. Instance qualifiers (e.g., {@code person::getName}) have a type.
   */
  private PsiClass getMethodRefTargetClass( PsiMethodReferenceExpression methodRef )
  {
    PsiExpression qualifier = methodRef.getQualifierExpression();
    if( qualifier == null )
    {
      return null;
    }

    // Type qualifier: resolve the reference to a PsiClass
    if( qualifier instanceof PsiReferenceExpression )
    {
      PsiElement resolved = ((PsiReferenceExpression)qualifier).resolve();
      if( resolved instanceof PsiClass )
      {
        return (PsiClass)resolved;
      }
    }

    // Expression qualifier: resolve the class from its type
    PsiType qualifierType = qualifier.getType();
    if( qualifierType != null )
    {
      return PsiUtil.resolveClassInType( qualifierType );
    }

    return null;
  }

  private boolean filterCannotAssignToFinalError( HighlightInfo hi, PsiElement firstElem )
  {
    String msg = hi.getDescription();
    if( !msg.startsWith( "Cannot assign a value to final variable" ) &&
        !msg.startsWith( "无法将值赋给 final 变量" ) )
    {
      return false;
    }

    PsiField field = getPropFieldFromExpr( firstElem );
    if( field == null )
    {
      return false;
    }

    // 'final' applies to getter/setter *methods*, read-only properties declared as @val are "final"
    return !isReadOnly( field );
  }

  private boolean filterRecordComponentPrivateAccess( HighlightInfo hi, PsiElement firstElem )
  {
    String msg = hi.getDescription();
    if( !msg.contains( " has private access" ) )
    {
      return false;
    }

    PsiElement expr = firstElem.getParent();
    if( expr instanceof PsiReferenceExpression )
    {
      return ((PsiReferenceExpression)expr).resolve() instanceof LightRecordMember;
    }
    return false;
  }

  private boolean filterNonFinalFieldInEnumForVal( HighlightInfo hi, PsiElement firstElem )
  {
    String msg = hi.getDescription();
    if( !(msg.contains( "Non-final field" ) && msg.contains( "in enum" )) )
    {
      return false;
    }

    // @val fields are already final
    PsiField field = getPropFieldFromDecl( firstElem );
    return field != null && isReadOnly( field );
  }

  private boolean filterAbstractError( HighlightInfo hi, PsiElement firstElem )
  {
    String msg = hi.getDescription();
    if( !(msg.contains( "'abstract'" ) && msg.contains( "not allowed here" )) )
    {
      return false;
    }

    // properties can be 'abstract'
    return getPropFieldFromDecl( firstElem ) != null;
  }

  private boolean filterFinalError( HighlightInfo hi, PsiElement firstElem )
  {
    String msg = hi.getDescription();
    if( !((msg.startsWith( "Variable" ) || msg.startsWith( "Field" ) || msg.startsWith( "变量" )) &&
      (msg.endsWith( "might not have been initialized" ) || msg.endsWith( "可能尚未初始化" ))) )
    {
      return false;
    }

    PsiField field = getPropFieldFromDecl( firstElem );
    // 'final' on properties applies to getter/setter *methods*;
    // todo: run the `final` checker on applicable @val fields separately
    return field != null;
  }

  private PsiField getPropFieldFromExpr( PsiElement elem )
  {
    while( !(elem instanceof PsiReferenceExpression) )
    {
      if( elem == null )
      {
        return null;
      }
      elem = elem.getParent();
    }

    PsiElement resolve = ((PsiReferenceExpression)elem).resolve();
    if( !(resolve instanceof PsiField) )
    {
      return getPropFieldFromExpr( elem.getParent() );
    }

    PsiField field = (PsiField)resolve;
    return isPropField( field ) ? field : null;
  }

  private PsiField getPropFieldFromDecl( PsiElement elem )
  {
    while( !(elem instanceof PsiField) )
    {
      if( elem == null )
      {
        return null;
      }
      elem = elem.getParent();
    }

    return isPropField( (PsiField)elem ) ? (PsiField)elem : null;
  }

  private boolean isPropField( PsiField field )
  {
    if( field.getCopyableUserData( PropertyInference.VAR_TAG ) != null )
    {
      return true;
    }

    for( Class<?> cls : Arrays.asList( var.class, val.class, get.class, set.class ) )
    {
      PsiAnnotation propAnno = field.getAnnotation( cls.getTypeName() );
      if( propAnno != null )
      {
        return true;
      }
    }
    return false;
  }

  private boolean isVar( PsiField field )
  {
    return hasVarTag( field, var.class ) || field.hasAnnotation( var.class.getTypeName() );
  }

  private boolean isVal( PsiField field )
  {
    return hasVarTag( field, val.class ) || field.hasAnnotation( val.class.getTypeName() );
  }

  private boolean isReadOnly( PsiField field )
  {
    return isVal( field ) ||
      (field.hasAnnotation( get.class.getTypeName() ) &&
        !field.hasAnnotation( set.class.getTypeName() ) &&
        !isVar( field ));
  }

  private boolean hasVarTag( PsiField field, Class<? extends Annotation> varClass )
  {
    PropertyInference.VarTagInfo tag = field.getCopyableUserData( PropertyInference.VAR_TAG );
    return tag != null && tag.varClass == varClass;
  }

  private boolean filterIllegalReferenceTo_var( @NotNull HighlightInfo hi )
  {
    return hi.getDescription().equals( "Illegal reference to restricted type 'var'" ) ||
           hi.getDescription().equals( "非法引用受限类型 'var'" );
  }
}
