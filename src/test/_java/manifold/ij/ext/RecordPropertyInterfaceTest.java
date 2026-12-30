package manifold.ij.ext;

import com.intellij.codeInsight.daemon.impl.HighlightInfo;
import com.intellij.lang.annotation.HighlightSeverity;
import java.util.List;
import manifold.ij.AbstractManifoldCodeInsightTest;

public class RecordPropertyInterfaceTest extends AbstractManifoldCodeInsightTest
{
  public void testRecordImplementsInterfaceProperty_NoError()
  {
    // Copy the interface file first
    myFixture.copyFileToProject( "ext/highlight/MyInterface.java" );
    // Configure the record file
    myFixture.configureByFile( "ext/highlight/TestRecord.java" );
    
    // Get highlighting info - should not have any errors about implementing abstract method
    List<HighlightInfo> highlightInfos = myFixture.doHighlighting( HighlightSeverity.ERROR );
    
    // Check that there are no errors about "must implement abstract method"
    for( HighlightInfo info : highlightInfos )
    {
      String description = info.getDescription();
      if( description != null && description.contains( "must implement abstract method" ) )
      {
        fail( "Unexpected error: " + description );
      }
    }
  }
}