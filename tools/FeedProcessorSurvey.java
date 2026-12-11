import com.android.tools.smali.dexlib2.DexFileFactory;
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction;
import java.io.File;
import java.util.List;

/** Read-only survey of a version-specific feed-page processor fingerprint. */
public final class FeedProcessorSurvey {
  public static void main(String[] args) throws Exception {
    var container = DexFileFactory.loadDexContainer(new File(args[0]), null);
    var params = List.of("Lcom/reddit/feeds/data/FeedType;", "Ljava/util/List;", "Ljava/util/List;");
    for (String entry : container.getDexEntryNames()) for (var cls : container.getEntry(entry).getDexFile().getClasses()) {
      for (var m : cls.getMethods()) {
        if (!m.getReturnType().equals("Lkotlin/Pair;") || !m.getParameterTypes().stream().map(Object::toString).toList().equals(params) || m.getImplementation() == null) continue;
        boolean pair = false;
        for (var ins : m.getImplementation().getInstructions()) if (ins instanceof ReferenceInstruction r && r.getReference().toString().contains("Lkotlin/Pair;-><init>")) pair = true;
        if (!pair) continue;
        System.out.println("FOUND " + entry + " " + cls.getType() + "->" + m.getName() + m.getParameterTypes() + " " + m.getReturnType());
        for (var ins : m.getImplementation().getInstructions()) if (ins instanceof ReferenceInstruction r) System.out.println("  " + ins.getOpcode() + " " + r.getReference());
      }
    }
  }
}
