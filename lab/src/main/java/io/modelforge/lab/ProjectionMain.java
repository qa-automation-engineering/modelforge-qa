package io.modelforge.lab;

import io.modelforge.Json;
import java.nio.file.*;
import java.sql.*;
import java.time.Duration;
import java.util.*;
import org.apache.kafka.common.TopicPartition;

/** Separate backend JVM: consumes actual broker records and persists projection/dedup facts. */
public final class ProjectionMain {
    private ProjectionMain(){}
    public static void main(String[] args)throws Exception{
        var config=Json.map(Json.read(Path.of(args[0])));var database=new Database(Json.str(config.get("jdbcUrl")),Json.str(config.get("user")),Json.str(config.get("password")));String topic=Json.str(config.get("topic")),variant=Json.str(config.get("variant"));
        try(var consumer=Broker.consumer(Json.str(config.get("bootstrap")),"projector-"+config.get("ownerRunId"))){
            var partition=new TopicPartition(topic,0);consumer.assign(List.of(partition));consumer.seekToBeginning(List.of(partition));consumer.position(partition);
            ReadyMarker.publish(Path.of(Json.str(config.get("readyFile"))),Json.obj("kind","projection","ownerRunId",config.get("ownerRunId"),"assignedTopic",topic));
            while(!Thread.currentThread().isInterrupted())for(var record:consumer.poll(Duration.ofMillis(100))){
                var payload=Json.map(Json.parse(record.value()));UUID id=UUID.fromString(Json.str(payload.get("eventId")));var aggregate=Json.map(payload.get("aggregate"));
                try(var c=database.open()){
                    c.setAutoCommit(false);boolean repeated;try(var q=c.prepareStatement("SELECT deliveries FROM processed WHERE event_id=? FOR UPDATE")){q.setObject(1,id);try(var r=q.executeQuery()){repeated=r.next();}}
                    boolean apply=!repeated||variant.equals("DUPLICATE_APPLY");
                    try(var q=c.prepareStatement("INSERT INTO processed(event_id,deliveries,applications) VALUES(?,1,?) ON CONFLICT(event_id) DO UPDATE SET deliveries=processed.deliveries+1,applications=processed.applications+?")){q.setObject(1,id);q.setLong(2,apply?1:0);q.setLong(3,apply?1:0);q.executeUpdate();}
                    if(apply){
                        boolean entitlement=Json.bool(aggregate.get("entitlement"));
                        if(variant.equals("STALE_ENTITLEMENT")&&Set.of("SUSPENDED","CANCELLED").contains(aggregate.get("state"))){var existing=Database.rows(c,"SELECT entitlement FROM projection WHERE id=1");if(!existing.isEmpty())entitlement=Json.bool(Json.at(existing.getFirst(),"/entitlement"));}
                        try(var q=c.prepareStatement("INSERT INTO projection(id,state,entitlement,applications,broker_offset) VALUES(1,?,?,1,?) ON CONFLICT(id) DO UPDATE SET state=EXCLUDED.state,entitlement=EXCLUDED.entitlement,applications=projection.applications+1,broker_offset=EXCLUDED.broker_offset")){q.setString(1,Json.str(aggregate.get("state")));q.setBoolean(2,entitlement);q.setLong(3,record.offset());q.executeUpdate();}
                    }else try(var q=c.prepareStatement("UPDATE projection SET broker_offset=? WHERE id=1")){q.setLong(1,record.offset());q.executeUpdate();}
                    c.commit();
                }consumer.commitSync(Duration.ofSeconds(2));
            }
        }
    }
}
