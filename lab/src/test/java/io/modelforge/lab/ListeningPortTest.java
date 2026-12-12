package io.modelforge.lab;
import java.net.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import org.junit.Test;
import static org.junit.Assert.*;

public class ListeningPortTest {
 public static class Child {
  public static void main(String[] args)throws Exception{
   try(var socket=new ServerSocket(0,8,InetAddress.getByName("127.0.0.1"))){Path marker=Path.of(args[0]),staging=marker.resolveSibling("bound.tmp");Files.writeString(staging,Integer.toString(socket.getLocalPort()));Files.move(staging,marker,StandardCopyOption.ATOMIC_MOVE);Thread.sleep(30000);}
  }
 }
 @Test public void discoversActualKernelAssignedOwnedProcessPort()throws Exception{
  for(int repeat=0;repeat<5;repeat++){
   Path dir=Files.createTempDirectory("mf-owned-port-");Path marker=dir.resolve("bound.txt");
   String java=Path.of(System.getProperty("java.home"),"bin",System.getProperty("os.name").startsWith("Windows")?"java.exe":"java").toString();
   Process child=new ProcessBuilder(java,"-cp",System.getProperty("java.class.path"),Child.class.getName(),marker.toString()).redirectErrorStream(true).start();
   try{
    long deadline=System.nanoTime()+Duration.ofSeconds(15).toNanos();while(!Files.isRegularFile(marker)&&child.isAlive()&&System.nanoTime()<deadline)Thread.sleep(10);
    assertTrue("Child did not bind",Files.isRegularFile(marker));int actual=Integer.parseInt(Files.readString(marker));assertEquals(actual,ListeningPort.of(child));
    try(var client=new Socket("127.0.0.1",actual)){assertTrue(client.isConnected());}
   }finally{child.destroyForcibly();child.waitFor(2,TimeUnit.SECONDS);Files.deleteIfExists(marker);Files.delete(dir);}
  }
 }
}
