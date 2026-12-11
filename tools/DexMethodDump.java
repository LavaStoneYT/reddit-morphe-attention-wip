import com.android.tools.smali.dexlib2.DexFileFactory;
import com.android.tools.smali.dexlib2.iface.instruction.*;
import java.io.File;
/** Instruction-level structural dump for a targeted local DEX method. */
public final class DexMethodDump {
 public static void main(String[] a) throws Exception {
  var c=DexFileFactory.loadDexContainer(new File(a[0]),null);
  for(String d:c.getDexEntryNames()) for(var cls:c.getEntry(d).getDexFile().getClasses()) {
   if(!cls.getType().equals(a[1])) continue;
   for(var m:cls.getMethods()) {
    if(!m.getName().equals(a[2]) || m.getImplementation()==null)continue;
    System.out.println("METHOD "+d+" "+cls.getType()+"->"+m.getName()+m.getParameterTypes()+" "+m.getReturnType()+" registers="+m.getImplementation().getRegisterCount());
    int addr=0;for(var i:m.getImplementation().getInstructions()) {
     var t=new StringBuilder(String.format("%04x %-26s",addr,i.getOpcode().name));
     if(i instanceof FiveRegisterInstruction f) {int n=f.getRegisterCount();int[] regs={f.getRegisterC(),f.getRegisterD(),f.getRegisterE(),f.getRegisterF(),f.getRegisterG()};for(int k=0;k<n;k++)t.append(" v").append(regs[k]);}
     else if(i instanceof RegisterRangeInstruction x)t.append(" v").append(x.getStartRegister()).append("..").append(x.getStartRegister()+x.getRegisterCount()-1);
     else if(i instanceof ThreeRegisterInstruction x)t.append(" v").append(x.getRegisterA()).append(",v").append(x.getRegisterB()).append(",v").append(x.getRegisterC());
     else if(i instanceof TwoRegisterInstruction x)t.append(" v").append(x.getRegisterA()).append(",v").append(x.getRegisterB());
     else if(i instanceof OneRegisterInstruction x)t.append(" v").append(x.getRegisterA());
     if(i instanceof ReferenceInstruction x)t.append(" ").append(x.getReference());
     if(i instanceof OffsetInstruction x)t.append(" -> ").append(String.format("%04x",addr+x.getCodeOffset()));
     if(i instanceof NarrowLiteralInstruction x)t.append(" #").append(x.getNarrowLiteral());
     System.out.println(t);addr+=i.getCodeUnits();
    }
   }
  }
 }
}
