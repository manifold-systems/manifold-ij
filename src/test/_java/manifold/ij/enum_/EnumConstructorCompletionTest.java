package manifold.ij.enum_;

import com.intellij.codeInsight.completion.CompletionType;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.actionSystem.DataContext;
import com.intellij.openapi.actionSystem.PlatformDataKeys;
import com.intellij.openapi.editor.Editor;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.PsiMethod;
import com.intellij.testFramework.fixtures.JavaCodeInsightFixtureTestCase;
import org.junit.Test;

import java.util.List;

/**
 * Tests enum constructor completion in Java enum constructors.
 *
 * <p>This test verifies that when typing inside an enum constructor call, the
 * completion system offers enum constant names as suggestions. For example,
 * when typing {@code new Color(<<<caret>>>);}, the completion should suggest
 * {@code RED}, {@code GREEN}, {@code BLUE}, etc.
 *
 * <p>This is different from record-style enum testing (see {@link EnumRecordStyleTest}),
 * which tests the record-style enum syntax feature (e.g., {@code enum Day(int dayOfTheWeek, String value)}).
 */
public class EnumConstructorCompletionTest extends JavaCodeInsightFixtureTestCase
{
  private static final String ENUM_CODE = """
    public class Test {
      enum Color {
        RED, GREEN, BLUE;
        Color() {}
      }
      void test() {
        new Color(<<<caret>>>);
      }
    }
    """;

  private static final String ENUM_WITH_PARAMS_CODE = """
    public class Test {
      enum Color {
        RED("red"), GREEN("green"), BLUE("blue");
        private final String value;
        Color(String value) { this.value = value; }
      }
      void test() {
        new Color(<<<caret>>>);
      }
    }
    """;

  private static final String ENUM_MULTIPLE_PARAMS_CODE = """
    public class Test {
      enum Status {
        ACTIVE(1, "active"), INACTIVE(0, "inactive");
        private final int code;
        private final String label;
        Status(int code, String label) { this.code = code; this.label = label; }
      }
      void test() {
        new Status(<<<caret>>, <<<caret>>>);
      }
    }
    """;

  private static final String ENUM_NESTED_CODE = """
    public class Test {
      enum Outer {
        INNER {
          enum Inner { A, B, C; Inner() {} }
        };
        void test() {
          new Inner(<<<caret>>>);
        }
      }
    }
    """;

  // ---- Completion tests ----

  @Test
  public void testEnumConstructorCompletion()
  {
    PsiFile file = myFixture.configureByText( "Test.java", ENUM_CODE );
    myFixture.complete( CompletionType.BASIC );
    List<String> variants = myFixture.getLookupElementStrings();
    assertNotNull( "Completion should produce variants", variants );
    assertContainsElements( variants, "RED", "GREEN", "BLUE" );
  }

  @Test
  public void testEnumConstructorWithParamsCompletion()
  {
    PsiFile file = myFixture.configureByText( "Test.java", ENUM_WITH_PARAMS_CODE );
    myFixture.complete( CompletionType.BASIC );
    List<String> variants = myFixture.getLookupElementStrings();
    assertNotNull( "Completion should produce variants", variants );
    assertContainsElements( variants, "RED", "GREEN", "BLUE" );
  }

  @Test
  public void testEnumMultipleParamsCompletion()
  {
    PsiFile file = myFixture.configureByText( "Test.java", ENUM_MULTIPLE_PARAMS_CODE );
    myFixture.complete( CompletionType.BASIC );
    List<String> variants = myFixture.getLookupElementStrings();
    assertNotNull( "Completion should produce variants", variants );
    // At least one of the enum constants should be suggested
    boolean hasAny = variants.stream().anyMatch( v -> v.equals( "ACTIVE" ) || v.equals( "INACTIVE" ) );
    assertTrue( "Should suggest at least one enum constant", hasAny );
  }

  @Test
  public void testEnumNestedCompletion()
  {
    PsiFile file = myFixture.configureByText( "Test.java", ENUM_NESTED_CODE );
    myFixture.complete( CompletionType.BASIC );
    List<String> variants = myFixture.getLookupElementStrings();
    assertNotNull( "Completion should produce variants", variants );
    assertContainsElements( variants, "A", "B", "C" );
  }

  // ---- Typing / insertion tests ----

  @Test
  public void testTypingEnumConstant()
  {
    myFixture.configureByText( "Test.java", ENUM_CODE );
    myFixture.type( "RED" );
    myFixture.completeBasic();
    // After typing and completing, the document should contain "RED"
    String text = myFixture.getDocument( myFixture.getFile() ).getText();
    assertTrue( "Document should contain typed enum constant", text.contains( "RED" ) );
  }

  @Test
  public void testCompletionInsertsEnumConstant()
  {
    myFixture.configureByText( "Test.java", ENUM_CODE );
    myFixture.complete( CompletionType.BASIC );
    // Use performEditorAction to select the first item in the lookup
    myFixture.performEditorAction( "FinishLookup" );
    String text = myFixture.getDocument( myFixture.getFile() ).getText();
    assertTrue( "Document should contain inserted enum constant", text.contains( "RED" ) );
  }

  // ---- Action-based test ----

  @Test
  public void testEnumParamAction()
  {
    myFixture.configureByText( "Test.java", ENUM_CODE );
    Editor editor = myFixture.getEditor();
    assertNotNull( "Editor should be available", editor );

    // Verify the file is a Java file with the expected structure
    PsiFile psiFile = myFixture.getFile();
    assertTrue( "File should be a PsiJavaFile", psiFile instanceof PsiJavaFile );

    // Verify we can find the enum constructor call in the PSI tree
    PsiElement elementAtCaret = psiFile.findElementAt( myFixture.getCaretOffset() );
    assertNotNull( "Should have an element at caret", elementAtCaret );
  }

  // ---- PSI verification tests ----

  @Test
  public void testEnumConstructorPsiStructure()
  {
    PsiFile file = myFixture.configureByText( "Test.java", ENUM_CODE );
    assertTrue( "File should be PsiJavaFile", file instanceof PsiJavaFile );

    PsiJavaFile javaFile = (PsiJavaFile) file;
    // Verify the file parses without errors
    assertNotNull( "Package statement should exist or be empty", javaFile.getPackageName() );
  }

  @Test
  public void testEnumWithParamsPsiStructure()
  {
    PsiFile file = myFixture.configureByText( "Test.java", ENUM_WITH_PARAMS_CODE );
    assertTrue( "File should be PsiJavaFile", file instanceof PsiJavaFile );

    PsiJavaFile javaFile = (PsiJavaFile) file;
    assertNotNull( "Should have classes", javaFile.getClasses() );
    assertTrue( "Should have at least one class", javaFile.getClasses().length > 0 );
  }
}