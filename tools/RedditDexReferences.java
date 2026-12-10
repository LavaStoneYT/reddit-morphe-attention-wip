import com.android.tools.smali.dexlib2.DexFileFactory;
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction;
import java.io.File;

/** Read-only DEX cross-reference survey; class descriptors are specific to the APK version. */
public final class RedditDexReferences {
    public static void main(String[] args) throws Exception {
        var container = DexFileFactory.loadDexContainer(new File(args[0]), null);
        String target = args[1];
        for (String entry : container.getDexEntryNames()) {
            for (var cls : container.getEntry(entry).getDexFile().getClasses()) {
                for (var method : cls.getMethods()) {
                    if (method.getImplementation() == null) continue;
                    for (var instruction : method.getImplementation().getInstructions()) {
                        if (instruction instanceof ReferenceInstruction ref && ref.getReference().toString().contains(target)) {
                            System.out.println(entry + "\t" + cls.getType() + "->" + method.getName() + method.getParameterTypes() + "\t" + ref.getReference());
                        }
                    }
                }
            }
        }
    }
}
