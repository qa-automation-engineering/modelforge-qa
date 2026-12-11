package io.modelforge;

import java.io.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.jar.*;

/** Resource and cancellation checks run in the same 512 MiB profile as the product. */
public final class ResourceVerification {
    private static int checks;
    private static void check(boolean ok,String name){if(!ok)throw new AssertionError(name);checks++;}
    public static void main(String[] args)throws Exception{
        Path root=Path.of(args[0]),work=Files.createTempDirectory("modelforge-resource-");
        try{
            Manifest manifest=new Manifest();manifest.getMainAttributes().putValue("Manifest-Version","1.0");manifest.getMainAttributes().putValue("Main-Class","io.modelforge.ChildFixture");Path jar=work.resolve("test-child.jar");
            try(JarOutputStream out=new JarOutputStream(Files.newOutputStream(jar),manifest);InputStream in=ResourceVerification.class.getResourceAsStream("/io/modelforge/ChildFixture.class")){out.putNextEntry(new JarEntry("io/modelforge/ChildFixture.class"));Objects.requireNonNull(in).transferTo(out);out.closeEntry();}
            var reply=ChildProcess.invoke(jar,List.of("ok"),work.resolve("ok"),"child",Duration.ofSeconds(10),new AtomicBoolean());check(reply.exit()==0&&Boolean.TRUE.equals(Json.at(reply.document(),"/ok")),"Structured owned process result");
            long started=System.nanoTime();try{ChildProcess.invoke(jar,List.of("wait"),work.resolve("timeout"),"child",Duration.ofMillis(200),new AtomicBoolean());throw new AssertionError("Deadline ignored");}catch(IOException ex){check(ex.getMessage().contains("deadline"),"Owned child deadline enforced");}check(System.nanoTime()-started<Duration.ofSeconds(5).toNanos(),"Deadline cleanup bounded");
            try{ChildProcess.invoke(jar,List.of("overflow"),work.resolve("overflow"),"child",Duration.ofSeconds(10),new AtomicBoolean());throw new AssertionError("Log limit ignored");}catch(IOException ex){check(ex.getMessage().contains("budget"),"Child output admission bounded");}check(Files.size(work.resolve("overflow/child.stdout.txt"))<=Json.MAX_BYTES,"No oversized retained log");
            var model=new DomainModel(Json.read(root.resolve("models/orders.json")));
            for(int limit:List.of(1,2,6,7,10)){
                var options=new Explorer.Options(Explorer.Strategy.BOUNDED_SYSTEMATIC,42,1000,100,8,limit,Duration.ofMinutes(1),16*1024*1024,Map.of(),List.of());var result=new Explorer(model,new AtomicBoolean()).generate(options);check(result.status().equals("PARTIAL")&&result.stopReason().equals("TRANSITION_BUDGET"),"Transition admission limit "+limit);check(result.transitions()<=limit,"No transition budget overshoot");
                Path suite=work.resolve("limited-"+limit);SuiteFiles.write(suite,model,result.json(),result.checkpoint(),null);Main.verify(suite);checks++;
            }
            var cancelled=new Explorer(model,new AtomicBoolean(true)).generate(new Explorer.Options(Explorer.Strategy.BOUNDED_SYSTEMATIC,42,1000,100,8,100,Duration.ofMinutes(1),16*1024*1024,Map.of(),List.of()));check(cancelled.status().equals("CANCELLED")&&cancelled.cases().isEmpty(),"Cancelled generation has no false completion");
            var binding=Json.map(Json.read(root.resolve("models/orders.bindings.json")));var bad=Json.map(Json.copy(binding));bad.put("requiredCapabilities",List.of("unregistered-lab-capability"));try{CompatibilityLock.admit(null,"a".repeat(64),bad);throw new AssertionError("Missing capability admitted");}catch(IllegalArgumentException ex){check(ex.getMessage().contains("UNSUPPORTED_CAPABILITY"),"Unknown lab capability fails before network");}
            System.out.println("RESOURCE_GUARDS_VERIFIED checks="+checks+" heapMax="+Runtime.getRuntime().maxMemory());
        }finally{EvidenceFiles.deleteOwned(work);}
    }
}
