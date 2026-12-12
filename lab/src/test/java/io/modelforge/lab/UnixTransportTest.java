package io.modelforge.lab;
import java.net.*;
import java.nio.*;
import java.nio.channels.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;
import org.junit.Test;
import org.junit.Assume;
import static org.junit.Assert.*;
import com.github.dockerjava.zerodep.ZerodepDockerHttpClient;
import com.github.dockerjava.transport.DockerHttpClient;
public class UnixTransportTest {
 @Test public void ownedUnixDaemonPingUsesUpdatedParser()throws Exception{
  Assume.assumeFalse(System.getProperty("os.name").startsWith("Windows"));Path root=Files.createTempDirectory("mf-unix-http-");Path socket=root.resolve("docker.sock");ServerSocketChannel server;
  try{server=ServerSocketChannel.open(StandardProtocolFamily.UNIX);server.bind(UnixDomainSocketAddress.of(socket));}catch(java.io.IOException ex){Assume.assumeNoException("Host denies Unix sockets; the Docker CI runner must execute this test",ex);return;}
  var workers=Executors.newSingleThreadExecutor();try(server){
   var task=workers.submit(()->{try(var channel=server.accept()){
    var bytes=ByteBuffer.allocate(8192);while(bytes.position()<8192){channel.read(bytes);String text=new String(bytes.array(),0,bytes.position(),StandardCharsets.US_ASCII);if(text.contains("\r\n\r\n"))break;}
    channel.write(ByteBuffer.wrap("HTTP/1.1 200 OK\r\nContent-Length: 2\r\nConnection: close\r\n\r\nOK".getBytes(StandardCharsets.US_ASCII)));
   }catch(Exception ex){throw new CompletionException(ex);}});
   try(var client=new ZerodepDockerHttpClient.Builder().dockerHost(URI.create("unix://"+socket)).connectionTimeout(java.time.Duration.ofSeconds(2)).responseTimeout(java.time.Duration.ofSeconds(2)).build();var response=client.execute(DockerHttpClient.Request.builder().method("GET").path("/_ping").build())){assertEquals(200,response.getStatusCode());assertEquals("OK",new String(response.getBody().readAllBytes(),StandardCharsets.US_ASCII));}task.get(5,TimeUnit.SECONDS);
  }finally{workers.shutdownNow();workers.awaitTermination(3,TimeUnit.SECONDS);Files.deleteIfExists(socket);Files.deleteIfExists(root);}
 }
}
