package io.modelforge.lab;
import io.modelforge.Json;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.Test;
import static org.junit.Assert.*;
public class ReadyMarkerTest {
 @Test public void concurrentReaderNeverSeesPartialReadiness()throws Exception{
  Path root=Files.createTempDirectory("mf-ready-proof-");
  try(var writer=Executors.newSingleThreadExecutor()){
   for(int i=0;i<200;i++){
    Path marker=root.resolve("ready-"+i+".json");Object document=Json.obj("ownerRunId",UUID.randomUUID().toString(),"payload","x".repeat(16000));var task=writer.submit(()->{try{ReadyMarker.publish(marker,document);}catch(Exception ex){throw new CompletionException(ex);}});
    long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);while(!Files.isRegularFile(marker)&&System.nanoTime()<end)Thread.onSpinWait();assertTrue(Files.isRegularFile(marker));assertTrue(Json.equal(document,Json.read(marker)));task.get();
   }
  }finally{try(var files=Files.walk(root)){for(Path p:files.sorted(Comparator.reverseOrder()).toList())Files.delete(p);}}
 }
}
