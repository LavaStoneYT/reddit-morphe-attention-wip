import com.android.tools.smali.dexlib2.DexFileFactory;
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction;
import java.io.File;
/** Read-only DEX structure; intended only for classes identified by the APK survey. */
public class RedditDexClassDetails {
 public static void main(String[] args) throws Exception {
  var container=DexFileFactory.loadDexContainer(new File(args[0]),null);
  for (String entry:container.getDexEntryNames()) for (var c:container.getEntry(entry).getDexFile().getClasses()) {
   if (!c.getType().equals(args[1])) continue;
   System.out.println("CLASS "+entry+" "+c.getType()+" extends "+c.getSuperclass());
   for(var f:c.getFields())System.out.println("FIELD "+f.getType()+" "+f.getName()+" flags="+f.getAccessFlags());
   for(var m:c.getMethods()) {
    System.out.println("METHOD "+m.getName()+m.getParameterTypes()+" -> "+m.getReturnType());
    if (m.getImplementation()==null || !(m.getName().equals("<init>") || m.getName().equals("toString"))) continue;
    for(var ins:m.getImplementation().getInstructions()) {
      String regs = ins instanceof TwoRegisterInstruction a ? " v"+a.getRegisterA()+",v"+a.getRegisterB() : ins instanceof OneRegisterInstruction a ? " v"+a.getRegisterA() : "";
      if (ins instanceof ReferenceInstruction ri) System.out.println("  "+ins.getOpcode()+regs+" "+ri.getReference());
    }
   }
  }
 }
}
