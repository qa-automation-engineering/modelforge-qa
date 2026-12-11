package io.modelforge.lab;

import com.sun.net.httpserver.*;
import io.modelforge.Json;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

/** Records every command and poll; normalized observations contain no claimed verdict. */
final class ControlServer implements AutoCloseable {
    private final DomainDriver driver;private final HttpServer server;private final ExecutorService executor=Executors.newSingleThreadExecutor();private final Path evidence;private int logicalIndex,polls;
    ControlServer(DomainDriver driver,Path evidence)throws Exception{
        this.driver=driver;this.evidence=evidence;Files.createDirectories(evidence);Json.writeNew(evidence.resolve("subject-provenance.json"),driver.provenance());server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),8);server.setExecutor(executor);
        server.createContext("/commands",exchange->{
            if(!exchange.getRequestMethod().equals("POST")){GatewayMain.respond(exchange,405,Map.of());return;}
            try{
                byte[] bytes=exchange.getRequestBody().readNBytes(65537);if(bytes.length>65536){GatewayMain.respond(exchange,413,Map.of());return;}
                var command=Json.map(Json.parse(new String(bytes,StandardCharsets.UTF_8)));Json.keys(command,"operation","parameters");String operation=Json.identifier(Json.need(command,"operation"));Object result=driver.command(operation,Json.map(Json.need(command,"parameters")));int index=++logicalIndex;
                Json.writeNew(evidence.resolve(String.format(Locale.ROOT,"command-%03d.json",index)),Json.obj("logicalIndex",index,"modelOperation",operation,"parameters",command.get("parameters"),"facts",result));
                GatewayMain.respond(exchange,200,Json.obj("accepted",true,"businessStatus",Json.at(result,"/businessStatus")));
            }catch(Exception ex){recordFailure("COMMAND",ex);GatewayMain.respond(exchange,500,Json.obj("error","OWNED_LAB_FAILURE"));}
        });
        server.createContext("/snapshot",exchange->{
            if(!exchange.getRequestMethod().equals("GET")){GatewayMain.respond(exchange,405,Map.of());return;}
            try{if(++polls>2000)throw new IllegalStateException("Observation budget exceeded");var snapshot=driver.snapshot();
                Json.writeNew(evidence.resolve(String.format(Locale.ROOT,"snapshot-%04d.json",polls)),Json.obj("logicalIndex",logicalIndex,"poll",polls,"facts",snapshot.raw(),"normalized",snapshot.state(),"settled",snapshot.settled()));
                var body=Json.obj("state",snapshot.state(),"settled",snapshot.settled());if(snapshot.metadata()!=null)body.put("metadata",snapshot.metadata());GatewayMain.respond(exchange,200,body);
            }catch(Exception ex){recordFailure("SNAPSHOT",ex);GatewayMain.respond(exchange,500,Json.obj("error","OWNED_LAB_FAILURE"));}
        });server.start();
    }
    private void recordFailure(String phase,Exception ex){try{Path path=evidence.resolve("failure-"+UUID.randomUUID()+".json");Json.writeNew(path,Json.obj("phase",phase,"logicalIndex",logicalIndex,"type",ex.getClass().getName(),"detail","Owned lab operation failed; inspect retained process logs"));}catch(Exception ignored){System.err.println("UNABLE_TO_PERSIST_LAB_FAILURE");}}
    Object environment(String version){return Json.obj("baseUri","http://127.0.0.1:"+server.getAddress().getPort(),"version",version);}
    public void close(){server.stop(0);executor.shutdownNow();driver.close();}
}
