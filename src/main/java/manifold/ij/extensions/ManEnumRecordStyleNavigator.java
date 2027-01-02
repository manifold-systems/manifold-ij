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

import com.intellij.lang.ASTNode;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.*;
import com.intellij.psi.impl.light.LightMethodBuilder;
import com.intellij.psi.impl.light.LightParameterListBuilder;
import com.intellij.psi.impl.light.LightReferenceListBuilder;
import com.intellij.psi.impl.light.LightTypeParameterListBuilder;
import com.intellij.psi.search.PsiShortNamesCache;
import com.intellij.psi.tree.IElementType;
import com.intellij.psi.util.PsiTypesUtil;
import manifold.ij.psi.ManLightModifierListImpl;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Provides navigation support for record-style enum declarations.
 *
 * <p>Manifold supports declaring an enum with record-style parameters:
 * <pre>
 * enum Day(int dayOfTheWeek, String value) {
 *     MONDAY(1, "Mon"),
 *     TUESDAY(2, "Tue");
 * }
 * </pre>
 *
 * <p>Manifold expands this into a conventional enum with private fields, a
 * constructor, and accessor methods. However, the IDE sees the unexpanded source
 * and cannot navigate to the generated elements. This class provides navigation
 * support by:
 * <ul>
 *   <li>Navigating enum constant references (e.g., {@code MONDAY}) to the enum constant declaration</li>
 *   <li>Navigating accessor method calls (e.g., {@code dayOfTheWeek()}) or property access
 *       (e.g., {@code dayOfTheWeek}) to the record-style parameter declaration</li>
 * </ul>
 */
public class ManEnumRecordStyleNavigator
{
  private ManEnumRecordStyleNavigator()
  {
  }

  /**
   * Attempts to resolve a reference to an enum constant in a record-style enum.
   *
   * @param refExpr the reference expression to resolve
   * @return the resolved enum constant, or null if not found
   */
  public static @Nullable PsiEnumConstant resolveEnumConstant( @NotNull PsiReferenceExpression refExpr )
  {
    PsiExpression qualifier = refExpr.getQualifierExpression();
    if( qualifier == null )
    {
      return null;
    }

    // walk down the qualifier chain to find the base class name
    String baseName = getBaseQualifierName( qualifier );
    if( baseName == null )
    {
      return null;
    }

    // look up the enum class by short name
    PsiClass[] classes = PsiShortNamesCache.getInstance( refExpr.getProject() )
      .getClassesByName( baseName, refExpr.getResolveScope() );

    for( PsiClass enumClass : classes )
    {
      if( isRecordStyleEnum( enumClass ) )
      {
        // find the enum constant by name
        String constantName = refExpr.getReferenceName();
        if( constantName != null )
        {
          PsiField[] fields = enumClass.getFields();
          for( PsiField field : fields )
          {
            if( field instanceof PsiEnumConstant && constantName.equals( field.getName() ) )
            {
              return (PsiEnumConstant)field;
            }
          }
        }
      }
    }

    return null;
  }

  /**
   * Attempts to resolve a reference to a record-style enum property.
   *
   * <p>Handles both method-call accessors (e.g. {@code Day.MONDAY.dayOfTheWeek()}) and
   * plain property references (e.g. {@code Day.MONDAY.dayOfTheWeek}), including references
   * created during completion. It also handles accessors invoked on a variable whose type
   * is the record-style enum (e.g. {@code Day day = Day.MONDAY; day.dayOfTheWeek();}).
   *
   * @param ref the reference expression to resolve
   * @return the resolved record-style parameter and its containing enum class, or null if not found
   */
  public static @Nullable RecordStyleProperty resolveRecordStyleProperty( @NotNull PsiReferenceExpression ref )
  {
    PsiExpression qualifier = ref.getQualifierExpression();
    if( qualifier == null )
    {
      return null;
    }

    String methodName = ref.getReferenceName();
    if( methodName == null )
    {
      return null;
    }

    // Primary strategy: resolve the qualifier's type to a PsiClass. This works for both
    // enum-constant qualifiers (Day.MONDAY) and variable qualifiers (day), because the
    // qualifier's type is the enum type in either case.
    PsiClass enumClass = PsiTypesUtil.getPsiClass( qualifier.getType() );
    if( enumClass != null && enumClass.isEnum() )
    {
      RecordStyleProperty result = findComponent( enumClass, methodName );
      if( result != null )
      {
        return result;
      }
    }

    // Fallback: walk down the qualifier chain to find the base class name and look it up
    // by short name. This handles cases where the qualifier's type cannot be inferred
    // (e.g. an enum constant in a record-style enum whose type the IDE cannot determine).
    String baseName = getBaseQualifierName( qualifier );
    if( baseName == null )
    {
      return null;
    }

    PsiClass[] classes = PsiShortNamesCache.getInstance( ref.getProject() )
      .getClassesByName( baseName, ref.getResolveScope() );

    for( PsiClass candidate : classes )
    {
      RecordStyleProperty result = findComponent( candidate, methodName );
      if( result != null )
      {
        return result;
      }
    }

    return null;
  }

  /**
   * Searches the record-style components of the given enum class for one whose name matches
   * {@code methodName}. Returns a {@link RecordStyleProperty} if found, otherwise null.
   */
  private static @Nullable RecordStyleProperty findComponent( @Nullable PsiClass enumClass, @NotNull String methodName )
  {
    List<PsiElement> components = getEnumRecordComponents( enumClass );
    if( components == null )
    {
      return null;
    }

    for( PsiElement component : components )
    {
      PsiIdentifier nameId = findNameIdentifier( component );
      if( nameId != null && methodName.equals( nameId.getText() ) )
      {
        return new RecordStyleProperty( component, enumClass );
      }
    }
    return null;
  }

  /**
   * Represents a record-style enum property, containing the actual record component
   * PSI element from the source file and its containing enum class.
   */
  public static class RecordStyleProperty
  {
    private final PsiElement myComponent;
    private final PsiClass myEnumClass;

    public RecordStyleProperty( PsiElement component, PsiClass enumClass )
    {
      myComponent = component;
      myEnumClass = enumClass;
    }

    public PsiElement getComponent()
    {
      return myComponent;
    }

    public PsiClass getEnumClass()
    {
      return myEnumClass;
    }
  }

  /**
   * Creates a light method that navigates to the record-style parameter declaration.
   *
   * @param component the actual record component PSI element from the source file
   * @param containingClass the enum class that contains the record-style parameter
   * @param manager the PSI manager
   * @return a light method that can be used for navigation
   */
  public static @Nullable PsiMethod createNavigationMethod( @NotNull PsiElement component, @NotNull PsiClass containingClass, @NotNull PsiManager manager )
  {
    PsiType componentType = resolveComponentType( component );
    return createNavigationMethod( component, containingClass, manager, componentType );
  }

  /**
   * Creates a light method that navigates to the record-style parameter declaration,
   * with an explicit return type for chaining support.
   *
   * @param component the actual record component PSI element from the source file
   * @param containingClass the enum class that contains the record-style parameter
   * @param manager the PSI manager
   * @param returnType the return type to set on the method (for chaining support)
   * @return a light method that can be used for navigation
   */
  public static @Nullable PsiMethod createNavigationMethod( @NotNull PsiElement component, @NotNull PsiClass containingClass, @NotNull PsiManager manager, @Nullable PsiType returnType )
  {
    PsiIdentifier nameId = findNameIdentifier( component );
    final String componentName = nameId != null ? nameId.getText() : "";

    // Create a light method that represents the record-style parameter.
    // The navigation element points to the actual record component in the source file,
    // so navigation lands on the real declaration.
    LightMethodBuilder method = new LightMethodBuilder(
      manager,
      com.intellij.lang.java.JavaLanguage.INSTANCE,
      componentName,
      new LightParameterListBuilder( manager, com.intellij.lang.java.JavaLanguage.INSTANCE ),
      new ManLightModifierListImpl( manager, com.intellij.lang.java.JavaLanguage.INSTANCE ),
      new LightReferenceListBuilder( manager, com.intellij.lang.java.JavaLanguage.INSTANCE, PsiReferenceList.Role.THROWS_LIST )
      {
        @Override
        public TextRange getTextRange()
        {
          return TextRange.EMPTY_RANGE;
        }
      },
      new LightTypeParameterListBuilder( manager, com.intellij.lang.java.JavaLanguage.INSTANCE )
    )
    {
      @Override
      public PsiElement getNavigationElement()
      {
        // Return the actual record component element for navigation
        return component;
      }

      @Override
      public String getText()
      {
        return componentName;
      }

      @Override
      public PsiIdentifier getNameIdentifier()
      {
        return nameId;
      }
    };

    method.setContainingClass( containingClass );

    // Set the component's type as the return type so chaining works
    // (e.g., DayOfWeek.MONDAY.value.length())
    if( returnType != null )
    {
      method.setMethodReturnType( returnType );
    }

    return method;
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
   * Checks if an enum class has record-style parameters.
   */
  private static boolean isRecordStyleEnum( @Nullable PsiClass enumClass )
  {
    if( enumClass == null || !enumClass.isEnum() )
    {
      return false;
    }

    return getEnumRecordComponents( enumClass ) != null;
  }

  /**
   * Returns the actual {@code RECORD_COMPONENT} PSI elements from the enum's AST node,
   * e.g. the {@code int dayOfTheWeek} and {@code String value} components in
   * {@code enum Day(int dayOfTheWeek, String value)}.
   *
   * <p>These are the real source elements, so they can be used as navigation targets.
   * Returns {@code null} if the enum has no record-style parameter list.
   */
  public static @Nullable List<PsiElement> getEnumRecordComponents( @Nullable PsiClass enumClass )
  {
    if( enumClass == null || !enumClass.isEnum() )
    {
      return null;
    }

    ASTNode node = enumClass.getNode();
    if( node == null )
    {
      return null;
    }

    for( ASTNode child : node.getChildren( null ) )
    {
      // the parser produces a RECORD_HEADER element for the record-style parameter list,
      // e.g. the `(int dayOfTheWeek, String value)` in `enum Day(int dayOfTheWeek, String value)`.
      // match by name because the IElementType instance used by the parser may not be the
      // same object as the ElementType constant referenced here.
      IElementType elementType = child.getElementType();
      if( elementType != null && "RECORD_HEADER".equals( elementType.toString() ) )
      {
        List<PsiElement> components = new java.util.ArrayList<>();
        for( ASTNode componentNode : child.getChildren( null ) )
        {
          IElementType componentType = componentNode.getElementType();
          if( componentType != null && "RECORD_COMPONENT".equals( componentType.toString() ) )
          {
            PsiElement component = componentNode.getPsi();
            if( component != null )
            {
              components.add( component );
            }
          }
        }
        if( !components.isEmpty() )
        {
          return components;
        }
      }
    }
    return null;
  }

  /**
   * Finds the name identifier within a record component.
   */
  public static @Nullable PsiIdentifier findNameIdentifier( PsiElement component )
  {
    for( PsiElement child : component.getChildren() )
    {
      if( child instanceof PsiIdentifier identifier )
      {
        return identifier;
      }
    }
    return null;
  }

  /**
   * Resolves the type of a record-style enum component, e.g. {@code int} for
   * {@code int dayOfTheWeek}. Returns {@code null} if the type cannot be resolved.
   */
  public static @Nullable PsiType resolveComponentType( @NotNull PsiElement component )
  {
    for( PsiElement child : component.getChildren() )
    {
      if( child instanceof PsiTypeElement typeElement )
      {
        return typeElement.getType();
      }
    }
    return null;
  }
}
