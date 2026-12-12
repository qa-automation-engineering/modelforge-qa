package io.modelforge.lab;

import io.modelforge.Json;
import java.net.*;
import java.net.http.*;
import java.nio.file.*;
import java.sql.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.apache.kafka.clients.admin.*;
import org.testcontainers.Testcontainers;
import org.testcontainers.containers.ToxiproxyContainer;
import org.testcontainers.utility.DockerImageName;

/** Runs the frozen IncidentLab release unchanged, in newly owned databases/topics. */
final class BankSide implements AutoCloseable {
    static final String SOURCE="9f957bae1b75316ca94514818f26a79b76d0eff7";
    final String owner=UUID.randomUUID().toString(),topic="mf-bank-"+owner,variant,bootstrap;
    final Database database;final int port;final Path work;
    final List<Process> children=new ArrayList<>();
    ToxiproxyContainer toxiproxy;ToxiproxyContainer.ContainerProxy proxy;
    private final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
    BankSide(String adminUrl,String user,String password,String bootstrap,String variant,Path incidentRoot,Path work,boolean prepareAckProxy)throws Exception{
        this.variant=variant;this.bootstrap=bootstrap;this.work=work;Files.createDirectories(work);
        String databaseName="mf_bank_"+owner.replace("-","");if(!databaseName.matches("mf_bank_[a-f0-9]{32}"))throw new IllegalStateException("Invalid owned namespace");
        try(var c=DriverManager.getConnection(adminUrl,user,password);var s=c.createStatement()){s.execute("CREATE DATABASE "+databaseName);}
        String url=adminUrl.substring(0,adminUrl.lastIndexOf('/')+1)+databaseName;database=new Database(url,user,password);
        try(var admin=AdminClient.create(Map.of(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG,bootstrap))){admin.createTopics(List.of(new NewTopic(topic,1,(short)1))).all().get(15,TimeUnit.SECONDS);}
        port=freePort();int projectionPort=freePort();String transferVariant=switch(variant){case "NO_IDEMPOTENCY"->"no-idempotency";case "LOST_ACK_RETRY"->"lost-ack-retry";case "UNSAFE_CONCURRENCY"->"unsafe-concurrency";default->"correct";};String projectionVariant=variant.equals("DUPLICATE_APPLY")?"duplicate-event":"correct";
        try{
            Path transfer=incidentRoot.resolve("banking-transfer-service/target/banking-transfer-service-1.0.0-exec.jar"),projection=incidentRoot.resolve("banking-projection-service/target/banking-projection-service-1.0.0-exec.jar");
            children.add(start(transfer,port,transferVariant,url,user,password,"transfer"));children.add(start(projection,projectionPort,projectionVariant,url,user,password,"projection"));await(port,"/api/v1/health");await(projectionPort,"/api/v1/projections/health");
            if(prepareAckProxy){Testcontainers.exposeHostPorts(port);toxiproxy=new ToxiproxyContainer(DockerImageName.parse("ghcr.io/shopify/toxiproxy:2.9.0"));toxiproxy.start();proxy=toxiproxy.getProxy("host.testcontainers.internal",port);}
            Json.writeNew(work.resolve("source-artifacts.json"),Json.obj("incidentLabSourceCommit",SOURCE,"transferJarSha256",Json.sha(Files.readAllBytes(transfer)),"projectionJarSha256",Json.sha(Files.readAllBytes(projection)),"ownerRunId",owner,"topic",topic));
        }catch(Exception ex){close();throw ex;}
    }
    private static int freePort()throws Exception{try(var socket=new java.net.ServerSocket(0,1,java.net.InetAddress.getByName("127.0.0.1"))){return socket.getLocalPort();}}
    private Process start(Path jar,int servicePort,String fault,String url,String user,String password,String label)throws Exception{
        if(!Files.isRegularFile(jar,LinkOption.NOFOLLOW_LINKS))throw new IllegalStateException("Frozen IncidentLab executable is missing");
        var command=new ArrayList<>(List.of(Path.of(System.getProperty("java.home"),"bin",System.getProperty("os.name").startsWith("Windows")?"java.exe":"java").toString(),"-Xmx256m","-XX:ActiveProcessorCount=2","-jar",jar.toAbsolutePath().toString(),"--server.port="+servicePort,"--server.address=127.0.0.1","--spring.main.banner-mode=off","--logging.level.root=WARN","--spring.datasource.url="+url,"--spring.datasource.username="+user,"--spring.datasource.password="+password,"--spring.datasource.hikari.maximum-pool-size=16","--spring.kafka.bootstrap-servers="+bootstrap,"--spring.kafka.producer.key-serializer=org.apache.kafka.common.serialization.StringSerializer","--spring.kafka.producer.value-serializer=org.apache.kafka.common.serialization.StringSerializer","--spring.kafka.consumer.key-deserializer=org.apache.kafka.common.serialization.StringDeserializer","--spring.kafka.consumer.value-deserializer=org.apache.kafka.common.serialization.StringDeserializer","--spring.kafka.consumer.group-id=mf-"+owner,"--spring.kafka.consumer.auto-offset-reset=earliest","--spring.kafka.consumer.enable-auto-commit=false","--spring.kafka.listener.ack-mode=record","--incidentlab.lab-enabled=true","--incidentlab.outbox-delay-ms=100","--incidentlab.fault-variant="+fault,"--incidentlab.kafka-topic="+topic));
        if(variant.equals("ALLOWED_METADATA"))command.add("--server.server-header=IncidentLab-Lab2");
        return new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(work.resolve(label+".log").toFile()).start();
    }
    private void await(int servicePort,String path)throws Exception{
        long deadline=System.nanoTime()+Duration.ofSeconds(45).toNanos();while(System.nanoTime()<deadline){healthy();try{var r=http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+servicePort+path)).timeout(Duration.ofMillis(500)).GET().build(),HttpResponse.BodyHandlers.ofString());if(r.statusCode()==200&&"up".equals(Json.at(Json.parse(r.body()),"/status")))return;}catch(java.io.IOException ignored){}Thread.sleep(50);}throw new IllegalStateException("Frozen backend readiness deadline");
    }
    void healthy()throws Exception{for(Process p:children)if(!p.isAlive())throw new IllegalStateException("Owned frozen backend exited");for(String name:List.of("transfer.log","projection.log")){Path log=work.resolve(name);if(Files.exists(log)&&Files.size(log)>4L*1024*1024)throw new IllegalStateException("Owned backend log budget exceeded");}}
    Object snapshot()throws Exception{
        healthy();try(var c=database.open()){c.setAutoCommit(false);c.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);Object data=Json.obj("accounts",Database.rows(c,"SELECT * FROM bank_transfer.accounts ORDER BY account_id"),"transfers",Database.rows(c,"SELECT * FROM bank_transfer.transfers ORDER BY transfer_id"),"ledger",Database.rows(c,"SELECT * FROM bank_transfer.ledger ORDER BY id"),"outbox",Database.rows(c,"SELECT * FROM bank_transfer.outbox ORDER BY event_id"),"balances",Database.rows(c,"SELECT * FROM bank_projection.balances ORDER BY account_id"),"processed",Database.rows(c,"SELECT * FROM bank_projection.processed_events ORDER BY event_id"));c.commit();return data;}
    }
    public void close(){try{if(toxiproxy!=null)toxiproxy.close();}finally{stopChildren();}}
    private void stopChildren(){for(Process p:children.reversed()){p.destroy();try{if(!p.waitFor(2,TimeUnit.SECONDS)){p.descendants().forEach(ProcessHandle::destroyForcibly);p.destroyForcibly();p.waitFor(2,TimeUnit.SECONDS);}}catch(InterruptedException ex){Thread.currentThread().interrupt();p.destroyForcibly();}}}
}
