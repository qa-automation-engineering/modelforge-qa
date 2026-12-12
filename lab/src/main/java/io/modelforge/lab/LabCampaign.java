package io.modelforge.lab;

import io.modelforge.*;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.utility.DockerImageName;

/** Fresh owned PostgreSQL/Kafka experiments driven exclusively by generated model paths. */
public final class LabCampaign {
    private LabCampaign(){}
    static final Map<String,List<String>> VARIANTS=Map.of(
        "orders",List.of("CLEAN","DOUBLE_CAPTURE","REFUND_SHORT","LEAK_STOCK","DUPLICATE_APPLY","ALLOWED_METADATA"),
        "subscriptions",List.of("CLEAN","DOUBLE_RENEW","STALE_ENTITLEMENT","REFUND_SHORT","DUPLICATE_APPLY","ALLOWED_METADATA"),
        "banking",List.of("CLEAN","NO_IDEMPOTENCY","DUPLICATE_APPLY","LOST_ACK_RETRY","UNSAFE_CONCURRENCY","ALLOWED_METADATA"));
    public static void main(String[] args)throws Exception{
        var opts=new TreeMap<String,String>();for(int i=0;i<args.length;i+=2){if(i+1==args.length||!args[i].startsWith("--")||opts.putIfAbsent(args[i].substring(2),args[i+1])!=null)throw new IllegalArgumentException("Expected unique --key value pairs");}
        if(!Set.of("root","out","causalqa","incident","domain","limit").containsAll(opts.keySet()))throw new IllegalArgumentException("Unknown lab option");
        Path root=Path.of(Objects.requireNonNull(opts.get("root"))).toAbsolutePath(),out=Path.of(Objects.requireNonNull(opts.get("out"))).toAbsolutePath(),jar=Path.of(Objects.requireNonNull(opts.get("causalqa"))).toAbsolutePath(),incident=Path.of(Objects.requireNonNull(opts.get("incident"))).toAbsolutePath();
        String domain=opts.getOrDefault("domain","orders");if(!VARIANTS.containsKey(domain))throw new IllegalArgumentException("Unknown domain");
        int limit=Integer.parseInt(opts.getOrDefault("limit","26"));if(limit<1||limit>26)throw new IllegalArgumentException("Expected limit 1..26");
        if(Files.exists(out))throw new IllegalArgumentException("Choose a new evidence directory");Files.createDirectories(out);
        String source=git(root,"rev-parse","HEAD"),targetSource=git(jar.getParent().resolve("causalqa"),"rev-parse","HEAD");
        if(!git(incident,"rev-parse","HEAD").equals(BankSide.SOURCE)||!git(incident,"status","--porcelain").isEmpty())throw new IllegalStateException("IncidentLab must be the unchanged frozen release");
        String hash=Json.sha(Files.readAllBytes(jar));CausalBridge.pin(jar,hash);
        Path suite=out.resolve("suite");int generated=Main.run(new String[]{"generate","--model",root.resolve("models/"+domain+"-live.json").toString(),"--bindings",root.resolve("models/"+domain+"-live.bindings.json").toString(),"--strategy","coverage-guided","--seed","42","--max-cases","100","--max-transitions","5000","--out",suite.toString()});if(generated!=0&&generated!=3)throw new IllegalStateException("Generation failed");Main.verify(suite);
        var cases=Json.list(Json.at(Json.read(suite.resolve("generation.json")),"/cases"));
        Object conformance;try(var probe=new CausalProbe.Session(jar)){var checks=new ArrayList<Object>();for(Object raw:Json.list(Json.read(suite.resolve("export-index.json")))){String id=Json.str(Json.at(raw,"/caseId"));checks.add(probe.compile(suite.resolve("cases/"+id+"/scenario.json"),suite.resolve("cases/"+id+"/policy.json"),"workflow-v2"));}conformance=checks;}
        Json.writeNew(out.resolve("conformance.json"),conformance);
        Object lock=Json.obj("schemaVersion",1,"causalqaSourceCommit",targetSource,"causalqaJarSha256",hash,"adapterVersion","1.0.0","profiles",Json.obj("workflow-v2","CONFORMANCE_PASSED"),"capabilities",List.of("workflow-v2","owned-lab-commands","postgres-facts","kafka-facts"),"limits",Json.obj("maxSteps",500),"conformanceDigest",Json.digest(conformance),"labSourceCommit",source,"bindingDigests",List.of(Json.digest(Json.read(suite.resolve("bindings.json")))));
        Json.writeNew(out.resolve("compatibility-lock.json"),lock);
        var plan=new ArrayList<Object>();for(int repeat=0;repeat<3;repeat++)for(String variant:VARIANTS.get(domain))plan.add(Json.obj("kind","MATRIX","repeat",repeat,"variant",variant));
        for(int repeat=0;repeat<2;repeat++)for(String variant:VARIANTS.get(domain).subList(1,5))plan.add(Json.obj("kind","REPRODUCE","repeat",repeat,"variant",variant));
        Json.writeNew(out.resolve("plan.json"),plan);var results=new ArrayList<Object>();boolean accepted=true;
        try(var pg=new PostgreSQLContainer<>(DockerImageName.parse("postgres:16.6-alpine"));var kafka=new KafkaContainer(DockerImageName.parse("apache/kafka:3.9.1"))){
            pg.withLabel("io.modelforge.owner",source);kafka.withLabel("io.modelforge.owner",source);pg.start();try{kafka.start();}catch(Exception failure){Files.writeString(out.resolve("kafka-startup.log"),kafka.getLogs());throw failure;}
            Json.writeNew(out.resolve("infrastructure.json"),Json.obj("modelForgeSourceCommit",source,"causalqaSourceCommit",targetSource,"causalqaJarSha256",hash,"incidentLabSourceCommit",BankSide.SOURCE,"postgresImageId",pg.getContainerInfo().getImageId(),"kafkaImageId",kafka.getContainerInfo().getImageId(),"postgresContainer",pg.getContainerId(),"kafkaContainer",kafka.getContainerId()));
            for(int i=0;i<Math.min(limit,plan.size());i++){
                var item=Json.map(plan.get(i));String variant=Json.str(item.get("variant"));Object selected=select(cases,domain,variant);String caseId=Json.str(Json.at(selected,"/id"));Path trial=out.resolve(String.format(Locale.ROOT,"trial-%03d",i));Files.createDirectory(trial);Json.writeNew(trial.resolve("selection.json"),Json.obj("planIndex",i,"kind",item.get("kind"),"repeat",item.get("repeat"),"variant",variant,"caseId",caseId,"modelPath",selected));
                boolean proxy=Json.list(Json.at(selected,"/path")).stream().anyMatch(x->"TRANSFER_WITH_LOST_ACK".equals(Json.at(x,"/operation")));
                try{
                    DomainDriver a=driver(domain,"CLEAN",pg,kafka,incident,trial.resolve("baseline"),proxy);
                    try(var baseline=new ControlServer(a,trial.resolve("baseline/raw"))){
                        DomainDriver b=driver(domain,variant,pg,kafka,incident,trial.resolve("candidate"),proxy);
                        try(var candidate=new ControlServer(b,trial.resolve("candidate/raw"))){
                            Path envA=trial.resolve("baseline-env.json"),envB=trial.resolve("candidate-env.json");Json.writeNew(envA,baseline.environment("baseline"));Json.writeNew(envB,candidate.environment("candidate"));
                            int exit=CausalBridge.execute(suite,jar,hash,variant,caseId,trial.resolve("campaign"),envA,envB,Duration.ofMinutes(3),new AtomicBoolean(),lock);
                            Object record=Json.list(Json.at(Json.read(trial.resolve("campaign/execution-index.json")),"/results")).stream().filter(x->caseId.equals(Json.at(x,"/caseId"))).findFirst().orElseThrow();
                            String status=Json.str(Json.at(record,"/status"));boolean expected=Set.of("CLEAN","ALLOWED_METADATA").contains(variant)?Set.of("PASS","EXPECTED_CHANGE").contains(status):status.equals("REGRESSION")&&Json.list(Json.at(record,"/signatures")).stream().anyMatch(x->Json.str(x).startsWith("invariant|"+expectedInvariant(domain,variant)+"-"));
                            if(!Boolean.TRUE.equals(Json.at(record,"/complete")))expected=false;
                            Object result=Json.obj("planIndex",i,"variant",variant,"caseId",caseId,"aggregateExit",exit,"selectedResult",record,"expectationMet",expected);Json.writeNew(trial.resolve("result.json"),result);results.add(result);accepted&=expected;
                        }
                    }
                }catch(Exception ex){accepted=false;Object failure=Json.obj("planIndex",i,"variant",variant,"caseId",caseId,"expectationMet",false,"error",ex.getClass().getName(),"detail",ex.getMessage()==null?"Lab failed":ex.getMessage());Json.writeNew(trial.resolve("failure.json"),failure);results.add(failure);}
                // Credentials are ephemeral and excluded from retained evidence; process logs stay available.
                try(var paths=Files.walk(trial)){for(Path p:paths.filter(x->x.getFileName().toString().endsWith("-config.json")).toList())Files.delete(p);}
                System.out.println("LAB_TRIAL "+domain+" "+i+" "+variant+" accepted="+accepted);
            }
            if(limit==26&&accepted){
                String variant=domain.equals("banking")?"NO_IDEMPOTENCY":domain.equals("subscriptions")?"STALE_ENTITLEMENT":"REFUND_SHORT";
                Object selected=cases.stream().filter(c->{var ops=Json.list(Json.at(c,"/path")).stream().map(x->Json.str(Json.at(x,"/operation"))).toList();String trigger=domain.equals("banking")?"RETRY_SAME_KEY":domain.equals("subscriptions")?"SUSPEND":"CANCEL";return ops.contains(trigger)&&ops.indexOf(trigger)<ops.size()-1&&!ops.contains("TRANSFER_WITH_LOST_ACK");}).sorted(Comparator.comparingInt((Object c)->Json.list(Json.at(c,"/path")).size()).reversed().thenComparing(c->Json.str(Json.at(c,"/id")))).findFirst().orElseThrow();
                String selectedId=Json.str(Json.at(selected,"/id"));
                // The signature comes from a fresh real comparison, never from an anticipated model failure.
                Path discovery=out.resolve("reduction-discovery");Files.createDirectories(discovery);String signature;
                try(var a=new ControlServer(driver(domain,"CLEAN",pg,kafka,incident,discovery.resolve("baseline"),false),discovery.resolve("baseline/raw"));var b=new ControlServer(driver(domain,variant,pg,kafka,incident,discovery.resolve("candidate"),false),discovery.resolve("candidate/raw"))){
                    Path ea=discovery.resolve("baseline-env.json"),eb=discovery.resolve("candidate-env.json");Json.writeNew(ea,a.environment("baseline"));Json.writeNew(eb,b.environment("candidate"));
                    CausalBridge.execute(suite,jar,hash,variant,selectedId,discovery.resolve("campaign"),ea,eb,Duration.ofMinutes(3),new AtomicBoolean(),lock);
                    Object rec=Json.list(Json.at(Json.read(discovery.resolve("campaign/execution-index.json")),"/results")).stream().filter(x->selectedId.equals(Json.at(x,"/caseId"))).findFirst().orElseThrow();
                    String semantic=domain.equals("banking")?"bank-single-effect":domain.equals("subscriptions")?"subscriptions-entitlement":"orders-refund-exact";
                    signature=Json.list(Json.at(rec,"/signatures")).stream().map(Json::str).filter(x->x.startsWith("invariant|"+semantic+"-")).min(Comparator.comparingInt(x->Integer.parseInt(x.substring(x.lastIndexOf('-')+1)))).orElseThrow(()->new IllegalStateException("No observed invariant signature for reduction"));
                } // Release all discovery JVMs and JDBC pools before allocating a fresh trial.
                Object reduced=CausalReducer.minimize(suite,selectedId,signature,jar,hash,out.resolve("reduction"),(evidence,remaining)->{
                        ControlServer x=new ControlServer(driver(domain,"CLEAN",pg,kafka,incident,evidence.resolve("baseline"),false),evidence.resolve("baseline/raw"));
                        try{ControlServer y=new ControlServer(driver(domain,variant,pg,kafka,incident,evidence.resolve("candidate"),false),evidence.resolve("candidate/raw"));return new CausalReducer.Environments(x.environment("baseline"),y.environment("candidate"),()->{try{x.close();}finally{y.close();}});}catch(Exception ex){x.close();throw ex;}
                    });
                if(!Boolean.TRUE.equals(Json.at(reduced,"/verifiedSignature"))||Json.integer(Json.at(reduced,"/upstream/reducedSteps"))>=Json.integer(Json.at(reduced,"/upstream/originalSteps")))accepted=false;
            }
        }finally{Json.writeNew(out.resolve("matrix-summary.json"),Json.obj("schemaVersion",1,"domain",domain,"expectedComparisons",26,"recordedComparisons",results.size(),"complete",results.size()==26,"expectationsMet",accepted,"results",results));}
        if(!accepted||results.size()!=26)System.exit(3);
    }
    private static String expectedInvariant(String domain,String variant){return switch(variant){
        case "DOUBLE_CAPTURE"->"orders-capture-exact";case "DOUBLE_RENEW"->"subscriptions-capture-exact";case "REFUND_SHORT"->domain+"-refund-exact";case "LEAK_STOCK"->"orders-reserve-release";case "STALE_ENTITLEMENT"->"subscriptions-entitlement";case "DUPLICATE_APPLY"->domain.equals("banking")?"bank-ledger-projection":domain+"-event-dedup";case "NO_IDEMPOTENCY","LOST_ACK_RETRY"->"bank-single-effect";case "UNSAFE_CONCURRENCY"->"bank-nonnegative";default->throw new IllegalArgumentException("Not a defect variant");};}
    private static DomainDriver driver(String domain,String variant,PostgreSQLContainer<?> pg,KafkaContainer kafka,Path incident,Path work,boolean proxy)throws Exception{
        if(domain.equals("banking"))return new BankDriver(new BankSide(pg.getJdbcUrl(),pg.getUsername(),pg.getPassword(),kafka.getBootstrapServers(),variant,incident,work,proxy));
        return new CommerceDriver(new SubjectPair(pg.getJdbcUrl(),pg.getUsername(),pg.getPassword(),kafka.getBootstrapServers(),domain,variant,work));
    }
    private static Object select(List<Object> cases,String domain,String variant){
        String required=switch(variant){case "DOUBLE_CAPTURE"->"RETRY_PAY";case "DOUBLE_RENEW"->"RETRY_RENEW";case "STALE_ENTITLEMENT"->"SUSPEND";case "REFUND_SHORT","LEAK_STOCK"->"CANCEL";case "DUPLICATE_APPLY"->"DUPLICATE_EVENT";case "NO_IDEMPOTENCY"->"RETRY_SAME_KEY";case "LOST_ACK_RETRY"->"RETRY_SAME_KEY";case "UNSAFE_CONCURRENCY"->"CONCURRENT_DEBITS";default->domain.equals("banking")?"RETRY_SAME_KEY":"CANCEL";};
        return cases.stream().filter(c->{var ops=Json.list(Json.at(c,"/path")).stream().map(x->Json.str(Json.at(x,"/operation"))).toList();return ops.contains(required)&&(!domain.equals("subscriptions")||!variant.equals("CLEAN")||ops.contains("CHANGE_PLAN"))&&(!variant.equals("LOST_ACK_RETRY")||ops.contains("TRANSFER_WITH_LOST_ACK"))&&(variant.equals("LOST_ACK_RETRY")||!ops.contains("TRANSFER_WITH_LOST_ACK"));}).sorted(Comparator.comparingInt((Object c)->Json.list(Json.at(c,"/path")).size()).thenComparing(c->Json.str(Json.at(c,"/id")))).findFirst().orElseThrow(()->new IllegalStateException("No generated witness for "+variant));
    }
    private static String git(Path root,String... args)throws Exception{var cmd=new ArrayList<>(List.of("git","-C",root.toString()));cmd.addAll(List.of(args));var p=new ProcessBuilder(cmd).redirectErrorStream(true).start();String text=new String(p.getInputStream().readAllBytes(),java.nio.charset.StandardCharsets.UTF_8).trim();if(p.waitFor()!=0)throw new IllegalStateException("Source provenance unavailable: "+root);return text;}
}
