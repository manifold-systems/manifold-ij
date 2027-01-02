package manifold.ij.ext;

import com.intellij.codeInsight.lookup.LookupElement;
import manifold.ij.AbstractManifoldCodeInsightTest;

import java.util.Arrays;
import java.util.List;

/**
 * Tests for content assistance (completion) of lambda parameters used as named arguments within a tuple expression,
 * e.g. {@code new Foo(fooFunction: s -> s.length() * 2);} where {@code Foo} declares
 * {@code public Foo(Function<String, Integer> fooFunction, boolean bar = false)}.
 *
 * <p>The lambda parameter {@code s} should be recognized as a {@code String}, so completion on {@code s.} should
 * offer {@code String} members such as {@code length} and {@code charAt}.
 */
public class TupleLambdaCompletionTest extends AbstractManifoldCodeInsightTest
{
  public void testLambdaParameterCompletionInNamedTupleValue() throws Exception
  {
    String code = """
      import manifold.rt.api.Function;

      class Foo {
        Foo(Function<String, Integer> fooFunction, boolean bar = false) {}
      }

      class Test {
        void test() {
          new Foo(fooFunction: s -> s.<caret>);
        }
      }
      """;

    myFixture.configureByText( "Test.java", code );
    LookupElement[] complete = myFixture.completeBasic();
    List<String> strings = myFixture.getLookupElementStrings();

    // The lambda parameter 's' should be recognized as a String, so String members should be offered
    assertTrue( "Expected String members in completion, got: " + strings,
                 strings != null && strings.containsAll( Arrays.asList( "length", "charAt" ) ) );
  }

  public void testBiFunctionFirstParameterCompletion() throws Exception
  {
    // The first lambda parameter 't' should be recognized as an Integer, so Integer members should be offered
    String code = """
      import java.util.function.BiFunction;

      class Foo {
        Foo(BiFunction<Integer, String, Boolean> fooFunction, boolean bar = false) {}
      }

      class Test {
        void test() {
          new Foo(fooFunction: (t, s) -> t.<caret>);
        }
      }
      """;

    myFixture.configureByText( "Test.java", code );
    myFixture.completeBasic();
    List<String> strings = myFixture.getLookupElementStrings();

    assertTrue( "Expected Integer members in completion, got: " + strings,
                 strings != null && strings.containsAll( Arrays.asList( "intValue", "compareTo" ) ) );
  }

  public void testBiFunctionSecondParameterCompletion() throws Exception
  {
    // The second lambda parameter 's' should be recognized as a String, so String members should be offered
    String code = """
      import java.util.function.BiFunction;

      class Foo {
        Foo(BiFunction<Integer, String, Boolean> fooFunction, boolean bar = false) {}
      }

      class Test {
        void test() {
          new Foo(fooFunction: (t, s) -> s.<caret>);
        }
      }
      """;

    myFixture.configureByText( "Test.java", code );
    myFixture.completeBasic();
    List<String> strings = myFixture.getLookupElementStrings();

    assertTrue( "Expected String members in completion, got: " + strings,
                 strings != null && strings.containsAll( Arrays.asList( "length", "charAt" ) ) );
  }

  public void testBiFunctionSecondParameterMemberChainCompletion() throws Exception
  {
    // Completion on a member access chain rooted at the second lambda parameter should still offer
    // members of the parameter's type (String), e.g. s.length()
    String code = """
      import java.util.function.BiFunction;

      class Foo {
        Foo(BiFunction<Integer, String, Boolean> fooFunction, boolean bar = false) {}
      }

      class Test {
        void test() {
          new Foo(fooFunction: (t, s) -> s.trim().<caret>);
        }
      }
      """;

    myFixture.configureByText( "Test.java", code );
    myFixture.completeBasic();
    List<String> strings = myFixture.getLookupElementStrings();

    // s.trim() returns a String, but the contributor types the parameter itself (String), so String
    // members are offered for the chain rooted at s
    assertTrue( "Expected String members in completion for member chain, got: " + strings,
                 strings != null && strings.contains( "length" ) );
  }
}