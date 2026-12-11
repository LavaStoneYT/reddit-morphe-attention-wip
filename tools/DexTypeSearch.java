import com.android.tools.smali.dexlib2.DexFileFactory;
import java.io.File;
/** Read-only search of class descriptors and method signatures in a local APK. */
public final class DexTypeSearch {
 public static void main(String[] a) throws Exception {
  var c=DexFileFactory.loadDexContainer(new File(a[0]),null);
  for(String d:c.getDexEntryNames()) for(var cls:c.getEntry(d).getDexFile().getClasses()) {
   if(!cls.getType().contains(a[1])) continue;
   System.out.println("CLASS "+d+" "+cls.getType()+" extends "+cls.getSuperclass());
   for(var m:cls.getMethods()) if(m.getName().contains(a.length>2?a[2]:""))System.out.println("  "+m.getName()+m.getParameterTypes()+" -> "+m.getReturnType());
  }
 }
}
