package io.modelforge.lab;

import io.modelforge.Json;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.sql.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import eu.rekawek.toxiproxy.model.ToxicDirection;

/** Actual frozen banking HTTP commands and independently collected SQL/broker facts. */
final class BankDriver implements DomainDriver {
    private final BankSide side;
    private final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
    private final String key;
    private long funding;
    private String phase="NEW";
    private boolean retried,ackLost,eventDuplicated,negativeChecked;
    BankDriver(BankSide side){this.side=side;key="request-"+side.owner;}
    private HttpRequest request(URI uri,String requestKey,long amount){return HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(3)).header("Content-Type","application/json").header("Idempotency-Key",requestKey).POST(HttpRequest.BodyPublishers.ofString(Json.canonical(Json.obj("sourceAccountId","ACCOUNT-A","targetAccountId","ACCOUNT-B","amountMinorUnits",amount,"currency","RUB")),StandardCharsets.UTF_8)).build();}
    private URI transferUri(){return URI.create("http://127.0.0.1:"+side.port+"/api/v1/transfers");}
    private Object post(String requestKey,long amount)throws Exception{var response=http.send(request(transferUri(),requestKey,amount),HttpResponse.BodyHandlers.ofString());return Json.obj("requestKey",requestKey,"amountMinorUnits",amount,"status",response.statusCode(),"body",Json.parse(response.body()));}
    private long countTransfers()throws Exception{try(var c=side.database.open();var s=c.createStatement();var r=s.executeQuery("SELECT COUNT(*) FROM bank_transfer.transfers")){r.next();return r.getLong(1);}}
    public Object command(String operation,Map<String,Object> parameters)throws Exception{
        Object before=side.snapshot(),facts;int status=200;
        switch(operation){
            case "INIT"->{
                if(!phase.equals("NEW"))throw new IllegalStateException("Fresh namespace can be seeded only once");long amount=Json.integer(Json.need(parameters,"funding"));if(!Set.of(1000L,100000L).contains(amount))throw new IllegalArgumentException("Unsupported owned seed");
                try(var c=side.database.open()){
                    c.setAutoCommit(false);for(String table:List.of("bank_transfer.accounts","bank_projection.balances"))try(var q=c.prepareStatement("INSERT INTO "+table+"(account_id,balance_minor) VALUES('ACCOUNT-A',?),('ACCOUNT-B',0)")){q.setLong(1,amount);q.executeUpdate();}c.commit();
                }funding=amount;phase="FUNDED";facts=Json.obj("seedAmountMinorUnits",amount,"mechanism","Owned JDBC seed transaction committed");
            }
            case "TRANSFER"->{facts=post(key,100);status=(int)Json.integer(Json.at(facts,"/status"));if(status!=201)throw new IllegalStateException("Initial real transfer failed");phase="TRANSFERRED";}
            case "RETRY_SAME_KEY"->{facts=post(key,100);status=(int)Json.integer(Json.at(facts,"/status"));if(!Set.of(200,201).contains(status))throw new IllegalStateException("Real repeated transfer failed");retried=true;}
            case "INSUFFICIENT_FUNDS"->{facts=post(key+"-negative",funding+1);status=(int)Json.integer(Json.at(facts,"/status"));if(status!=422)throw new IllegalStateException("Negative operation did not return expected business rejection");negativeChecked=true;}
            case "DUPLICATE_EVENT"->{
                String payload;try(var c=side.database.open()){var outbox=Database.rows(c,"SELECT payload FROM bank_transfer.outbox ORDER BY event_id LIMIT 1");if(outbox.isEmpty())throw new IllegalStateException("No real banking event available");payload=Json.str(Json.at(outbox.getFirst(),"/payload"));}
                try(var producer=Broker.producer(side.bootstrap)){Broker.send(producer,side.topic,payload);Broker.send(producer,side.topic,payload);}eventDuplicated=true;facts=Json.obj("mechanism","Two actual duplicate Kafka sends","event",Json.parse(payload));
            }
            case "TRANSFER_WITH_LOST_ACK"->{
                if(side.proxy==null)throw new IllegalStateException("Post-COMMIT fault capability was not prepared");side.proxy.toxics().timeout("hold-ack",ToxicDirection.DOWNSTREAM,0);
                URI uri=URI.create("http://"+side.toxiproxy.getHost()+":"+side.proxy.getProxyPort()+"/api/v1/transfers");long initial=countTransfers(),requestStarted=System.nanoTime();var pending=http.sendAsync(request(uri,key,100),HttpResponse.BodyHandlers.ofString());
                long end=System.nanoTime()+Duration.ofMillis(1800).toNanos();while(countTransfers()==initial&&System.nanoTime()<end)Thread.sleep(10);
                boolean committed=countTransfers()==initial+1,held=!pending.isDone();if(!committed||!held){pending.cancel(true);throw new IllegalStateException("Database commit and held response were not independently observed");}
                side.proxy.setConnectionCut(true);boolean failed=false;try{pending.get(Math.max(1,requestStarted+Duration.ofMillis(3400).toNanos()-System.nanoTime()),TimeUnit.NANOSECONDS);}catch(ExecutionException ex){failed=true;}if(!failed)throw new IllegalStateException("Actual transport failure was not confirmed");
                ackLost=true;phase="TRANSFERRED";facts=Json.obj("requestKey",key,"amountMinorUnits",100,"commitObservedBeforeCut",true,"responseHeldBeforeCut",true,"transportFailure",true,"mechanism","Toxiproxy downstream timeout0; JDBC COMMIT query; TCP connection cut");
            }
            case "CONCURRENT_DEBITS"->{
                if(funding!=1000)throw new IllegalStateException("Concurrent macro requires the explicit low-funding model branch");var results=new CopyOnWriteArrayList<Object>();var workers=Executors.newFixedThreadPool(100);var start=new CountDownLatch(1);var futures=new ArrayList<Future<?>>();
                try{for(int i=0;i<100;i++){int index=i;futures.add(workers.submit(()->{try{start.await();results.add(post(key+"-"+index,100));}catch(Exception ex){throw new CompletionException(ex);}}));}start.countDown();long end=System.nanoTime()+Duration.ofMillis(3800).toNanos();for(var future:futures){long left=end-System.nanoTime();if(left<=0)throw new TimeoutException("Owned concurrent macro deadline");future.get(left,TimeUnit.NANOSECONDS);}}
                finally{workers.shutdownNow();workers.awaitTermination(200,TimeUnit.MILLISECONDS);}
                if(results.size()!=100||results.stream().anyMatch(x->!Set.of(201L,422L).contains(Json.integer(Json.at(x,"/status")))))throw new IllegalStateException("Unexpected concurrent request outcome");phase="CONCURRENT";facts=Json.obj("mechanism","100 actual HTTP workers released by one latch","attempts",results);
            }
            default->throw new IllegalArgumentException("Unsupported explicit banking macro");
        }
        return Json.obj("businessStatus",status,"operation",operation,"transport",facts,"before",before,"after",side.snapshot());
    }
    private static long balance(Object rows,String account){for(Object row:Json.list(rows))if(account.equals(Json.at(row,"/account_id")))return Json.integer(Json.at(row,"/balance_minor"));return 0;}
    private static boolean atomicLedger(Object sql){
        var ledger=Json.list(Json.at(sql,"/ledger"));var transfers=Json.list(Json.at(sql,"/transfers"));if(ledger.size()!=2*transfers.size())return false;
        for(Object transfer:transfers){Object id=Json.at(transfer,"/transfer_id");var entries=ledger.stream().filter(row->Json.equal(Json.at(row,"/transfer_id"),id)).toList();if(entries.size()!=2)return false;long amount=Json.integer(Json.at(transfer,"/amount_minor"));
            if(entries.stream().filter(row->Json.at(transfer,"/source_account").equals(Json.at(row,"/account_id"))&&Json.integer(Json.at(row,"/delta_minor"))==-amount).count()!=1||entries.stream().filter(row->Json.at(transfer,"/target_account").equals(Json.at(row,"/account_id"))&&Json.integer(Json.at(row,"/delta_minor"))==amount).count()!=1)return false;
        }return true;
    }
    public Snapshot snapshot()throws Exception{
        Object sql=side.snapshot(),kafka=Broker.capture(side.bootstrap,side.topic);long projected=0,deliveries=0;for(Object row:Json.list(Json.at(sql,"/processed"))){projected+=Json.integer(Json.at(row,"/effect_count"));deliveries+=Json.integer(Json.at(row,"/delivery_count"));}
        var state=Json.obj("state",phase,"funding",funding,"debit",balance(Json.at(sql,"/accounts"),"ACCOUNT-A"),"credit",balance(Json.at(sql,"/accounts"),"ACCOUNT-B"),"transfers",Json.list(Json.at(sql,"/transfers")).size(),"projected",projected,"retried",retried,"ackLost",ackLost,"eventDuplicated",eventDuplicated,"negativeChecked",negativeChecked);
        // Added to the explicit model before final campaign freezing; raw evidence already records these facts.
        state.put("ledgerAtomic",atomicLedger(sql));state.put("projectedDebit",balance(Json.at(sql,"/balances"),"ACCOUNT-A"));state.put("projectedCredit",balance(Json.at(sql,"/balances"),"ACCOUNT-B"));
        long end=Json.integer(Json.at(kafka,"/endOffset"));boolean published=Json.list(Json.at(sql,"/outbox")).stream().allMatch(row->Json.at(row,"/published_at")!=null);boolean settled=published&&deliveries>=end&&Json.integer(Json.at(kafka,"/position"))==end;
        Object metadata=null;if(side.variant.equals("ALLOWED_METADATA")){var response=http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+side.port+"/api/v1/health")).timeout(Duration.ofSeconds(2)).GET().build(),HttpResponse.BodyHandlers.ofString());String header=response.headers().firstValue("server").orElseThrow(()->new IllegalStateException("Configured actual server metadata header absent"));metadata=Json.obj("server",header);}
        return new Snapshot(Json.obj("ownerRunId",side.owner,"domain","banking","variant",side.variant,"sql",sql,"kafka",kafka,"history",Json.obj("funding",funding,"state",phase,"retried",retried,"ackLost",ackLost,"eventDuplicated",eventDuplicated,"negativeChecked",negativeChecked),"settled",settled),state,settled,metadata);
    }
    public Object provenance(){return Json.obj("ownerRunId",side.owner,"domain","banking","variant",side.variant,"topic",side.topic,"incidentLabSourceCommit",BankSide.SOURCE,"infrastructure","POSTGRESQL_AND_KAFKA","backendProcesses",2,"observationMode","OWNED_LAB_RAW_FACTS","postCommitAckLoss",side.proxy!=null,"arbitraryScheduler",false);}
    public void close(){side.close();}
}
