package manifold.ij.ext;

import com.intellij.codeInsight.daemon.impl.HighlightInfo;
import com.intellij.lang.annotation.HighlightSeverity;
import java.util.List;
import manifold.ij.AbstractManifoldCodeInsightTest;

public class MethodRefWithOptionalParamsTest extends AbstractManifoldCodeInsightTest
{
  public void testMethodRefWithOptionalParams()
  {
    // Test that method references to constructors with optional parameters don't produce errors
    myFixture.configureByText( "Foo.java", 
      "public class Foo {\n" +
      "    public Foo(String foobar=\"\", int bar, String test=\"\") {\n" +
      "        // constructor body\n" +
      "    }\n" +
      "}\n" );
    
    myFixture.configureByText( "Test.java",
      "import java.util.stream.Stream;\n" +
      "\n" +
      "public class Test {\n" +
      "    public Test() {\n" +
      "        Stream.of(1, 2).map(Foo::new).toList();\n" +
      "    }\n" +
      "}\n" );
    
    // Check that there are no errors related to "Bad return type in method reference"
    List<HighlightInfo> highlightInfos = myFixture.doHighlighting( HighlightSeverity.ERROR );
    
    // Filter out any errors that might be unrelated to our fix
    boolean hasMethodRefError = highlightInfos.stream()
      .anyMatch( info -> info.getDescription() != null && 
                         info.getDescription().contains( "Bad return type in method reference" ) );
    
    assertFalse( "Should not have 'Bad return type in method reference' error for method ref with optional params", 
                 hasMethodRefError );
  }
  
  public void testMethodRefWithOptionalParamsMethod()
  {
    // Test that method references to methods with optional parameters don't produce errors
    myFixture.configureByText( "Bar.java", 
      "public class Bar {\n" +
      "    public void process(int value, String label=\"default\") {\n" +
      "        // method body\n" +
      "    }\n" +
      "}\n" );
    
    myFixture.configureByText( "Test2.java",
      "import java.util.function.IntConsumer;\n" +
      "import java.util.stream.Stream;\n" +
      "\n" +
      "public class Test2 {\n" +
      "    public Test2() {\n" +
      "        Bar bar = new Bar();\n" +
      "        Stream.of(1, 2).forEach(bar::process);\n" +
      "    }\n" +
      "}\n" );
    
    // Check that there are no errors related to "Bad return type in method reference"
    List<HighlightInfo> highlightInfos = myFixture.doHighlighting( HighlightSeverity.ERROR );
    
    // Filter out any errors that might be unrelated to our fix
    boolean hasMethodRefError = highlightInfos.stream()
      .anyMatch( info -> info.getDescription() != null && 
                         info.getDescription().contains( "Bad return type in method reference" ) );
    
    assertFalse( "Should not have 'Bad return type in method reference' error for method ref with optional params", 
                 hasMethodRefError );
  }

  public void testGenuineMethodRefTypeErrorStillReportedForMethodWithOptionalparams()
  {
    // A genuine "Bad return type in method reference" error (no optional params involved) must still be reported,
    // so the filter does not over-suppress.
    // Test that method references to constructors with optional parameters don't produce errors
    myFixture.configureByText( "Foo.java",
      "public class Foo {\n" +
        "  public Foo(String foobar=, int bar, String test=\"\") {\n" +
        "    // constructor body\n" +
        "  }\n" +
        "}\n" );

    myFixture.configureByText( "Test.java",
      "import java.util.stream.Stream;\n" +
      "public class Test {\n" +
      "    public Test() {\n" +
      "        Stream.of(1, 2).map(Foo::new).toList();\n" +
      "    }\n" +
      "}\n" );

    List<HighlightInfo> highlightInfos = myFixture.doHighlighting( HighlightSeverity.ERROR );

    boolean hasMethodRefError = highlightInfos.stream()
      .anyMatch( info -> info.getDescription() != null &&
                         info.getDescription().contains( "Bad return type in method reference" ) );

    assertTrue( "Genuine 'Bad return type in method reference' error should still be reported",
                hasMethodRefError );
  }
  
  public void testGenuineMethodRefTypeErrorStillReportedForMethodWithoutOptionalparams()
  {
    // A genuine "Bad return type in method reference" error (no optional params involved) must still be reported,
    // so the filter does not over-suppress.
    // Test that method references to constructors with optional parameters don't produce errors
    myFixture.configureByText( "Foo.java",
      "public class Foo {\n" +
        "  public Foo(String foobar=, int bar, String test) {\n" +
        "    // constructor body\n" +
        "  }\n" +
        "}\n" );

    myFixture.configureByText( "Test.java",
      "import java.util.stream.Stream;\n" +
      "public class Test {\n" +
      "    public Test() {\n" +
      "        Stream.of(1, 2).map(Foo::new).toList();\n" +
      "    }\n" +
      "}\n" );

    List<HighlightInfo> highlightInfos = myFixture.doHighlighting( HighlightSeverity.ERROR );

    boolean hasMethodRefError = highlightInfos.stream()
      .anyMatch( info -> info.getDescription() != null &&
                         info.getDescription().contains( "Bad return type in method reference" ) );

    assertTrue( "Genuine 'Bad return type in method reference' error should still be reported",
                hasMethodRefError );
  }
}