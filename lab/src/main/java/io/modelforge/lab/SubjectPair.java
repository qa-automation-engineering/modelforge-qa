package io.modelforge.lab;

import io.modelforge.Json;
import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import java.sql.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.apache.kafka.clients.admin.*;

/** Fresh database/topic and two owned backend JVMs for one environment. */
final class SubjectPair implements AutoCloseable {
    final String owner=UUID.randomUUID().toString(),topic="mf-"+owner;
    final String domain,variant,bootstrap;final Database database;final Path work;final int port;
    private final List<Process> children=new ArrayList<>();
    SubjectPair(String adminUrl,String user,String password,String bootstrap,String domain,String variant,Path work)throws Exception{
        this.domain=domain;this.variant=variant;this.bootstrap=bootstrap;this.work=work;Files.createDirectories(work);
        String name="mf_"+owner.replace("-","");if(!name.matches("mf_[a-f0-9]{32}"))throw new IllegalStateException("Invalid owned namespace");
        try(var c=DriverManager.getConnection(adminUrl,user,password);var s=c.createStatement()){s.execute("CREATE DATABASE "+name);}
        String url=adminUrl.substring(0,adminUrl.lastIndexOf('/')+1)+name;database=new Database(url,user,password);
        try(var admin=AdminClient.create(Map.of(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG,bootstrap))){admin.createTopics(List.of(new NewTopic(topic,1,(short)1))).all().get(15,TimeUnit.SECONDS);}
        var config=Json.obj("jdbcUrl",url,"user",user,"password",password,"bootstrap",bootstrap,"topic",topic,"domain",domain,"variant",variant,"ownerRunId",owner,"readyFile",work.resolve("gateway-ready.json").toAbsolutePath().toString());
        try{
            Json.writeNew(work.resolve("gateway-config.json"),config);children.add(start(GatewayMain.class,work.resolve("gateway-config.json"),work.resolve("gateway.log")));await(work.resolve("gateway-ready.json"),Duration.ofSeconds(15));port=(int)Json.integer(Json.at(Json.read(work.resolve("gateway-ready.json")),"/port"));
            config.put("readyFile",work.resolve("projection-ready.json").toAbsolutePath().toString());Json.writeNew(work.resolve("projection-config.json"),config);children.add(start(ProjectionMain.class,work.resolve("projection-config.json"),work.resolve("projection.log")));await(work.resolve("projection-ready.json"),Duration.ofSeconds(15));
        }catch(Exception ex){close();throw ex;}
    }
    private Process start(Class<?> main,Path config,Path log)throws Exception{
        String classpath=Path.of(SubjectPair.class.getProtectionDomain().getCodeSource().getLocation().toURI()).toAbsolutePath().toString();
        return new ProcessBuilder(Path.of(System.getProperty("java.home"),"bin",System.getProperty("os.name").startsWith("Windows")?"java.exe":"java").toString(),"-Xmx192m","-cp",classpath,main.getName(),config.toAbsolutePath().toString()).redirectErrorStream(true).redirectOutput(log.toFile()).start();
    }
    private void await(Path marker,Duration timeout)throws Exception{
        long deadline=System.nanoTime()+timeout.toNanos();while(!Files.isRegularFile(marker)){
            for(Process child:children)if(!child.isAlive())throw new IllegalStateException("Owned backend exited; retained service log has details");
            if(System.nanoTime()>=deadline)throw new IllegalStateException("Owned backend startup deadline");Thread.sleep(25);
        }
        if(!owner.equals(Json.at(Json.read(marker),"/ownerRunId")))throw new IllegalStateException("Backend ownership mismatch");
    }
    void healthy()throws Exception{for(Process child:children)if(!child.isAlive())throw new IllegalStateException("Owned backend exited");for(String name:List.of("gateway.log","projection.log")){Path log=work.resolve(name);if(Files.exists(log)&&Files.size(log)>4L*1024*1024)throw new IllegalStateException("Owned backend log budget exceeded");}}
    URI endpoint(String path){return URI.create("http://127.0.0.1:"+port+path);}
    public void close(){for(Process p:children.reversed()){p.destroy();try{if(!p.waitFor(2,TimeUnit.SECONDS)){p.descendants().forEach(ProcessHandle::destroyForcibly);p.destroyForcibly();p.waitFor(2,TimeUnit.SECONDS);}}catch(InterruptedException ex){Thread.currentThread().interrupt();p.destroyForcibly();}}for(String name:List.of("gateway-config.json","projection-config.json")){try{Files.deleteIfExists(work.resolve(name));}catch(java.io.IOException ex){throw new IllegalStateException("Unable to remove owned credential configuration",ex);}}}
}
