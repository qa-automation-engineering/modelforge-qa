package io.modelforge.lab;

import io.modelforge.Json;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.apache.kafka.clients.consumer.*;
import org.apache.kafka.clients.producer.*;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.*;

final class Broker {
    private Broker(){}
    static KafkaProducer<String,String> producer(String bootstrap){return new KafkaProducer<>(Map.of(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG,bootstrap,ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG,StringSerializer.class.getName(),ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG,StringSerializer.class.getName(),ProducerConfig.ACKS_CONFIG,"all",ProducerConfig.MAX_BLOCK_MS_CONFIG,3000,ProducerConfig.REQUEST_TIMEOUT_MS_CONFIG,2000,ProducerConfig.DELIVERY_TIMEOUT_MS_CONFIG,4000));}
    static KafkaConsumer<String,String> consumer(String bootstrap,String group){return new KafkaConsumer<>(Map.of(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG,bootstrap,ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG,StringDeserializer.class.getName(),ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG,StringDeserializer.class.getName(),ConsumerConfig.GROUP_ID_CONFIG,group,ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG,false,ConsumerConfig.AUTO_OFFSET_RESET_CONFIG,"earliest",ConsumerConfig.DEFAULT_API_TIMEOUT_MS_CONFIG,3000));}
    static void send(KafkaProducer<String,String> producer,String topic,String payload)throws Exception{producer.send(new ProducerRecord<>(topic,Json.str(Json.at(Json.parse(payload),"/eventId")),payload)).get(5,TimeUnit.SECONDS);}
    static Object capture(String bootstrap,String topic)throws Exception{
        var records=new ArrayList<Object>();try(var consumer=consumer(bootstrap,"proof-"+UUID.randomUUID())){var partition=new TopicPartition(topic,0);consumer.assign(List.of(partition));long end=consumer.endOffsets(List.of(partition)).get(partition);consumer.seek(partition,0);long deadline=System.nanoTime()+Duration.ofSeconds(2).toNanos();while(consumer.position(partition)<end&&System.nanoTime()<deadline){for(var record:consumer.poll(Duration.ofMillis(50))){if(record.offset()>=end)break;records.add(Json.obj("topic",record.topic(),"partition",record.partition(),"offset",record.offset(),"key",record.key(),"value",Json.parse(record.value())));if(records.size()>1000)throw new IllegalStateException("Kafka proof record budget exceeded");}}return Json.obj("endOffset",end,"position",consumer.position(partition),"records",records);}
    }
}
