package io.modelforge.lab;
import java.net.URI;
import org.junit.Test;
import static org.junit.Assert.*;
import com.github.dockerjava.zerodep.ZerodepDockerHttpClient;
public class DockerTransportTest {
 @Test public void updatedHttpComponentsLinkAgainstPinnedDockerApi()throws Exception{
  assertNotNull(Class.forName("com.sun.jna.Library"));
  assertNotNull(Class.forName("com.github.dockerjava.transport.NamedPipeSocket"));
  assertNotNull(Class.forName("org.testcontainers.dockerclient.TestcontainersHostPropertyClientProviderStrategy").getConstructor());
  var server=com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1",0),8);server.createContext("/_ping",exchange->{byte[] body="OK".getBytes(java.nio.charset.StandardCharsets.UTF_8);exchange.sendResponseHeaders(200,body.length);try(var stream=exchange.getResponseBody()){stream.write(body);}exchange.close();});server.start();
  try(var client=new ZerodepDockerHttpClient.Builder().dockerHost(URI.create("tcp://127.0.0.1:"+server.getAddress().getPort())).build()){
   try(var response=client.execute(com.github.dockerjava.transport.DockerHttpClient.Request.builder().method("GET").path("/_ping").build())){assertEquals(200,response.getStatusCode());assertEquals("OK",new String(response.getBody().readAllBytes(),java.nio.charset.StandardCharsets.UTF_8));}
  }finally{server.stop(0);}

 }
}
