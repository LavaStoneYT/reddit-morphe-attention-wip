import java.lang.reflect.*;
import java.util.*;
/** Synthetic ART proof of grouped row filtering in native processor; not an authenticated feed. */
public final class DownstreamRunner {
  @SuppressWarnings({"unchecked", "rawtypes"})
  public static void main(String[] ignored) throws Exception {
    Class<?> unsafeType=Class.forName("sun.misc.Unsafe");
    Field singleton=unsafeType.getDeclaredField("theUnsafe"); singleton.setAccessible(true);
    Object unsafe=singleton.get(null); Method allocate=unsafeType.getMethod("allocateInstance",Class.class);
    Class<?> processorClass=Class.forName("vf80"), flagsClass=Class.forName("xyi"), delegateClass=Class.forName("jv6"), stateInterface=Class.forName("kar");
    if(!stateInterface.isInterface()) throw new AssertionError("expected state interface");
    Object state=Proxy.newProxyInstance(stateInterface.getClassLoader(),new Class[]{stateInterface},(p,m,a)->{
      if(m.getName().equals("getValue")) return Boolean.TRUE;
      if(m.getName().equals("toString")) return "synthetic state";
      if(m.getName().equals("hashCode")) return 1;
      if(m.getName().equals("equals")) return p==a[0];
      throw new UnsupportedOperationException(m.getName());
    });
    Object delegate=allocate.invoke(unsafe,delegateClass); put(delegate,"c",state);
    Object flags=allocate.invoke(unsafe,flagsClass); put(flags,"j1",delegate); put(flags,"r0",delegate);
    Object processor=allocate.invoke(unsafe,processorClass); put(processor,"a",flags);
    Class<?> rowType=Class.forName("oc20");
    Object good1=allocate.invoke(unsafe,rowType),good2=allocate.invoke(unsafe,rowType);
    Object pending1=allocate.invoke(unsafe,rowType),pending2=allocate.invoke(unsafe,rowType);
    put(good1,"e","t3_attention_synthetic_clear"); put(good2,"e","t3_attention_synthetic_clear");
    put(pending1,"e","t3_attention_synthetic_pending"); put(pending2,"e","t3_attention_synthetic_pending");
    Class<?> feedClass=Class.forName("com.reddit.feeds.data.FeedType");
    Method run=processorClass.getDeclaredMethod("b",feedClass,List.class,List.class); run.setAccessible(true);
    List<Object> input=Arrays.asList(good1,pending1,good2,pending2);
    Object home=Enum.valueOf((Class)feedClass,"HOME");
    Object pair=run.invoke(processor,home,input,Collections.emptyList());
    Object first=pair.getClass().getMethod("getFirst").invoke(pair);
    if(!(first instanceof List) || ((List<?>)first).size()!=2 || ((List<?>)first).get(0)!=good1 || ((List<?>)first).get(1)!=good2)
      throw new AssertionError("HOME: did not return exactly the clear synthetic rows");
    // SEARCH requires a real content converter for retained items. An all-pending
    // synthetic page avoids that dependency while checking its empty output path.
    Object search=Enum.valueOf((Class)feedClass,"SEARCH");
    Object searchPair=run.invoke(processor,search,Arrays.asList(pending1,pending2),Collections.emptyList());
    Object searchFirst=searchPair.getClass().getMethod("getFirst").invoke(searchPair);
    if(!(searchFirst instanceof List) || !((List<?>)searchFirst).isEmpty())
      throw new AssertionError("SEARCH: pending synthetic rows leaked");
    Class<?> probe=Class.forName("app.morphe.extension.reddit.patches.AttentionProbe");
    probe.getMethod("releasePending").invoke(null);
    if (!Boolean.TRUE.equals(probe.getMethod("awaitWake").invoke(null))) throw new AssertionError("no wake after completion");
    Object after=run.invoke(processor,home,input,Collections.emptyList());
    Object afterFirst=after.getClass().getMethod("getFirst").invoke(after);
    if(!(afterFirst instanceof List) || !afterFirst.equals(input)) throw new AssertionError("completed synthetic rows not restored on re-selection");
    if(input.size()!=4) throw new AssertionError("input was mutated");
    System.out.println("PASS: HOME and SEARCH hid pending rows; wake and HOME re-selection restored synthetic rows");
  }
  private static void put(Object target,String name,Object value) throws Exception {
    Field f=target.getClass().getDeclaredField(name);f.setAccessible(true);f.set(target,value);
  }
}
