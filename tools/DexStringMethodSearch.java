import com.android.tools.smali.dexlib2.DexFileFactory;
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction;
import com.android.tools.smali.dexlib2.iface.reference.StringReference;
import java.io.File;
/** Static search of local DEX constant strings; emits no runtime content. */
public final class DexStringMethodSearch {
 public static void main(String[] a) throws Exception {
  var d=DexFileFactory.loadDexContainer(new File(a[0]),null);
  for(String n:d.getDexEntryNames()) for(var c:d.getEntry(n).getDexFile().getClasses()) for(var m:c.getMethods()) {
   if(m.getImplementation()==null)continue;
   for(var i:m.getImplementation().getInstructions()) if(i instanceof ReferenceInstruction r && r.getReference() instanceof StringReference s && s.getString().contains(a[1])) {
    System.out.println(n+" "+c.getType()+"->"+m.getName()+m.getParameterTypes()+" -> "+m.getReturnType()+" STRING="+s.getString());break;
   }
  }
 }
}
