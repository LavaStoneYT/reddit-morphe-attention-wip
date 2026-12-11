import com.android.tools.smali.dexlib2.DexFileFactory;
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction;
import com.android.tools.smali.dexlib2.iface.reference.StringReference;
import java.io.File;
/** Lists structural feed-element metadata, never runtime or user content. */
public final class FeedSubtypeSurvey {
 public static void main(String[] args) throws Exception {
  var c=DexFileFactory.loadDexContainer(new File(args[0]),null);
  for(String dex:c.getDexEntryNames()) for(var cls:c.getEntry(dex).getDexFile().getClasses()) {
   if(!args[1].equals(cls.getSuperclass())) continue;
   System.out.print("CLASS "+dex+" "+cls.getType());
   for(var m:cls.getMethods()) if(m.getName().equals("toString")&&m.getImplementation()!=null) {
    for(var ins:m.getImplementation().getInstructions()) if(ins instanceof ReferenceInstruction r && r.getReference() instanceof StringReference s) {
     String v=s.getString(); if(v.contains("(")) System.out.print(" STRING="+v.replace('\n',' '));
    }
   }
   System.out.println(); for(var f:cls.getFields()) System.out.println("  FIELD "+f.getName()+" "+f.getType());
  }
 }
}
