import com.android.tools.smali.dexlib2.DexFileFactory;
import com.android.tools.smali.dexlib2.iface.ClassDef;
import com.android.tools.smali.dexlib2.iface.Method;
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction;
import com.android.tools.smali.dexlib2.iface.reference.StringReference;
import java.io.File;

/** Read-only survey of strings and class signatures in a local APK; emits no user content. */
public class RedditDexSurvey {
 public static void main(String[] args) throws Exception {
  var container=DexFileFactory.loadDexContainer(new File(args[0]),null);
  for (String entry : container.getDexEntryNames()) {
   var dex=container.getEntry(entry).getDexFile();
   for (ClassDef cls:dex.getClasses()) for (Method method:cls.getMethods()) {
    if (method.getImplementation()==null) continue;
    for (var ins:method.getImplementation().getInstructions()) {
     if (ins instanceof ReferenceInstruction ri && ri.getReference() instanceof StringReference sr) {
      String text=sr.getString();
      if (text.contains("PostTitleElement(linkId=") || text.contains("PostMetadataCell(") || text.contains("PostVideoElement(linkId=") || text.contains("FeedContext(onEvent=") || text.contains("FeedScreen(") || text.contains("PostCell(") || text.contains("PostFeedItem(")) {
       System.out.println(entry+"\t"+cls.getType()+"\t"+method.getName()+"\t"+text);
       for (var f:cls.getFields()) System.out.println("  FIELD "+f.getType()+" "+f.getName());
       break;
      }
     }
    }
   }
  }
 }
}
