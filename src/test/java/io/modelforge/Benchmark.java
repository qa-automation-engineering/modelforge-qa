package io.modelforge;
import java.nio.file.*;
import java.lang.management.ManagementFactory;
import java.util.*;
/** Interpreter microbenchmark. Repeated finite paths; not an end-to-end explorer throughput claim. */
public final class Benchmark {
 private Benchmark(){}
 private static volatile long sink;
 public static void main(String[] args)throws Exception{
  var results=new ArrayList<Object>();for(String name:List.of("orders","banking-live")){
   var model=new DomainModel(Json.read(Path.of(args[0]).resolve("models/"+name+".json")));
   for(int count:List.of(1000,10000,100000)){
    var times=new ArrayList<Long>();var cpu=new ArrayList<Long>();
    for(int repeat=-2;repeat<5;repeat++){
     var state=model.initial;long t=System.nanoTime(),c=ManagementFactory.getThreadMXBean().getCurrentThreadCpuTime();long fingerprint=0;
     for(int i=0;i<count;i++){var next=model.successors(state);if(next.isEmpty()){state=model.initial;next=model.successors(state);}var step=next.get(i%next.size());state=step.after();fingerprint+=step.operation().hashCode();}
     long elapsed=System.nanoTime()-t,used=ManagementFactory.getThreadMXBean().getCurrentThreadCpuTime()-c;sink=fingerprint;
     if(repeat>=0){times.add(elapsed);cpu.add(used);}
    }var sorted=new ArrayList<>(times);Collections.sort(sorted);results.add(Json.obj("model",name,"modelDigest",model.digest,"processedTransitions",count,"warmup",2,"measurements",5,"wallNanos",times,"cpuNanos",cpu,"p50Nanos",sorted.get(2),"p95Nanos",sorted.get(4),"frontierBytes",0,"outputBytes",0,"scope","FINITE_MODEL_INTERPRETER_REPEATED_PATHS"));
   }
  }
  String peak="UNAVAILABLE";Path status=Path.of("/proc/self/status");if(Files.isRegularFile(status))peak=Files.readAllLines(status).stream().filter(x->x.startsWith("VmHWM:")).findFirst().orElse(peak);
  Json.writeNew(Path.of(args[1]),Json.obj("schemaVersion",1,"java",System.getProperty("java.version"),"os",System.getProperty("os.name"),"maxHeapBytes",Runtime.getRuntime().maxMemory(),"peakResidentSet",peak,"scope","INTERPRETER_MICROBENCHMARK_NOT_EXPLORER_OR_NETWORK_THROUGHPUT","results",results));System.out.println("BENCHMARK_RECORDED");
 }
}
