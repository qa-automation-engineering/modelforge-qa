package io.modelforge.lab;

import io.modelforge.Json;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.sql.*;
import java.time.Duration;
import java.util.*;

/** Independent HTTP actions plus raw SQL/Kafka observations of the two-process subjects. */
final class CommerceDriver implements DomainDriver {
    private final SubjectPair subject;
    private final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
    private final Map<String,Boolean> history=new TreeMap<>();
    CommerceDriver(SubjectPair subject){this.subject=subject;for(String flag:subject.domain.equals("orders")?List.of("paymentRetried","cancelRetried","eventDuplicated","negativeChecked"):List.of("renewed","renewRetried","suspended","restored","eventDuplicated","negativeChecked"))history.put(flag,false);}
    public Object command(String logical,Map<String,Object> parameters)throws Exception{
        subject.healthy();Object before=subject.database.snapshot();
        if(logical.equals("DUPLICATE_EVENT")){
            String payload;try(var c=subject.database.open()){var rows=Database.rows(c,"SELECT payload FROM outbox ORDER BY sequence DESC LIMIT 1");if(rows.isEmpty())throw new IllegalStateException("No real event to duplicate");payload=Json.str(Json.at(rows.getFirst(),"/payload"));}
            try(var producer=Broker.producer(subject.bootstrap)){Broker.send(producer,subject.topic,payload);Broker.send(producer,subject.topic,payload);}
            history.put("eventDuplicated",true);return Json.obj("businessStatus",200,"mechanism","Two real producer sends of the same eventId","event",Json.parse(payload),"before",before,"after",subject.database.snapshot());
        }
        String operation=switch(logical){case "RETRY_PAY","INVALID_PAY"->"PAY";case "RETRY_RENEW","INVALID_RENEW"->"RENEW";case "RETRY_CANCEL"->"CANCEL";default->logical;};
        if(!Set.of("CREATE","PAY","ACTIVATE","RENEW","CHANGE_PLAN","SUSPEND","RESTORE","CANCEL").contains(operation))throw Json.bad("LAB_OPERATION","Unsupported commerce capability");
        var arguments=new TreeMap<>(parameters);boolean negative=logical.startsWith("INVALID_");if(negative)arguments.put("declaredAmount",-1);
        Object body=Json.obj("operation",operation,"parameters",arguments,"requestKey",negative?"invalid-"+operation.toLowerCase(Locale.ROOT):operation.toLowerCase(Locale.ROOT).replace('_','-')+"-0");
        var request=HttpRequest.newBuilder(subject.endpoint("/api/operations")).timeout(Duration.ofSeconds(3)).header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString(Json.canonical(body),StandardCharsets.UTF_8)).build();
        var response=http.send(request,HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));int status=response.statusCode();
        if(negative&&status!=422||!negative&&!Set.of(200,201).contains(status))throw new IllegalStateException("Unexpected real subject business status "+status);
        switch(logical){case "RETRY_PAY"->history.put("paymentRetried",true);case "RETRY_CANCEL"->history.put("cancelRetried",true);case "RENEW"->history.put("renewed",true);case "RETRY_RENEW"->history.put("renewRetried",true);case "SUSPEND"->history.put("suspended",true);case "RESTORE"->history.put("restored",true);case "INVALID_PAY","INVALID_RENEW"->history.put("negativeChecked",true);default->{}}
        return Json.obj("request",body,"businessStatus",status,"response",Json.parse(response.body()),"before",before,"after",subject.database.snapshot());
    }
    public Snapshot snapshot()throws Exception{
        subject.healthy();Object sql=subject.database.snapshot(),kafka=Broker.capture(subject.bootstrap,subject.topic);var aggregates=Json.list(Json.at(sql,"/aggregate"));var projections=Json.list(Json.at(sql,"/projection"));var a=aggregates.isEmpty()?Map.<String,Object>of():Json.map(aggregates.getFirst());var p=projections.isEmpty()?Map.<String,Object>of():Json.map(projections.getFirst());
        long captured=0,refunded=0;for(Object row:Json.list(Json.at(sql,"/ledger"))){String kind=Json.str(Json.at(row,"/kind"));if(kind.equals("CAPTURE"))captured+=Json.integer(Json.at(row,"/amount"));else if(kind.equals("REFUND"))refunded+=Json.integer(Json.at(row,"/amount"));else throw new IllegalStateException("Unknown actual ledger kind");}
        var state=Json.obj("state",a.getOrDefault("state","NEW"),"price",a.getOrDefault("price",0),"captured",captured,"refunded",refunded,"events",Json.list(Json.at(sql,"/outbox")).size(),"applications",p.getOrDefault("applications",0));
        if(subject.domain.equals("orders")){state.put("units",a.getOrDefault("units",0));state.put("reserved",a.getOrDefault("reserved",0));}
        else{state.put("periods",a.getOrDefault("periods",0));state.put("plan",a.getOrDefault("plan","BASIC"));state.put("entitlement",p.getOrDefault("entitlement",false));}
        state.putAll(history);
        boolean published=Json.list(Json.at(sql,"/outbox")).stream().allMatch(row->Boolean.TRUE.equals(Json.at(row,"/published")));long end=Json.integer(Json.at(kafka,"/endOffset")),offset=p.isEmpty()?-1:Json.integer(p.get("broker_offset"));
        boolean settled=published&&Json.integer(Json.at(kafka,"/position"))==end&&(end==0||offset>=end-1);
        Object metadata=null;if(subject.variant.equals("ALLOWED_METADATA")){var response=http.send(HttpRequest.newBuilder(subject.endpoint("/api/metadata")).timeout(Duration.ofSeconds(2)).GET().build(),HttpResponse.BodyHandlers.ofString());if(response.statusCode()!=200)throw new IllegalStateException("Metadata observation failed");metadata=Json.parse(response.body());}
        return new Snapshot(Json.obj("ownerRunId",subject.owner,"domain",subject.domain,"variant",subject.variant,"sql",sql,"kafka",kafka,"history",history,"settled",settled),state,settled,metadata);
    }
    public Object provenance(){return Json.obj("ownerRunId",subject.owner,"domain",subject.domain,"variant",subject.variant,"topic",subject.topic,"infrastructure","POSTGRESQL_AND_KAFKA","backendProcesses",2,"observationMode","OWNED_LAB_RAW_FACTS","arbitraryScheduler",false);}
    public void close(){subject.close();}
}
