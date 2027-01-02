package manifold.ij.ext;

import com.intellij.codeInsight.daemon.impl.HighlightInfo;
import com.intellij.lang.annotation.HighlightSeverity;
import com.intellij.psi.PsiFile;
import manifold.ij.AbstractManifoldCodeInsightTest;
import org.junit.Test;

import java.util.List;

import static com.intellij.testFramework.UsefulTestCase.assertFalse;
import static com.intellij.testFramework.UsefulTestCase.assertTrue;

/**
 * Tests for filtering false errors reported by the standard Java highlighter for Manifold named parameters
 * (tuple expressions) whose values are lambdas or method references.
 *
 * <p>All tests share a single {@link Foo} constructor that declares one parameter of each common functional
 * interface type, and exercise a range of lambda / method-reference values passed as named tuple arguments.
 */
public class LambdaMethodResolutionTest extends AbstractManifoldCodeInsightTest
{
  /**
   * The shared constructor under test. It declares one parameter of each common functional interface type so
   * that the various lambda / method-reference cases below can be exercised against a single declaration.
   */
  private static final String FOO_CLASS = """
    import java.util.function.Function;
    import java.util.function.BiFunction;
    import java.util.function.Consumer;
    import java.util.function.Supplier;

    class Foo {
      public Foo(Function<String, Integer> fooFunction,
                 BiFunction<String, Integer, String> fooBiFunction,
                 Consumer<String> fooConsumer,
                 Supplier<String> fooSupplier,
                 Runnable fooRunnable) {
      }
    }
    """;

  /**
   * Configures a test file with the shared {@link Foo} class and the given statement(s) inside a {@code test()}
   * method, then runs highlighting and returns the resulting highlight infos.
   */
  private List<HighlightInfo> highlightFor( String... statements )
  {
    StringBuilder sb = new StringBuilder();
    sb.append( FOO_CLASS );
    sb.append( "\nclass Test {\n  void test() {\n" );
    for( String statement : statements )
    {
      sb.append( "    " ).append( statement ).append( "\n" );
    }
    sb.append( "  }\n}\n" );

    PsiFile file = myFixture.configureByText( "Test.java", sb.toString() );
    return myFixture.doHighlighting();
  }

  private static boolean hasError( List<HighlightInfo> highlights, String descriptionPrefix )
  {
    return highlights.stream()
      .anyMatch( h -> h.getDescription() != null &&
        h.getDescription().startsWith( descriptionPrefix ) &&
        h.getSeverity() == HighlightSeverity.ERROR );
  }

  private static boolean hasIncompatibleTypesError( List<HighlightInfo> highlights )
  {
    return hasError( highlights, "Incompatible types" );
  }

  private static boolean hasCannotResolveMethodError( List<HighlightInfo> highlights )
  {
    return hasError( highlights, "Cannot resolve method" );
  }

  //## Cases that should display an error

  @Test
  public void testFunctionLambdaWrongReturnType()
  {
    // new Foo(fooFunction:(s) -> "2"); // error - returns String, not Integer
    List<HighlightInfo> highlights = highlightFor( "new Foo(fooFunction: (s) -> \"2\");" );
    assertTrue( "Should have 'Incompatible types' error for Function lambda returning String",
      hasIncompatibleTypesError( highlights ) );
  }

  @Test
  public void testBiFunctionLambdaWrongReturnTypeLiteral()
  {
    // new Foo(fooBiFunction:(s, t) -> 2); // error - returns int, not String
    List<HighlightInfo> highlights = highlightFor( "new Foo(fooBiFunction: (s, t) -> 2);" );
    assertTrue( "Should have 'Incompatible types' error for BiFunction lambda returning int",
      hasIncompatibleTypesError( highlights ) );
  }

  @Test
  public void testBiFunctionLambdaWrongReturnTypeParameter()
  {
    // new Foo(fooBiFunction:(s, t) -> t); // error - returns Integer, not String
    List<HighlightInfo> highlights = highlightFor( "new Foo(fooBiFunction: (s, t) -> t);" );
    assertTrue( "Should have 'Incompatible types' error for BiFunction lambda returning Integer parameter",
      hasIncompatibleTypesError( highlights ) );
  }

  @Test
  public void testBiFunctionLambdaWrongReturnTypeMethodCall()
  {
    // new Foo(fooBiFunction:(s, t) -> s.length() * 2); // error - returns int, not String
    List<HighlightInfo> highlights = highlightFor( "new Foo(fooBiFunction: (s, t) -> s.length() * 2);" );
    assertTrue( "Should have 'Incompatible types' error for BiFunction lambda returning int from method call",
      hasIncompatibleTypesError( highlights ) );
  }

  @Test
  public void testConsumerLambdaWithReturnValue()
  {
    // new Foo(fooConsumer:s -> "2"); // error - Consumer returns void, not String
    List<HighlightInfo> highlights = highlightFor( "new Foo(fooConsumer: s -> \"2\");" );
    assertTrue( "Should have 'Incompatible types' error for Consumer lambda with return value",
      hasIncompatibleTypesError( highlights ) );
  }

  @Test
  public void testSupplierLambdaWrongReturnType()
  {
    // new Foo(fooSupplier:() -> 2); // error - returns int, not String
    List<HighlightInfo> highlights = highlightFor( "new Foo(fooSupplier: () -> 2);" );
    assertTrue( "Should have 'Incompatible types' error for Supplier lambda returning int",
      hasIncompatibleTypesError( highlights ) );
  }

  @Test
  public void testFunctionMethodReferenceIdentity()
  {
    // new Foo(fooFunction:Function.identity()); // error - Function.identity() is not Function<String, Integer>
    List<HighlightInfo> highlights = highlightFor( "new Foo(fooFunction: Function.identity());" );
    assertTrue( "Should have 'Incompatible types' error for Function.identity() with wrong type parameters",
      hasIncompatibleTypesError( highlights ) );
  }

  @Test
  public void testConsumerLambdaWithExpressionValue()
  {
    // new Foo(fooConsumer:s -> s.length() * 2); // error - Consumer returns void, expression returns int
    List<HighlightInfo> highlights = highlightFor( "new Foo(fooConsumer: s -> s.length() * 2);" );
    assertTrue( "Should have 'Incompatible types' error for Consumer lambda with expression value",
      hasIncompatibleTypesError( highlights ) );
  }

  //## Cases that should NOT display an error

  @Test
  public void testFunctionLambdaMethodCallValid()
  {
    // new Foo(fooFunction:(s) -> s.length() * 2); // no error - returns int -> Integer
    List<HighlightInfo> highlights = highlightFor( "new Foo(fooFunction: (s) -> s.length() * 2);" );
    assertFalse( "Should not have 'Incompatible types' error for valid Function lambda",
      hasIncompatibleTypesError( highlights ) );
    assertFalse( "Should not have 'Cannot resolve method' error for valid Function lambda",
      hasCannotResolveMethodError( highlights ) );
  }

  @Test
  public void testFunctionLambdaLiteralValid()
  {
    // new Foo(fooFunction:(s) -> 2); // no error - returns int -> Integer
    List<HighlightInfo> highlights = highlightFor( "new Foo(fooFunction: (s) -> 2);" );
    assertFalse( "Should not have 'Incompatible types' error for Function lambda with literal return",
      hasIncompatibleTypesError( highlights ) );
    assertFalse( "Should not have 'Cannot resolve method' error for Function lambda with literal return",
      hasCannotResolveMethodError( highlights ) );
  }

  @Test
  public void testFunctionMethodReferenceLength()
  {
    // new Foo(fooFunction:String::length); // no error
    List<HighlightInfo> highlights = highlightFor( "new Foo(fooFunction: String::length);" );
    assertFalse( "Should not have 'Cannot resolve method' error for valid method reference",
      hasCannotResolveMethodError( highlights ) );
    assertFalse( "Should not have 'Incompatible types' error for valid method reference",
      hasIncompatibleTypesError( highlights ) );
  }

  @Test
  public void testBiFunctionLambdaSubstring()
  {
    // new Foo(fooBiFunction:(s, t) -> s.substring(t)); // no error - returns String
    List<HighlightInfo> highlights = highlightFor( "new Foo(fooBiFunction: (s, t) -> s.substring(t));" );
    assertFalse( "Should not have 'Cannot resolve method' error for valid BiFunction lambda",
      hasCannotResolveMethodError( highlights ) );
    assertFalse( "Should not have 'Incompatible types' error for valid BiFunction lambda",
      hasIncompatibleTypesError( highlights ) );
  }

  @Test
  public void testBiFunctionLambdaBlockWithReturn()
  {
    // new Foo(fooBiFunction:(s, t) -> { return s.substring(t); }); // no error - block lambda returning String
    List<HighlightInfo> highlights = highlightFor( "new Foo(fooBiFunction: (s, t) -> {\n      return s.substring(t);\n    });" );
    assertFalse( "Should not have 'Cannot resolve method' error for valid block BiFunction lambda",
      hasCannotResolveMethodError( highlights ) );
    assertFalse( "Should not have 'Incompatible types' error for valid block BiFunction lambda",
      hasIncompatibleTypesError( highlights ) );
  }

  @Test
  public void testConsumerLambdaVoidMethodCall()
  {
    // new Foo(fooConsumer:s -> System.out.println(s.length() * 2)); // no error - void
    List<HighlightInfo> highlights = highlightFor( "new Foo(fooConsumer: s -> System.out.println(s.length() * 2));" );
    assertFalse( "Should not have 'Cannot resolve method' error for valid Consumer lambda",
      hasCannotResolveMethodError( highlights ) );
    assertFalse( "Should not have 'Incompatible types' error for valid Consumer lambda",
      hasIncompatibleTypesError( highlights ) );
  }

  @Test
  public void testConsumerMethodReferenceLength()
  {
    // new Foo(fooConsumer:String::length); // no error - method reference to value-returning method is valid for Consumer
    List<HighlightInfo> highlights = highlightFor( "new Foo(fooConsumer: String::length);" );
    assertFalse( "Should not have 'Cannot resolve method' error for Consumer method reference",
      hasCannotResolveMethodError( highlights ) );
    assertFalse( "Should not have 'Incompatible types' error for Consumer method reference",
      hasIncompatibleTypesError( highlights ) );
  }

  @Test
  public void testSupplierLambdaLiteral()
  {
    // new Foo(fooSupplier:() -> "2"); // no error - returns String
    List<HighlightInfo> highlights = highlightFor( "new Foo(fooSupplier: () -> \"2\");" );
    assertFalse( "Should not have 'Cannot resolve method' error for valid Supplier lambda",
      hasCannotResolveMethodError( highlights ) );
    assertFalse( "Should not have 'Incompatible types' error for valid Supplier lambda",
      hasIncompatibleTypesError( highlights ) );
  }

  @Test
  public void testConsumerLambdaEmptyBlock()
  {
    // new Foo(fooConsumer:s -> {}); // no error - void
    List<HighlightInfo> highlights = highlightFor( "new Foo(fooConsumer: s -> {\n    });" );
    assertFalse( "Should not have 'Cannot resolve method' error for Consumer lambda with empty block",
      hasCannotResolveMethodError( highlights ) );
    assertFalse( "Should not have 'Incompatible types' error for Consumer lambda with empty block",
      hasIncompatibleTypesError( highlights ) );
  }

  @Test
  public void testMethodReferenceVariable()
  {
    // Function<String, Integer> fooFunction = String::length;
    // new Foo(fooFunction:fooFunction); // no error
    List<HighlightInfo> highlights = highlightFor(
      "Function<String, Integer> fooFunction = String::length;",
      "new Foo(fooFunction: fooFunction);" );
    assertFalse( "Should not have 'Cannot resolve method' error for method reference variable",
      hasCannotResolveMethodError( highlights ) );
    assertFalse( "Should not have 'Incompatible types' error for method reference variable",
      hasIncompatibleTypesError( highlights ) );
  }

  @Test
  public void testRunnableEmptyBlock()
  {
    // new Foo(fooRunnable:() -> {}); // no error - void
    List<HighlightInfo> highlights = highlightFor( "new Foo(fooRunnable: () -> {\n    });" );
    assertFalse( "Should not have 'Cannot resolve method' error for Runnable lambda with empty block",
      hasCannotResolveMethodError( highlights ) );
    assertFalse( "Should not have 'Incompatible types' error for Runnable lambda with empty block",
      hasIncompatibleTypesError( highlights ) );
  }
}