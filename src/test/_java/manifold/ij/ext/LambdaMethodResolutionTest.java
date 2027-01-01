package manifold.ij.ext;

import com.intellij.codeInsight.daemon.impl.HighlightInfo;
import com.intellij.lang.annotation.HighlightSeverity;
import com.intellij.psi.PsiFile;
import manifold.ij.AbstractManifoldCodeInsightTest;
import manifold.ij.extensions.ManHighlightInfoFilter;
import org.junit.Test;

import java.util.List;

import static com.intellij.testFramework.UsefulTestCase.assertFalse;
import static com.intellij.testFramework.UsefulTestCase.assertTrue;

/**
 * Tests for filtering "Cannot resolve method" errors in lambda expressions and method references
 * within Manifold tuple expressions.
 */
public class LambdaMethodResolutionTest extends AbstractManifoldCodeInsightTest
{
  private ManHighlightInfoFilter myFilter;

  @Override
  protected void setUp() throws Exception
  {
    super.setUp();
    myFilter = new ManHighlightInfoFilter();
  }

  @Test
  public void testMethodReferenceWithLabel()
  {
    // new Foo(fooFunction:String::length); // No error
    String code = """
      import manifold.rt.api.Function;
      
      class Foo {
        Foo(Function<String, Integer> fooFunction) {}
      }
      
      class Test {
        void test() {
          new Foo(fooFunction: String::length);
        }
      }
      """;
    
    PsiFile file = myFixture.configureByText("Test.java", code);
    List<HighlightInfo> highlights = myFixture.doHighlighting();
    
    // Should not have "Cannot resolve method" error
    boolean hasCannotResolveError = highlights.stream()
      .anyMatch(h -> h.getDescription() != null && 
                     h.getDescription().startsWith("Cannot resolve method") &&
                     h.getSeverity() == HighlightSeverity.ERROR);
    
    assertFalse("Should not have 'Cannot resolve method' error for valid method reference", hasCannotResolveError);
  }

  @Test
  public void testLambdaWithLabelAndMethodCall()
  {
    // new Foo(fooFunction:s -> s.length() * 2); // No error
    String code = """
      import manifold.rt.api.Function;
      
      class Foo {
        Foo(Function<String, Integer> fooFunction) {}
      }
      
      class Test {
        void test() {
          new Foo(fooFunction: s -> s.length() * 2);
        }
      }
      """;
    
    PsiFile file = myFixture.configureByText("Test.java", code);
    List<HighlightInfo> highlights = myFixture.doHighlighting();
    
    // Should not have "Cannot resolve method" error
    boolean hasCannotResolveError = highlights.stream()
      .anyMatch(h -> h.getDescription() != null && 
                     h.getDescription().startsWith("Cannot resolve method") &&
                     h.getSeverity() == HighlightSeverity.ERROR);
    
    assertFalse("Should not have 'Cannot resolve method' error for valid lambda with method call", hasCannotResolveError);
  }

  @Test
  public void testMethodReferenceWithoutLabel()
  {
    // new Foo(String::length); // No error
    String code = """
      import manifold.rt.api.Function;
      
      class Foo {
        Foo(Function<String, Integer> function) {}
      }
      
      class Test {
        void test() {
          new Foo(String::length);
        }
      }
      """;
    
    PsiFile file = myFixture.configureByText("Test.java", code);
    List<HighlightInfo> highlights = myFixture.doHighlighting();
    
    // Should not have "Cannot resolve method" error
    boolean hasCannotResolveError = highlights.stream()
      .anyMatch(h -> h.getDescription() != null && 
                     h.getDescription().startsWith("Cannot resolve method") &&
                     h.getSeverity() == HighlightSeverity.ERROR);
    
    assertFalse("Should not have 'Cannot resolve method' error for valid method reference without label", hasCannotResolveError);
  }

  @Test
  public void testLambdaWithoutLabel()
  {
    // new Foo(s -> s.length()); // No error
    String code = """
      import manifold.rt.api.Function;
      
      class Foo {
        Foo(Function<String, Integer> function) {}
      }
      
      class Test {
        void test() {
          new Foo(s -> s.length());
        }
      }
      """;
    
    PsiFile file = myFixture.configureByText("Test.java", code);
    List<HighlightInfo> highlights = myFixture.doHighlighting();
    
    // Should not have "Cannot resolve method" error
    boolean hasCannotResolveError = highlights.stream()
      .anyMatch(h -> h.getDescription() != null && 
                     h.getDescription().startsWith("Cannot resolve method") &&
                     h.getSeverity() == HighlightSeverity.ERROR);
    
    assertFalse("Should not have 'Cannot resolve method' error for valid lambda without label", hasCannotResolveError);
  }

  @Test
  public void testLambdaWithInvalidMethodCallWithLabel()
  {
    // new Foo(fooFunction:s -> s.length(2) * 2); // error
    String code = """
      import manifold.rt.api.Function;
      
      class Foo {
        Foo(Function<String, Integer> fooFunction) {}
      }
      
      class Test {
        void test() {
          new Foo(fooFunction: s -> s.length(2) * 2);
        }
      }
      """;
    
    PsiFile file = myFixture.configureByText("Test.java", code);
    List<HighlightInfo> highlights = myFixture.doHighlighting();
    
    // Should have "Cannot resolve method" error because String.length() takes no arguments
    boolean hasCannotResolveError = highlights.stream()
      .anyMatch(h -> h.getDescription() != null && 
                     h.getDescription().startsWith("Cannot resolve method") &&
                     h.getSeverity() == HighlightSeverity.ERROR);
    
    assertTrue("Should have 'Cannot resolve method' error for invalid method call with arguments", hasCannotResolveError);
  }

  @Test
  public void testLambdaWithInvalidMethodCallWithoutLabel()
  {
    // new Foo(s -> s.length(2)); // error
    String code = """
      import manifold.rt.api.Function;
      
      class Foo {
        Foo(Function<String, Integer> function) {}
      }
      
      class Test {
        void test() {
          new Foo(s -> s.length(2));
        }
      }
      """;
    
    PsiFile file = myFixture.configureByText("Test.java", code);
    List<HighlightInfo> highlights = myFixture.doHighlighting();
    
    // Should have "Cannot resolve method" error because String.length() takes no arguments
    boolean hasCannotResolveError = highlights.stream()
      .anyMatch(h -> h.getDescription() != null && 
                     h.getDescription().startsWith("Cannot resolve method") &&
                     h.getSeverity() == HighlightSeverity.ERROR);
    
    assertTrue("Should have 'Cannot resolve method' error for invalid method call with arguments", hasCannotResolveError);
  }

  @Test
  public void testLambdaWithValidMethodCallDifferentTypes()
  {
    // Test with different functional interface types
    String code = """
      import java.util.function.Consumer;
      
      class Foo {
        Foo(Consumer<String> consumer) {}
      }
      
      class Test {
        void test() {
          new Foo(s -> s.length());
        }
      }
      """;
    
    PsiFile file = myFixture.configureByText("Test.java", code);
    List<HighlightInfo> highlights = myFixture.doHighlighting();
    
    // Should not have "Cannot resolve method" error
    boolean hasCannotResolveError = highlights.stream()
      .anyMatch(h -> h.getDescription() != null && 
                     h.getDescription().startsWith("Cannot resolve method") &&
                     h.getSeverity() == HighlightSeverity.ERROR);
    
    assertFalse("Should not have 'Cannot resolve method' error for valid method call on different type", hasCannotResolveError);
  }

  @Test
  public void testLambdaWithInvalidMethodCallDifferentTypes()
  {
    // Test with different functional interface types and invalid method
    String code = """
      import java.util.function.Consumer;
      
      class Foo {
        Foo(Consumer<String> consumer) {}
      }
      
      class Test {
        void test() {
          new Foo(s -> s.invalidMethod());
        }
      }
      """;
    
    PsiFile file = myFixture.configureByText("Test.java", code);
    List<HighlightInfo> highlights = myFixture.doHighlighting();
    
    // Should have "Cannot resolve method" error
    boolean hasCannotResolveError = highlights.stream()
      .anyMatch(h -> h.getDescription() != null && 
                     h.getDescription().startsWith("Cannot resolve method") &&
                     h.getSeverity() == HighlightSeverity.ERROR);
    
    assertTrue("Should have 'Cannot resolve method' error for invalid method call", hasCannotResolveError);
  }

  @Test
  public void testMethodReferenceWithInvalidMethod()
  {
    // Test method reference to non-existent method
    String code = """
      import manifold.rt.api.Function;
      
      class Foo {
        Foo(Function<String, Integer> fooFunction) {}
      }
      
      class Test {
        void test() {
          new Foo(fooFunction: String::invalidMethod);
        }
      }
      """;
    
    PsiFile file = myFixture.configureByText("Test.java", code);
    List<HighlightInfo> highlights = myFixture.doHighlighting();
    
    // Should have "Cannot resolve method" error
    boolean hasCannotResolveError = highlights.stream()
      .anyMatch(h -> h.getDescription() != null && 
                     h.getDescription().startsWith("Cannot resolve method") &&
                     h.getSeverity() == HighlightSeverity.ERROR);
    
    assertTrue("Should have 'Cannot resolve method' error for invalid method reference", hasCannotResolveError);
  }

  @Test
  public void testLambdaWithComplexExpression()
  {
    // Test lambda with more complex expression
    String code = """
      import manifold.rt.api.Function;
      
      class Foo {
        Foo(Function<String, Integer> fooFunction) {}
      }
      
      class Test {
        void test() {
          new Foo(fooFunction: s -> s.length() + s.hashCode() * 2);
        }
      }
      """;
    
    PsiFile file = myFixture.configureByText("Test.java", code);
    List<HighlightInfo> highlights = myFixture.doHighlighting();
    
    // Should not have "Cannot resolve method" error
    boolean hasCannotResolveError = highlights.stream()
      .anyMatch(h -> h.getDescription() != null && 
                     h.getDescription().startsWith("Cannot resolve method") &&
                     h.getSeverity() == HighlightSeverity.ERROR);
    
    assertFalse("Should not have 'Cannot resolve method' error for complex valid expression", hasCannotResolveError);
  }

  @Test
  public void testLambdaWithChainedMethodCalls()
  {
    // Test lambda with chained method calls
    String code = """
      import manifold.rt.api.Function;
      
      class Foo {
        Foo(Function<String, Integer> fooFunction) {}
      }
      
      class Test {
        void test() {
          new Foo(fooFunction: s -> s.trim().length());
        }
      }
      """;
    
    PsiFile file = myFixture.configureByText("Test.java", code);
    List<HighlightInfo> highlights = myFixture.doHighlighting();
    
    // Should not have "Cannot resolve method" error
    boolean hasCannotResolveError = highlights.stream()
      .anyMatch(h -> h.getDescription() != null && 
                     h.getDescription().startsWith("Cannot resolve method") &&
                     h.getSeverity() == HighlightSeverity.ERROR);
    
    assertFalse("Should not have 'Cannot resolve method' error for chained method calls", hasCannotResolveError);
  }

  @Test
  public void testBiFunctionLambdaOnFirstParameter()
  {
    // new Foo(fooFunction:(t, s) -> t.hashCode() + s.length()); // No error -- t is Integer, s is String
    String code = """
      import java.util.function.BiFunction;

      class Foo {
        Foo(BiFunction<Integer, String, Boolean> fooFunction) {}
      }

      class Test {
        void test() {
          new Foo(fooFunction: (t, s) -> t.hashCode() + s.length() > 0);
        }
      }
      """;

    PsiFile file = myFixture.configureByText("Test.java", code);
    List<HighlightInfo> highlights = myFixture.doHighlighting();

    boolean hasCannotResolveError = highlights.stream()
      .anyMatch(h -> h.getDescription() != null &&
                     h.getDescription().startsWith("Cannot resolve method") &&
                     h.getSeverity() == HighlightSeverity.ERROR);

    assertFalse("Should not have 'Cannot resolve method' error for valid BiFunction lambda", hasCannotResolveError);
  }

  @Test
  public void testBiFunctionLambdaOnSecondParameter()
  {
    // The second lambda parameter should be typed as String, so s.length() resolves
    String code = """
      import java.util.function.BiFunction;

      class Foo {
        Foo(BiFunction<Integer, String, Boolean> fooFunction) {}
      }

      class Test {
        void test() {
          new Foo(fooFunction: (t, s) -> s.length() > t);
        }
      }
      """;

    PsiFile file = myFixture.configureByText("Test.java", code);
    List<HighlightInfo> highlights = myFixture.doHighlighting();

    boolean hasCannotResolveError = highlights.stream()
      .anyMatch(h -> h.getDescription() != null &&
                     h.getDescription().startsWith("Cannot resolve method") &&
                     h.getSeverity() == HighlightSeverity.ERROR);

    assertFalse("Should not have 'Cannot resolve method' error for valid BiFunction lambda on second parameter", hasCannotResolveError);
  }

  @Test
  public void testBiFunctionLambdaWithOptionalParams()
  {
    // BiFunction lambda as a named argument alongside an optional parameter
    String code = """
      import java.util.function.BiFunction;

      class Foo {
        Foo(BiFunction<Integer, String, Boolean> fooFunction, boolean bar = false) {}
      }

      class Test {
        void test() {
          new Foo(fooFunction: (t, s) -> s.length() * 2 > t);
        }
      }
      """;

    PsiFile file = myFixture.configureByText("Test.java", code);
    List<HighlightInfo> highlights = myFixture.doHighlighting();

    boolean hasCannotResolveError = highlights.stream()
      .anyMatch(h -> h.getDescription() != null &&
                     h.getDescription().startsWith("Cannot resolve method") &&
                     h.getSeverity() == HighlightSeverity.ERROR);
    boolean hasIncompatibleTypesError = highlights.stream()
      .anyMatch(h -> h.getDescription() != null &&
                     h.getDescription().startsWith("Incompatible types") &&
                     h.getSeverity() == HighlightSeverity.ERROR);

    assertFalse("Should not have 'Cannot resolve method' error for BiFunction lambda with optional params", hasCannotResolveError);
    assertFalse("Should not have 'Incompatible types' error for valid BiFunction lambda", hasIncompatibleTypesError);
  }

  @Test
  public void testBiFunctionLambdaInvalidMethodCall()
  {
    // s is a String, so s.length(2) is invalid
    String code = """
      import java.util.function.BiFunction;

      class Foo {
        Foo(BiFunction<Integer, String, Boolean> fooFunction) {}
      }

      class Test {
        void test() {
          new Foo(fooFunction: (t, s) -> s.length(2) > t);
        }
      }
      """;

    PsiFile file = myFixture.configureByText("Test.java", code);
    List<HighlightInfo> highlights = myFixture.doHighlighting();

    boolean hasCannotResolveError = highlights.stream()
      .anyMatch(h -> h.getDescription() != null &&
                     h.getDescription().startsWith("Cannot resolve method") &&
                     h.getSeverity() == HighlightSeverity.ERROR);

    assertTrue("Should have 'Cannot resolve method' error for invalid method call on BiFunction lambda parameter", hasCannotResolveError);
  }

  @Test
  public void testBiFunctionLambdaWrongArity()
  {
    // BiFunction's abstract method takes 2 parameters, so a 1-parameter lambda is incompatible
    String code = """
      import java.util.function.BiFunction;

      class Foo {
        Foo(BiFunction<Integer, String, Boolean> fooFunction) {}
      }

      class Test {
        void test() {
          new Foo(fooFunction: s -> s.length() > 0);
        }
      }
      """;

    PsiFile file = myFixture.configureByText("Test.java", code);
    List<HighlightInfo> highlights = myFixture.doHighlighting();

    boolean hasIncompatibleTypesError = highlights.stream()
      .anyMatch(h -> h.getDescription() != null &&
                     h.getDescription().startsWith("Incompatible types") &&
                     h.getSeverity() == HighlightSeverity.ERROR);

    assertTrue("Should have 'Incompatible types' error for BiFunction lambda with wrong arity", hasIncompatibleTypesError);
  }

  @Test
  public void testBiFunctionMethodReference()
  {
    // Integer::compareTo matches BiFunction<Integer, Integer, Integer>'s abstract method
    String code = """
      import java.util.function.BiFunction;

      class Foo {
        Foo(BiFunction<Integer, Integer, Integer> fooFunction) {}
      }

      class Test {
        void test() {
          new Foo(fooFunction: Integer::compareTo);
        }
      }
      """;

    PsiFile file = myFixture.configureByText("Test.java", code);
    List<HighlightInfo> highlights = myFixture.doHighlighting();

    boolean hasCannotResolveError = highlights.stream()
      .anyMatch(h -> h.getDescription() != null &&
                     h.getDescription().startsWith("Cannot resolve method") &&
                     h.getSeverity() == HighlightSeverity.ERROR);

    assertFalse("Should not have 'Cannot resolve method' error for valid BiFunction method reference", hasCannotResolveError);
  }

  @Test
  public void testLambdaWithChainedMethodCallsInvalid()
  {
    // Test lambda with chained method calls where one is invalid
    String code = """
      import manifold.rt.api.Function;
      
      class Foo {
        Foo(Function<String, Integer> fooFunction) {}
      }
      
      class Test {
        void test() {
          new Foo(fooFunction: s -> s.invalidMethod().length());
        }
      }
      """;
    
    PsiFile file = myFixture.configureByText("Test.java", code);
    List<HighlightInfo> highlights = myFixture.doHighlighting();
    
    // Should have "Cannot resolve method" error
    boolean hasCannotResolveError = highlights.stream()
      .anyMatch(h -> h.getDescription() != null && 
                     h.getDescription().startsWith("Cannot resolve method") &&
                     h.getSeverity() == HighlightSeverity.ERROR);
    
    assertTrue("Should have 'Cannot resolve method' error for invalid chained method call", hasCannotResolveError);
  }
}