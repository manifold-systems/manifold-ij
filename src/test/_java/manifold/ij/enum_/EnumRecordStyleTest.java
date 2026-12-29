/*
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
 */

package manifold.ij.enum_;

import com.intellij.codeInsight.daemon.impl.HighlightInfo;
import com.intellij.lang.annotation.HighlightSeverity;
import java.util.List;

/**
 * Verifies that record-style enum declarations do not produce IntelliJ errors.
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
 * constructor, and accessor methods:
 * <pre>
 * enum Day {
 *     MONDAY(1, "Mon"),
 *     TUESDAY(2, "Tue");
 *
 *     private int dayOfTheWeek;
 *     private String value;
 *
 *     private Day(int dayOfTheWeek, String value) {
 *         this.dayOfTheWeek = dayOfTheWeek;
 *         this.value = value;
 *     }
 *
 *     public int dayOfTheWeek() { return this.dayOfTheWeek; }
 *     public String value() { return this.value; }
 * }
 * </pre>
 *
 * <p>Because the expansion happens in the Manifold compiler rather than in the
 * IntelliJ PSI, the IDE sees the unexpanded source and reports errors on the
 * record-style parameter list. These errors are suppressed via
 * {@code manifold.ij.extensions.ManHighlightInfoFilter}.
 */
public class EnumRecordStyleTest extends AbstractManifoldCodeInsightTest
{
  private static final String ENUM_RECORD_STYLE = """
    public class Day
    {
      enum DayOfWeek(int dayOfTheWeek, String value)
      {
        MONDAY( 1, "Mon" ),
        TUESDAY( 2, "Tue" ),
        WEDNESDAY( 3, "Wed" );
      }
    }
    """;

  /**
   * The record-style enum declaration should not produce any errors.
   */
  public void testNoErrorsOnRecordStyleEnum()
  {
    myFixture.configureByText( "Day.java", ENUM_RECORD_STYLE );
    List<HighlightInfo> highlightInfos = myFixture.doHighlighting( HighlightSeverity.ERROR );
    assertEmpty( highlightInfos );
  }

  /**
   * The generated accessor methods should be resolvable without errors.
   */
  public void testAccessorsResolve()
  {
    String code = """
      public class Day
      {
        enum DayOfWeek(int dayOfTheWeek, String value)
        {
          MONDAY( 1, "Mon" ),
          TUESDAY( 2, "Tue" );
        }

        void test()
        {
          int d = DayOfWeek.MONDAY.dayOfTheWeek();
          String v = DayOfWeek.MONDAY.value();
        }
      }
      """;
    myFixture.configureByText( "Day.java", code );
    List<HighlightInfo> highlightInfos = myFixture.doHighlighting( HighlightSeverity.ERROR );
    assertEmpty( highlightInfos );
  }

  /**
   * A record-style enum with a single parameter should not produce errors.
   */
  public void testSingleParamRecordStyleEnum()
  {
    String code = """
      public class Color
      {
        enum Palette(String hex)
        {
          RED( "#ff0000" ),
          GREEN( "#00ff00" );
        }
      }
      """;
    myFixture.configureByText( "Color.java", code );
    List<HighlightInfo> highlightInfos = myFixture.doHighlighting( HighlightSeverity.ERROR );
    assertEmpty( highlightInfos );
  }

  /**
   * Property access without method call should resolve without errors, e.g.
   * {@code DayOfWeek.MONDAY.dayOfTheWeek} (no parentheses).
   */
  public void testPropertyAccessWithoutMethodCall()
  {
    String code = """
      public class Day
      {
        enum DayOfWeek(int dayOfTheWeek, String value)
        {
          MONDAY( 1, "Mon" ),
          TUESDAY( 2, "Tue" );
        }

        void test()
        {
          int d = DayOfWeek.MONDAY.dayOfTheWeek;
          String v = DayOfWeek.MONDAY.value;
        }
      }
      """;
    myFixture.configureByText( "Day.java", code );
    List<HighlightInfo> highlightInfos = myFixture.doHighlighting( HighlightSeverity.ERROR );
    assertEmpty( highlightInfos );
  }

  /**
   * Both method call and property access should work simultaneously.
   */
  public void testBothMethodCallAndPropertyAccess()
  {
    String code = """
      public class Day
      {
        enum DayOfWeek(int dayOfTheWeek, String value)
        {
          MONDAY( 1, "Mon" ),
          TUESDAY( 2, "Tue" );
        }

        void test()
        {
          int d1 = DayOfWeek.MONDAY.dayOfTheWeek();
          int d2 = DayOfWeek.MONDAY.dayOfTheWeek;
          String v1 = DayOfWeek.MONDAY.value();
          String v2 = DayOfWeek.MONDAY.value;
        }
      }
      """;
    myFixture.configureByText( "Day.java", code );
    List<HighlightInfo> highlightInfos = myFixture.doHighlighting( HighlightSeverity.ERROR );
    assertEmpty( highlightInfos );
  }

  /**
   * Completion after an enum constant qualifier should propose the record-style
   * properties, e.g. typing {@code DayOfWeek.MONDAY.} proposes {@code dayOfTheWeek}
   * and {@code value}.
   */
  public void testCompletionOfRecordStyleProperties()
  {
    String code = """
      public class Day
      {
        enum DayOfWeek(int dayOfTheWeek, String value)
        {
          MONDAY( 1, "Mon" ),
          TUESDAY( 2, "Tue" );
        }

        void test()
        {
          int d = DayOfWeek.MONDAY.<caret>
        }
      }
      """;
    myFixture.configureByText( "Day.java", code );
    myFixture.completeBasic();
    List<String> strings = myFixture.getLookupElementStrings();
    assertNotNull( strings );
    assertTrue( "expected dayOfTheWeek in completion, got: " + strings, strings.contains( "dayOfTheWeek" ) );
    assertTrue( "expected value in completion, got: " + strings, strings.contains( "value" ) );
  }

  /**
   * Completion should insert the property name without parentheses, so the user
   * gets a bare property reference like {@code DayOfWeek.MONDAY.dayOfTheWeek}.
   */
  public void testCompletionInsertsPropertyWithoutParens()
  {
    String code = """
      public class Day
      {
        enum DayOfWeek(int dayOfTheWeek, String value)
        {
          MONDAY( 1, "Mon" ),
          TUESDAY( 2, "Tue" );
        }

        void test()
        {
          int d = DayOfWeek.MONDAY.<caret>
        }
      }
      """;
    myFixture.configureByText( "Day.java", code );
    myFixture.completeBasic();
    
    // Get the lookup elements and select the first one (dayOfTheWeek)
    List<String> strings = myFixture.getLookupElementStrings();
    assertNotNull( strings );
    assertTrue( "expected dayOfTheWeek in completion, got: " + strings, strings.contains( "dayOfTheWeek" ) );
    
    // Select the item by typing its name and pressing Enter
    myFixture.type( "dayOfTheWeek" );
    myFixture.type( "\n" );
    
    String result = myFixture.getFile().getText();
    // The inserted text should be just the property name, not "dayOfTheWeek()"
    // Check that we have the property access without parentheses
    assertTrue( "expected property name without parens, got: " + result,
      result.contains( "DayOfWeek.MONDAY.dayOfTheWeek" ) );
    // Make sure there are no parentheses after dayOfTheWeek
    assertFalse( "expected no parens after dayOfTheWeek, got: " + result,
      result.contains( "dayOfTheWeek()" ) );
  }

  /**
   * Navigation to record-style parameter declaration should work for method calls.
   */
  public void testNavigationToRecordStyleParam()
  {
    String code = """
      public class Day
      {
        enum DayOfWeek(int dayOfTheWeek, String value)
        {
          MONDAY( 1, "Mon" ),
          TUESDAY( 2, "Tue" );
        }

        void test()
        {
          int d = DayOfWeek.MONDAY.<caret>dayOfTheWeek();
        }
      }
      """;
    myFixture.configureByText( "Day.java", code );
    
    // Navigate to the declaration
    myFixture.getEditor().getCaretModel().moveToOffset( myFixture.getCaretOffset() );
    List<com.intellij.psi.PsiElement> targets = myFixture.getTargets();
    
    // Should navigate to the record-style parameter declaration
    assertNotNull( "Should have navigation targets", targets );
    assertFalse( "Should have at least one navigation target", targets.isEmpty() );
  }

  /**
   * Navigation to record-style parameter declaration should work for property access.
   */
  public void testNavigationToRecordStyleParamPropertyAccess()
  {
    String code = """
      public class Day
      {
        enum DayOfWeek(int dayOfTheWeek, String value)
        {
          MONDAY( 1, "Mon" ),
          TUESDAY( 2, "Tue" );
        }

        void test()
        {
          int d = DayOfWeek.MONDAY.<caret>dayOfTheWeek;
        }
      }
      """;
    myFixture.configureByText( "Day.java", code );
    
    // Navigate to the declaration
    myFixture.getEditor().getCaretModel().moveToOffset( myFixture.getCaretOffset() );
    List<com.intellij.psi.PsiElement> targets = myFixture.getTargets();
    
    // Should navigate to the record-style parameter declaration
    assertNotNull( "Should have navigation targets", targets );
    assertFalse( "Should have at least one navigation target", targets.isEmpty() );
  }

  /**
   * Type checking should work for enum constant arguments.
   */
  public void testTypeCheckingEnumConstantArgs()
  {
    String code = """
      public class Day
      {
        enum DayOfWeek(int dayOfTheWeek, String value)
        {
          MONDAY( 1, "Mon" ),
          TUESDAY( 2, "Tue" );
        }
      }
      """;
    myFixture.configureByText( "Day.java", code );
    List<HighlightInfo> highlightInfos = myFixture.doHighlighting( HighlightSeverity.ERROR );
    assertEmpty( highlightInfos );
  }

  /**
   * Type mismatch on enum constant arguments should be reported.
   */
  public void testTypeMismatchOnEnumConstantArgs()
  {
    String code = """
      public class Day
      {
        enum DayOfWeek(int dayOfTheWeek, String value)
        {
          MONDAY( "notAnInt", "Mon" ),
          TUESDAY( 2, "Tue" );
        }
      }
      """;
    myFixture.configureByText( "Day.java", code );
    List<HighlightInfo> highlightInfos = myFixture.doHighlighting( HighlightSeverity.ERROR );
    
    // Should have a type mismatch error
    assertFalse( "Should have type mismatch error", highlightInfos.isEmpty() );
    assertTrue( "Should have type mismatch error message",
      highlightInfos.stream().anyMatch( hi -> hi.getDescription().contains( "Argument type mismatch" ) ) );
  }

  /**
   * Record-style enum with multiple parameters should work.
   */
  public void testMultipleParamsRecordStyleEnum()
  {
    String code = """
      public class Config
      {
        enum Setting(String name, int value, boolean enabled)
        {
          DEBUG( "debug", 1, true ),
          INFO( "info", 2, true ),
          ERROR( "error", 3, false );
        }
      }
      """;
    myFixture.configureByText( "Config.java", code );
    List<HighlightInfo> highlightInfos = myFixture.doHighlighting( HighlightSeverity.ERROR );
    assertEmpty( highlightInfos );
  }

  /**
   * Record-style enum with complex types should work.
   */
  public void testComplexTypesRecordStyleEnum()
  {
    String code = """
      import java.util.List;
      import java.util.Map;
      
      public class Data
      {
        enum Record(String name, List<String> items, Map<String, Integer> metadata)
        {
          EMPTY( "empty", List.of(), Map.of() ),
          SAMPLE( "sample", List.of( "a", "b" ), Map.of( "key", 1 ) );
        }
      }
      """;
    myFixture.configureByText( "Data.java", code );
    List<HighlightInfo> highlightInfos = myFixture.doHighlighting( HighlightSeverity.ERROR );
    assertEmpty( highlightInfos );
  }

  /**
   * Record-style enum with generic types should work.
   */
  public void testGenericTypesRecordStyleEnum()
  {
    String code = """
      import java.util.List;
      
      public class Container
      {
        enum Item<T>(T value, List<T> items)
        {
          INT_ITEM( 42, List.of( 1, 2, 3 ) ),
          STRING_ITEM( "hello", List.of( "a", "b" ) );
        }
      }
      """;
    myFixture.configureByText( "Container.java", code );
    List<HighlightInfo> highlightInfos = myFixture.doHighlighting( HighlightSeverity.ERROR );
    assertEmpty( highlightInfos );
  }

  /**
   * Record-style enum with array types should work.
   */
  public void testArrayTypesRecordStyleEnum()
  {
    String code = """
      public class Array
      {
        enum Data(int[] values, String[] names)
        {
          EMPTY( new int[0], new String[0] ),
          SAMPLE( new int[]{ 1, 2, 3 }, new String[]{ "a", "b" } );
        }
      }
      """;
    myFixture.configureByText( "Array.java", code );
    List<HighlightInfo> highlightInfos = myFixture.doHighlighting( HighlightSeverity.ERROR );
    assertEmpty( highlightInfos );
  }

  /**
   * Record-style enum with primitive types should work.
   */
  public void testPrimitiveTypesRecordStyleEnum()
  {
    String code = """
      public class Primitives
      {
        enum Values(int i, long l, double d, float f, boolean b, char c, byte by, short s)
        {
          SAMPLE( 1, 2L, 3.0, 4.0f, true, 'a', (byte)5, (short)6 );
        }
      }
      """;
    myFixture.configureByText( "Primitives.java", code );
    List<HighlightInfo> highlightInfos = myFixture.doHighlighting( HighlightSeverity.ERROR );
    assertEmpty( highlightInfos );
  }

  /**
   * Record-style enum with wrapper types should work.
   */
  public void testWrapperTypesRecordStyleEnum()
  {
    String code = """
      public class Wrappers
      {
        enum Values(Integer i, Long l, Double d, Float f, Boolean b, Character c, Byte by, Short s)
        {
          SAMPLE( 1, 2L, 3.0, 4.0f, true, 'a', (byte)5, (short)6 );
        }
      }
      """;
    myFixture.configureByText( "Wrappers.java", code );
    List<HighlightInfo> highlightInfos = myFixture.doHighlighting( HighlightSeverity.ERROR );
    assertEmpty( highlightInfos );
  }

  /**
   * Record-style enum with boxing/unboxing should work.
   */
  public void testBoxingUnboxingRecordStyleEnum()
  {
    String code = """
      public class Boxing
      {
        enum Values(Integer i, Long l)
        {
          SAMPLE( 1, 2L );  // autoboxing
        }
      }
      """;
    myFixture.configureByText( "Boxing.java", code );
    List<HighlightInfo> highlightInfos = myFixture.doHighlighting( HighlightSeverity.ERROR );
    assertEmpty( highlightInfos );
  }

  /**
   * Record-style enum with widening conversions should work.
   */
  public void testWideningConversionRecordStyleEnum()
  {
    String code = """
      public class Widening
      {
        enum Values(double d, long l)
        {
          SAMPLE( 1, 2L );  // int to double, int to long
        }
      }
      """;
    myFixture.configureByText( "Widening.java", code );
    List<HighlightInfo> highlightInfos = myFixture.doHighlighting( HighlightSeverity.ERROR );
    assertEmpty( highlightInfos );
  }

  /**
   * Record-style enum with null values should work.
   */
  public void testNullValuesRecordStyleEnum()
  {
    String code = """
      public class Nulls
      {
        enum Values(String s, Integer i)
        {
          SAMPLE( null, null );
        }
      }
      """;
    myFixture.configureByText( "Nulls.java", code );
    List<HighlightInfo> highlightInfos = myFixture.doHighlighting( HighlightSeverity.ERROR );
    assertEmpty( highlightInfos );
  }

  /**
   * Record-style enum with expressions should work.
   */
  public void testExpressionsRecordStyleEnum()
  {
    String code = """
      public class Expressions
      {
        enum Values(int i, String s)
        {
          SAMPLE( 1 + 2, "a" + "b" );
        }
      }
      """;
    myFixture.configureByText( "Expressions.java", code );
    List<HighlightInfo> highlightInfos = myFixture.doHighlighting( HighlightSeverity.ERROR );
    assertEmpty( highlightInfos );
  }

  /**
   * Record-style enum with method calls should work.
   */
  public void testMethodCallsRecordStyleEnum()
  {
    String code = """
      public class MethodCalls
      {
        enum Values(String s, int i)
        {
          SAMPLE( String.valueOf( 1 ), Integer.parseInt( "2" ) );
        }
      }
      """;
    myFixture.configureByText( "MethodCalls.java", code );
    List<HighlightInfo> highlightInfos = myFixture.doHighlighting( HighlightSeverity.ERROR );
    assertEmpty( highlightInfos );
  }

  /**
   * Record-style enum with this reference should work.
   */
  public void testThisReferenceRecordStyleEnum()
  {
    String code = """
      public class ThisRef
      {
        enum Values(int i, String s)
        {
          SAMPLE( 1, "a" );
          
          Values( int i, String s )
          {
            this.i = i;
            this.s = s;
          }
        }
      }
      """;
    myFixture.configureByText( "ThisRef.java", code );
    List<HighlightInfo> highlightInfos = myFixture.doHighlighting( HighlightSeverity.ERROR );
    assertEmpty( highlightInfos );
  }

  /**
   * Record-style enum with bare field reference should work.
   */
  public void testBareFieldReferenceRecordStyleEnum()
  {
    String code = """
      public class BareRef
      {
        enum Values(int i, String s)
        {
          SAMPLE( 1, "a" );
          
          Values( int i, String s )
          {
            this.i = i;
            this.s = s;
          }
          
          int getI()
          {
            return i;
          }
          
          String getS()
          {
            return s;
          }
        }
      }
      """;
    myFixture.configureByText( "BareRef.java", code );
    List<HighlightInfo> highlightInfos = myFixture.doHighlighting( HighlightSeverity.ERROR );
    assertEmpty( highlightInfos );
  }

  /**
   * Record-style enum with assignment should work.
   */
  public void testAssignmentRecordStyleEnum()
  {
    String code = """
      public class Assignment
      {
        enum Values(int i, String s)
        {
          SAMPLE( 1, "a" );
          
          Values( int i, String s )
          {
            this.i = i;
            this.s = s;
          }
          
          void setI( int i )
          {
            this.i = i;
          }
        }
      }
      """;
    myFixture.configureByText( "Assignment.java", code );
    List<HighlightInfo> highlightInfos = myFixture.doHighlighting( HighlightSeverity.ERROR );
    assertEmpty( highlightInfos );
  }

  /**
   * Record-style enum with compound assignment should work.
   */
  public void testCompoundAssignmentRecordStyleEnum()
  {
    String code = """
      public class CompoundAssignment
      {
        enum Values(int i, String s)
        {
          SAMPLE( 1, "a" );
          
          Values( int i, String s )
          {
            this.i = i;
            this.s = s;
          }
          
          void incrementI()
          {
            this.i += 1;
          }
        }
      }
      """;
    myFixture.configureByText( "CompoundAssignment.java", code );
    List<HighlightInfo> highlightInfos = myFixture.doHighlighting( HighlightSeverity.ERROR );
    assertEmpty( highlightInfos );
  }

  /**
   * Record-style enum with return statement should work.
   */
  public void testReturnStatementRecordStyleEnum()
  {
    String code = """
      public class ReturnStatement
      {
        enum Values(int i, String s)
        {
          SAMPLE( 1, "a" );
          
          Values( int i, String s )
          {
            this.i = i;
            this.s = s;
          }
          
          int getI()
          {
            return this.i;
          }
        }
      }
      """;
    myFixture.configureByText( "ReturnStatement.java", code );
    List<HighlightInfo> highlightInfos = myFixture.doHighlighting( HighlightSeverity.ERROR );
    assertEmpty( highlightInfos );
  }

  /**
   * Record-style enum with variable initializer should work.
   */
  public void testVariableInitializerRecordStyleEnum()
  {
    String code = """
      public class VariableInitializer
      {
        enum Values(int i, String s)
        {
          SAMPLE( 1, "a" );
          
          Values( int i, String s )
          {
            this.i = i;
            this.s = s;
          }
          
          void test()
          {
            int x = this.i;
            String y = this.s;
          }
        }
      }
      """;
    myFixture.configureByText( "VariableInitializer.java", code );
    List<HighlightInfo> highlightInfos = myFixture.doHighlighting( HighlightSeverity.ERROR );
    assertEmpty( highlightInfos );
  }

  /**
   * Record-style enum with method argument should work.
   */
  public void testMethodArgumentRecordStyleEnum()
  {
    String code = """
      public class MethodArgument
      {
        enum Values(int i, String s)
        {
          SAMPLE( 1, "a" );
          
          Values( int i, String s )
          {
            this.i = i;
            this.s = s;
          }
          
          void test()
          {
            print( this.i );
            print( this.s );
          }
          
          void print( Object o ) {}
        }
      }
      """;
    myFixture.configureByText( "MethodArgument.java", code );
    List<HighlightInfo> highlightInfos = myFixture.doHighlighting( HighlightSeverity.ERROR );
    assertEmpty( highlightInfos );
  }

  /**
   * Record-style enum with type mismatch in assignment should be reported.
   */
  public void testTypeMismatchInAssignmentRecordStyleEnum()
  {
    String code = """
      public class TypeMismatchAssignment
      {
        enum Values(int i, String s)
        {
          SAMPLE( 1, "a" );
          
          Values( int i, String s )
          {
            this.i = i;
            this.s = s;
          }
          
          void test()
          {
            this.i = "notAnInt";  // type mismatch
          }
        }
      }
      """;
    myFixture.configureByText( "TypeMismatchAssignment.java", code );
    List<HighlightInfo> highlightInfos = myFixture.doHighlighting( HighlightSeverity.ERROR );
    
    // Should have a type mismatch error
    assertFalse( "Should have type mismatch error", highlightInfos.isEmpty() );
  }

  /**
   * Record-style enum with type mismatch in return should be reported.
   */
  public void testTypeMismatchInReturnRecordStyleEnum()
  {
    String code = """
      public class TypeMismatchReturn
      {
        enum Values(int i, String s)
        {
          SAMPLE( 1, "a" );
          
          Values( int i, String s )
          {
            this.i = i;
            this.s = s;
          }
          
          String getI()
          {
            return this.i;  // type mismatch
          }
        }
      }
      """;
    myFixture.configureByText( "TypeMismatchReturn.java", code );
    List<HighlightInfo> highlightInfos = myFixture.doHighlighting( HighlightSeverity.ERROR );
    
    // Should have a type mismatch error
    assertFalse( "Should have type mismatch error", highlightInfos.isEmpty() );
  }

  /**
   * Record-style enum with type mismatch in variable initializer should be reported.
   */
  public void testTypeMismatchInVariableInitializerRecordStyleEnum()
  {
    String code = """
      public class TypeMismatchVariableInitializer
      {
        enum Values(int i, String s)
        {
          SAMPLE( 1, "a" );
          
          Values( int i, String s )
          {
            this.i = i;
            this.s = s;
          }
          
          void test()
          {
            String x = this.i;  // type mismatch
          }
        }
      }
      """;
    myFixture.configureByText( "TypeMismatchVariableInitializer.java", code );
    List<HighlightInfo> highlightInfos = myFixture.doHighlighting( HighlightSeverity.ERROR );
    
    // Should have a type mismatch error
    assertFalse( "Should have type mismatch error", highlightInfos.isEmpty() );
  }

  /**
   * Record-style enum with type mismatch in method argument should be reported.
   */
  public void testTypeMismatchInMethodArgumentRecordStyleEnum()
  {
    String code = """
      public class TypeMismatchMethodArgument
      {
        enum Values(int i, String s)
        {
          SAMPLE( 1, "a" );
          
          Values( int i, String s )
          {
            this.i = i;
            this.s = s;
          }
          
          void test()
          {
            print( this.i );  // type mismatch
          }
          
          void print( String s ) {}
        }
      }
      """;
    myFixture.configureByText( "TypeMismatchMethodArgument.java", code );
    List<HighlightInfo> highlightInfos = myFixture.doHighlighting( HighlightSeverity.ERROR );
    
    // Should have a type mismatch error
    assertFalse( "Should have type mismatch error", highlightInfos.isEmpty() );
  }

  /**
   * A record-style enum that implements an interface whose abstract method name matches one of
   * the enum's record-style parameter names should not produce a "must implement abstract
   * method" error. Manifold generates an accessor with that name, so the enum does implement
   * the interface, but the IDE sees the unexpanded source and reports the class as not
   * implementing it.
   */
  public void testImplementsInterfaceWithMatchingParamName()
  {
    String code = """
      public class Impl
      {
        enum EnumWithOverride(String value) implements EnumInterface
        {
          MON( "MON" ),
          TUE( "TUE" );

          EnumWithOverride( String value )
          {
            this.value = value;
          }
        }

        interface EnumInterface
        {
          String value();
        }
      }
      """;
    myFixture.configureByText( "Impl.java", code );
    List<HighlightInfo> highlightInfos = myFixture.doHighlighting( HighlightSeverity.ERROR );
    assertEmpty( highlightInfos );
  }

  /**
   * A record-style enum that implements an interface whose abstract method name does NOT match
   * any record-style parameter name should still produce a "must implement abstract method"
   * error, since Manifold does not generate an accessor for that name.
   */
  public void testImplementsInterfaceWithNonMatchingParamName()
  {
    String code = """
      public class Impl
      {
        enum EnumWithOverride(String value) implements EnumInterface
        {
          MON( "MON" ),
          TUE( "TUE" );

          EnumWithOverride( String value )
          {
            this.value = value;
          }
        }

        interface EnumInterface
        {
          String notAParam();
        }
      }
      """;
    myFixture.configureByText( "Impl.java", code );
    List<HighlightInfo> highlightInfos = myFixture.doHighlighting( HighlightSeverity.ERROR );

    // Should still report the "must implement abstract method" error
    assertFalse( "Should have 'must implement abstract method' error", highlightInfos.isEmpty() );
    assertTrue( "Should have 'must implement abstract method' error message",
      highlightInfos.stream().anyMatch( hi -> hi.getDescription().contains( "must implement abstract method" ) ) );
  }
}