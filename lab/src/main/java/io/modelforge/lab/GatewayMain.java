package io.modelforge.lab;

import com.sun.net.httpserver.*;
import io.modelforge.Json;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.sql.*;
import java.util.*;
import java.util.concurrent.*;

/** Real authoritative HTTP backend: PostgreSQL transactions, ledger and transactional outbox. */
public final class GatewayMain {
    private GatewayMain(){}
    public static void main(String[] args)throws Exception{
        var config=Json.map(Json.read(Path.of(args[0])));var database=new Database(Json.str(config.get("jdbcUrl")),Json.str(config.get("user")),Json.str(config.get("password")));database.create();String domain=Json.str(config.get("domain")),variant=Json.str(config.get("variant")),topic=Json.str(config.get("topic"));
        var producer=Broker.producer(Json.str(config.get("bootstrap")));var publisher=Executors.newSingleThreadScheduledExecutor();
        publisher.scheduleWithFixedDelay(()->{try(var c=database.open()){
            c.setAutoCommit(false);var rows=Database.rows(c,"SELECT event_id,payload FROM outbox WHERE NOT published ORDER BY sequence LIMIT 1 FOR UPDATE SKIP LOCKED");
            if(!rows.isEmpty()){var row=Json.map(rows.getFirst());Broker.send(producer,topic,Json.str(row.get("payload")));try(var q=c.prepareStatement("UPDATE outbox SET published=TRUE WHERE event_id=?")){q.setObject(1,UUID.fromString(Json.str(row.get("event_id"))));q.executeUpdate();}}c.commit();
        }catch(Exception ex){System.err.println("OUTBOX_PUBLICATION_RETRY "+ex.getClass().getSimpleName());}},0,30,TimeUnit.MILLISECONDS);
        var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),16);var executor=Executors.newFixedThreadPool(4);server.setExecutor(executor);
        server.createContext("/api/health",exchange->respond(exchange,200,Json.obj("status","up")));
        server.createContext("/api/metadata",exchange->respond(exchange,200,variant.equals("ALLOWED_METADATA")?Json.obj("schema","v2"):Map.of()));
        server.createContext("/api/operations",exchange->{
            if(!exchange.getRequestMethod().equals("POST")){respond(exchange,405,Map.of());return;}
            try{byte[] bytes=exchange.getRequestBody().readNBytes(65537);if(bytes.length>65536){respond(exchange,413,Map.of());return;}
                var command=Json.map(Json.parse(new String(bytes,StandardCharsets.UTF_8)));var reply=mutate(database,domain,variant,command);respond(exchange,reply.status(),reply.body());
            }catch(IllegalArgumentException ex){respond(exchange,400,Json.obj("error","INVALID_REQUEST"));}catch(Exception ex){System.err.println("TRANSACTION_FAILED "+ex.getClass().getSimpleName());respond(exchange,500,Json.obj("error","TRANSACTION_FAILED"));}
        });
        server.start();ReadyMarker.publish(Path.of(Json.str(config.get("readyFile"))),Json.obj("port",server.getAddress().getPort(),"kind","gateway","ownerRunId",config.get("ownerRunId")));
        Runtime.getRuntime().addShutdownHook(new Thread(()->{server.stop(0);publisher.shutdownNow();executor.shutdownNow();producer.close(java.time.Duration.ofSeconds(1));}));new CountDownLatch(1).await();
    }
    private record Reply(int status,Object body){}
    private static Reply reject(){return new Reply(422,Json.obj("error","BUSINESS_REJECTED"));}
    private static Reply mutate(Database db,String domain,String variant,Map<String,Object> request)throws Exception{
        Json.keys(request,"operation","parameters","requestKey");String operation=Json.str(Json.need(request,"operation")),key=Json.str(Json.need(request,"requestKey"));if(!key.matches("[a-z0-9-]{1,100}"))throw Json.bad("KEY","Invalid key");var parameters=Json.map(Json.need(request,"parameters"));
        if(parameters.containsKey("declaredAmount")&&Json.integer(parameters.get("declaredAmount"))<=0)return reject();
        try(var c=db.open()){
            c.setAutoCommit(false);var rows=Database.rows(c,"SELECT * FROM aggregate WHERE id=1 FOR UPDATE");Map<String,Object> state=rows.isEmpty()?Map.of():Json.map(rows.getFirst());
            boolean repeated;try(var q=c.prepareStatement("SELECT operation FROM request_keys WHERE request_key=?")){q.setString(1,key);try(var r=q.executeQuery()){repeated=r.next();if(repeated&&!operation.equals(r.getString(1)))return reject();}}
            if(repeated){
                // Deliberate multi-request defects; the normal path returns without a second ledger effect.
                if(operation.equals("PAY")&&variant.equals("DOUBLE_CAPTURE"))Database.ledger(c,"CAPTURE",Json.integer(state.get("units"))*Json.integer(state.get("price")));
                if(operation.equals("RENEW")&&variant.equals("DOUBLE_RENEW"))Database.ledger(c,"CAPTURE",Json.integer(state.get("price")));
                c.commit();return new Reply(200,Json.obj("accepted",true));
            }
            String stage=state.isEmpty()?"NEW":Json.str(state.get("state"));
            switch(operation){
                case "CREATE"->{
                    if(!stage.equals("NEW"))return reject();long price=Json.integer(Json.need(parameters,"price")),units=domain.equals("orders")?Json.integer(Json.need(parameters,"units")):0;
                    if(price<1||price>1000000||domain.equals("orders")&&(units<1||units>1000))return reject();
                    try(var q=c.prepareStatement("INSERT INTO aggregate(id,domain,state,units,price,reserved) VALUES(1,?,'CREATED',?,?,?)")){q.setString(1,domain);q.setLong(2,units);q.setLong(3,price);q.setLong(4,units);q.executeUpdate();}
                }
                case "PAY","ACTIVATE"->{
                    if(!stage.equals("CREATED")||operation.equals("PAY")!=domain.equals("orders"))return reject();
                    long amount=Json.integer(state.get("price"))*(domain.equals("orders")?Json.integer(state.get("units")):1);Database.ledger(c,"CAPTURE",amount);
                    try(var q=c.prepareStatement("UPDATE aggregate SET state=?,periods=?,entitlement=? WHERE id=1")){q.setString(1,domain.equals("orders")?"PAID":"ACTIVE");q.setLong(2,domain.equals("orders")?0:1);q.setBoolean(3,!domain.equals("orders"));q.executeUpdate();}
                }
                case "RENEW"->{if(!domain.equals("subscriptions")||!stage.equals("ACTIVE")||Json.integer(state.get("periods"))>=2)return reject();Database.ledger(c,"CAPTURE",Json.integer(state.get("price")));try(var q=c.createStatement()){q.executeUpdate("UPDATE aggregate SET periods=periods+1 WHERE id=1");}}
                case "CHANGE_PLAN"->{if(!domain.equals("subscriptions")||!stage.equals("ACTIVE")||!state.get("plan").equals("BASIC"))return reject();try(var q=c.createStatement()){q.executeUpdate("UPDATE aggregate SET plan='PRO' WHERE id=1");}}
                case "SUSPEND"->{if(!domain.equals("subscriptions")||!stage.equals("ACTIVE"))return reject();try(var q=c.createStatement()){q.executeUpdate("UPDATE aggregate SET state='SUSPENDED',entitlement=FALSE WHERE id=1");}}
                case "RESTORE"->{if(!domain.equals("subscriptions")||!stage.equals("SUSPENDED"))return reject();try(var q=c.createStatement()){q.executeUpdate("UPDATE aggregate SET state='ACTIVE',entitlement=TRUE WHERE id=1");}}
                case "CANCEL"->{
                    if(!Set.of("PAID","ACTIVE").contains(stage))return reject();long captured=Database.amount(c,"CAPTURE");Database.ledger(c,"REFUND",variant.equals("REFUND_SHORT")?Math.max(0,captured-1):captured);
                    try(var q=c.prepareStatement("UPDATE aggregate SET state='CANCELLED',entitlement=FALSE,reserved=? WHERE id=1")){q.setLong(1,variant.equals("LEAK_STOCK")?Json.integer(state.get("reserved")):0);q.executeUpdate();}
                }
                default->{return reject();}
            }
            try(var q=c.prepareStatement("INSERT INTO request_keys(request_key,operation) VALUES(?,?)")){q.setString(1,key);q.setString(2,operation);q.executeUpdate();}Database.event(c);c.commit();return new Reply(operation.equals("CREATE")?201:200,Json.obj("accepted",true));
        }
    }
    static void respond(HttpExchange exchange,int status,Object value)throws java.io.IOException{byte[] bytes=Json.canonical(value).getBytes(StandardCharsets.UTF_8);exchange.getResponseHeaders().set("Content-Type","application/json; charset=utf-8");exchange.sendResponseHeaders(status,bytes.length);try(var out=exchange.getResponseBody()){out.write(bytes);}exchange.close();}
}
