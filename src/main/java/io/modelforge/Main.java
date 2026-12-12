package io.modelforge;

import java.io.IOException;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Offline model exploration CLI. Generated coverage never implies real system execution. */
public final class Main {
    private Main(){}
    public static void main(String[] args){int code;try{code=run(args);}catch(IllegalArgumentException ex){System.err.println(Json.canonical(ex instanceof ModelProblem problem?problem.json():Json.obj("status","INVALID_INPUT","code",ex.getMessage().contains(":")?ex.getMessage().substring(0,ex.getMessage().indexOf(":")):"INVALID_INPUT","pointer","","severity","ERROR","detail",ex.getMessage())));code=64;}catch(IOException ex){System.err.println(Json.canonical(Json.obj("status","INFRA_ERROR","detail",ex.getMessage())));code=4;}if(code!=0)System.exit(code);}
    public static int run(String[] args)throws IOException {
        if(args.length==0||args[0].equals("--help")){System.out.println("""
ModelForge QA 1.0.0
version
remember --campaign DIRECTORY --case ID --signature SIGNATURE --causalqa-jar file --jar-sha256 HASH --out NEW_DIRECTORY
reproduce --entry regression/entry.json --causalqa-jar file --jar-sha256 HASH --out NEW_DIRECTORY [--baseline file --candidate file]
serve --workspace DIRECTORY [--models DIRECTORY --port 18781 --config trusted.json]
validate --model file [--bindings file]
explain --model file --goal id
 generate --model file [--bindings file] --strategy NAME --seed N --out NEW_DIRECTORY
export --suite DIRECTORY --bindings file --target fixture-v1|workflow-v2 --out NEW_DIRECTORY
resume --checkpoint suite/checkpoint.json --out NEW_DIRECTORY [--seconds N]
execute --suite DIRECTORY --causalqa-jar file --jar-sha256 HASH --out NEW_DIRECTORY [--case ID] [--baseline file --candidate file]
ingest|coverage --campaign DIRECTORY --causalqa-jar file --jar-sha256 HASH
verify --bundle DIRECTORY [--causalqa-jar file --jar-sha256 HASH]
report --bundle DIRECTORY --out NEW_HTML_FILE [--causalqa-jar file --jar-sha256 HASH]
Strategies: bounded-systematic, stateful-random, boundaries, coverage-guided, risk-weighted, regression-seeded.
Generated cases never imply application execution.
""");return 0;}
        var options=new TreeMap<String,String>();for(int i=1;i<args.length;i+=2){if(!args[i].startsWith("--")||i+1>=args.length||options.putIfAbsent(args[i].substring(2),args[i+1])!=null)throw Json.bad("ARGUMENTS","Expected unique --key value pairs");}
        switch(args[0]){
            case "version"->{allowed(options);System.out.println(Json.canonical(Json.obj("product","ModelForge QA","version","1.0.0","generatorVersion","1.0.0","adapterVersion","1.0.0","rngVersion","mf-rng-v1")));return 0;}
            case "remember"->{
                allowed(options,"campaign","causalqa-jar","jar-sha256","case","signature","out");RegressionCorpus.remember(Path.of(required(options,"campaign")),Path.of(required(options,"causalqa-jar")),required(options,"jar-sha256"),required(options,"case"),required(options,"signature"),Path.of(required(options,"out")));return 0;
            }
            case "reproduce"->{
                allowed(options,"entry","causalqa-jar","jar-sha256","baseline","candidate","out","compatibility-lock");return RegressionCorpus.reproduce(Path.of(required(options,"entry")),Path.of(required(options,"causalqa-jar")),required(options,"jar-sha256"),options.containsKey("baseline")?Path.of(options.get("baseline")):null,options.containsKey("candidate")?Path.of(options.get("candidate")):null,Path.of(required(options,"out")),options.containsKey("compatibility-lock")?Json.read(Path.of(options.get("compatibility-lock"))):null);
            }
            case "serve"->{
                allowed(options,"workspace","models","port","config");var server=new WorkspaceServer(Path.of(required(options,"workspace")),Path.of(options.getOrDefault("models","models")),integer(options,"port",18781),options.containsKey("config")?Json.read(Path.of(options.get("config"))):null);Runtime.getRuntime().addShutdownHook(new Thread(server::close));System.out.println("ModelForge workspace http://127.0.0.1:"+server.port());try{new java.util.concurrent.CountDownLatch(1).await();}catch(InterruptedException ex){Thread.currentThread().interrupt();server.close();}return 0;
            }
            case "execute"->{
                allowed(options,"suite","causalqa-jar","jar-sha256","variant","case","out","baseline","candidate","seconds","compatibility-lock");
                var token=new AtomicBoolean();Thread hook=new Thread(()->token.set(true),"modelforge-cancel");Runtime.getRuntime().addShutdownHook(hook);
                try{return CausalBridge.execute(Path.of(required(options,"suite")),Path.of(required(options,"causalqa-jar")),required(options,"jar-sha256"),options.getOrDefault("variant","CLEAN"),options.get("case"),Path.of(required(options,"out")),options.containsKey("baseline")?Path.of(options.get("baseline")):null,options.containsKey("candidate")?Path.of(options.get("candidate")):null,Duration.ofSeconds(number(options,"seconds",600)),token,options.containsKey("compatibility-lock")?Json.read(Path.of(options.get("compatibility-lock"))):null);}finally{Runtime.getRuntime().removeShutdownHook(hook);}
            }
            case "ingest","coverage"->{
                allowed(options,"campaign","causalqa-jar","jar-sha256","format");if(!options.getOrDefault("format","json").equals("json"))throw Json.bad("FORMAT","Only canonical JSON is supported");
                Object result=CampaignVerifier.verify(Path.of(required(options,"campaign")),Path.of(required(options,"causalqa-jar")),required(options,"jar-sha256"));System.out.println(Json.canonical(result));return (int)Json.integer(Json.at(result,"/exit"));
            }
            case "verify"->{
                allowed(options,"bundle","causalqa-jar","jar-sha256");Path bundle=Path.of(required(options,"bundle"));
                if(Files.exists(bundle.resolve("execution-index.json"))){Object result=CampaignVerifier.verify(bundle,Path.of(required(options,"causalqa-jar")),required(options,"jar-sha256"));System.out.println(Json.canonical(result));return (int)Json.integer(Json.at(result,"/exit"));}
                try{verify(bundle);}catch(IllegalArgumentException ex){throw new IOException("SUITE_EVIDENCE_INVALID: "+ex.getMessage(),ex);}System.out.println("SUITE_STRUCTURE_AND_MODEL_PATHS_VERIFIED; LIVE_EXECUTION_NOT_CLAIMED");return 0;
            }
            case "report"->{
                allowed(options,"bundle","campaign","out","causalqa-jar","jar-sha256");if(options.containsKey("bundle")&&options.containsKey("campaign"))throw Json.bad("ARGUMENT","Choose one --bundle or --campaign");Path bundle=Path.of(options.containsKey("bundle")?options.get("bundle"):required(options,"campaign"));Object summary=null;
                if(Files.exists(bundle.resolve("execution-index.json")))summary=CampaignVerifier.verify(bundle,Path.of(required(options,"causalqa-jar")),required(options,"jar-sha256"));
                HtmlReport.write(bundle,summary,Path.of(required(options,"out")));System.out.println(Json.canonical(Json.obj("report",Path.of(options.get("out")).toAbsolutePath().toString(),"executionVerified",summary!=null)));return 0;
            }
            case "export"->{
                allowed(options,"suite","bindings","target","out");Path suite=Path.of(required(options,"suite"));verify(suite);Object binding=Json.read(Path.of(required(options,"bindings")));if(!required(options,"target").equals(Json.at(binding,"/targetProfile")))throw Json.bad("BINDING_PROFILE","Requested target differs from binding");
                SuiteFiles.write(Path.of(required(options,"out")),new DomainModel(Json.read(suite.resolve("model.json"))),Json.read(suite.resolve("generation.json")),Json.read(suite.resolve("checkpoint.json")),binding);System.out.println("EXPORTED; COMPILER_CONFORMANCE_AND_EXECUTION_NOT_RUN");return 0;
            }
            case "resume"->{
                allowed(options,"checkpoint","out","seconds");Path checkpoint=Path.of(required(options,"checkpoint")).toAbsolutePath().normalize(),suite=checkpoint.getParent();if(!checkpoint.getFileName().toString().equals("checkpoint.json"))throw Json.bad("CHECKPOINT_PATH","Use checkpoint.json from a verified suite");verify(suite);
                var model=new DomainModel(Json.read(suite.resolve("model.json")));var generation=Json.map(Json.read(suite.resolve("generation.json")));var budget=Explorer.optionsFrom(generation.get("options"),Duration.ofSeconds(number(options,"seconds",60)));var result=new Explorer(model,new AtomicBoolean()).generate(budget,Json.read(checkpoint));SuiteFiles.write(Path.of(required(options,"out")),model,result.json(),result.checkpoint(),Files.exists(suite.resolve("bindings.json"))?Json.read(suite.resolve("bindings.json")):null);System.out.println(Json.canonical(result.json()));return result.status().equals("COMPLETE_WITHIN_BOUNDS")?0:3;
            }
            case "explain"->{
                allowed(options,"model","goal","seconds");var model=new DomainModel(Json.read(Path.of(required(options,"model"))));String goal=required(options,"goal");if(model.goals.stream().noneMatch(g->g.id().equals(goal)))throw Json.bad("GOAL_ID","Unknown model goal");
                var result=new Explorer(model,new AtomicBoolean()).generate(new Explorer.Options(Explorer.Strategy.BOUNDED_SYSTEMATIC,42,model.maxStates,1000,model.maxSteps,1000000,Duration.ofSeconds(number(options,"seconds",60)),128L*1024*1024,Map.of(),List.of()));
                var witness=result.cases().stream().filter(c->c.goals().contains(goal)).findFirst();boolean initial=model.reachedGoals(model.initial).contains(goal);String status=initial||witness.isPresent()?"REACHED":result.status().equals("COMPLETE_WITHIN_BOUNDS")?"UNREACHABLE_WITHIN_BOUNDS":"NOT_ESTABLISHED";
                System.out.println(Json.canonical(Json.obj("goal",goal,"status",status,"exploration",result.status(),"stopReason",result.stopReason(),"witness",witness.isPresent()?witness.get().json():null,"initialStateWitness",initial?model.initial:null,"limits",result.options().canonical())));return status.equals("NOT_ESTABLISHED")?3:0;
            }
            default->{}
        }
        if(!Set.of("validate","generate").contains(args[0]))throw Json.bad("COMMAND",args[0]);
        allowed(options,"model","bindings","strategy","seed","out","seconds","max-states","max-cases","max-steps","max-transitions","checkpoint","weights","corpus");
        var model=new DomainModel(Json.read(Path.of(required(options,"model"))));
        CausalExporter exporter=options.containsKey("bindings")?new CausalExporter(model,Json.read(Path.of(options.get("bindings")))):null;
        if(args[0].equals("validate")){System.out.println(Json.canonical(Json.obj("status","VALID","modelId",model.id,"modelDigest",model.digest,"operations",model.operations.size(),"bindingDigest",exporter==null?null:exporter.digest)));return 0;}
        Explorer.Strategy strategy;
        try{strategy=Explorer.Strategy.valueOf(options.getOrDefault("strategy","bounded-systematic").toUpperCase(Locale.ROOT).replace('-','_'));}catch(IllegalArgumentException ex){throw Json.bad("STRATEGY","Unknown strategy");}
        var weights=new TreeMap<String,Integer>();if(options.containsKey("weights"))Json.map(Json.read(Path.of(options.get("weights")))).forEach((k,v)->weights.put(k,DomainModel.bounded(v,1,1000,"weight")));
        var corpus=new ArrayList<List<Map<String,Object>>>();if(options.containsKey("corpus"))for(Object path:Json.list(Json.read(Path.of(options.get("corpus"))))){var steps=new ArrayList<Map<String,Object>>();for(Object step:Json.list(path))steps.add(Json.map(step));corpus.add(steps);}
        var budget=new Explorer.Options(strategy,number(options,"seed",42),integer(options,"max-states",10000),integer(options,"max-cases",100),integer(options,"max-steps",100),integer(options,"max-transitions",100000),Duration.ofSeconds(number(options,"seconds",60)),128L*1024*1024,weights,corpus);
        var token=new AtomicBoolean();Thread hook=new Thread(()->token.set(true),"modelforge-cancel");Runtime.getRuntime().addShutdownHook(hook);
        Explorer.Result result;
        try{result=new Explorer(model,token).generate(budget,options.containsKey("checkpoint")?Json.read(Path.of(options.get("checkpoint"))):null);}finally{Runtime.getRuntime().removeShutdownHook(hook);}
        Path output=Path.of(required(options,"out")).toAbsolutePath().normalize();
        SuiteFiles.write(output,model,result.json(),result.checkpoint(),exporter==null?null:Json.read(Path.of(options.get("bindings"))));
        System.out.println(Json.canonical(Json.obj("status",result.status(),"stopReason",result.stopReason(),"cases",result.cases().size(),"coverage",result.coverage(),"output",output.toString(),"liveExecution","NOT_RUN")));
        return result.status().equals("COMPLETE_WITHIN_BOUNDS")?0:3;
    }
    static void writeManifest(Path directory)throws IOException{
        var files=new TreeMap<String,Object>();try(var stream=Files.walk(directory)){for(Path p:stream.filter(Files::isRegularFile).sorted().toList()){byte[] data=Files.readAllBytes(p);files.put(directory.relativize(p).toString().replace('\\','/'),Json.obj("sha256",Json.sha(data),"bytes",data.length));}}
        Json.writeNew(directory.resolve("manifest.json"),Json.obj("schemaVersion",1,"files",files));
    }
    public static void verify(Path directory)throws IOException {
        Path root=directory.toAbsolutePath().normalize();if(Files.isSymbolicLink(root)||!Files.isDirectory(root,LinkOption.NOFOLLOW_LINKS))throw Json.bad("BUNDLE_PATH","Expected real directory");
        var manifest=Json.map(Json.read(root.resolve("manifest.json")));Json.keys(manifest,"schemaVersion","files");if(Json.integer(Json.need(manifest,"schemaVersion"))!=1)throw Json.bad("BUNDLE_VERSION","Unsupported manifest");
        var files=Json.map(Json.need(manifest,"files"));if(!files.keySet().containsAll(Set.of("model.json","generation.json","checkpoint.json","export-index.json")))throw Json.bad("BUNDLE_FILES","Required files missing");
        var expected=new TreeSet<>(files.keySet());expected.add("manifest.json");var actual=new TreeSet<String>();
        int visited=0;try(var stream=Files.walk(root)){var iterator=stream.iterator();while(iterator.hasNext()){Path p=iterator.next();if(++visited>25000)throw Json.bad("BUNDLE_LIMIT","Directory traversal budget exceeded");if(Files.isSymbolicLink(p))throw Json.bad("BUNDLE_SYMLINK","Symlink forbidden");if(Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS))actual.add(root.relativize(p).toString().replace('\\','/'));}}
        if(!actual.equals(expected))throw Json.bad("BUNDLE_FILES","Extra or missing files");
        for(var e:files.entrySet()){
            if(e.getKey().startsWith("/")||e.getKey().contains("\\")||Arrays.asList(e.getKey().split("/")).contains(".."))throw Json.bad("BUNDLE_PATH","Unsafe manifest entry");Path p=root.resolve(e.getKey()).normalize();if(!p.startsWith(root)||Files.size(p)>Json.MAX_BYTES)throw Json.bad("BUNDLE_LIMIT","File too large or outside bundle");var record=Json.map(e.getValue());Json.keys(record,"sha256","bytes");byte[] data=Files.readAllBytes(p);if(!Json.sha(data).equals(record.get("sha256"))||data.length!=Json.integer(record.get("bytes")))throw Json.bad("BUNDLE_HASH",e.getKey());
        }
        var model=new DomainModel(Json.read(root.resolve("model.json")));var generation=Json.map(Json.read(root.resolve("generation.json")));if(!model.digest.equals(generation.get("modelDigest")))throw Json.bad("BUNDLE_MODEL","Model digest differs");
        GenerationVerifier.verify(model,generation,Json.read(root.resolve("checkpoint.json")));
        var caseIds=new HashSet<String>();for(Object raw:Json.list(Json.need(generation,"cases"))){var test=Json.map(raw);String id=Json.str(Json.need(test,"id"));if(!caseIds.add(id))throw Json.bad("BUNDLE_DUPLICATE",id);Map<String,Object> state=model.initial;var logical=new ArrayList<Object>();for(Object item:Json.list(Json.need(test,"path"))){var step=Json.map(item);var matches=model.successors(state).stream().filter(t->t.operation().equals(step.get("operation"))&&t.outcome().equals(step.get("outcome"))&&Json.equal(t.parameters(),step.get("parameters"))).toList();if(matches.size()!=1)throw Json.bad("BUNDLE_TRANSITION","Recorded transition unavailable");var chosen=matches.getFirst();if(!Json.equal(chosen.before(),step.get("before"))||!Json.equal(chosen.after(),step.get("after"))||!Json.equal(chosen.events(),step.get("events")))throw Json.bad("BUNDLE_TRANSITION","Stored model state or events differ");logical.add(Json.obj("operation",chosen.operation(),"outcome",chosen.outcome(),"parameters",chosen.parameters()));state=chosen.after();}
            if(!id.equals(Json.digest(Json.obj("modelDigest",model.digest,"path",logical))))throw Json.bad("BUNDLE_CASE","Case digest differs");
        }
        var expectedExports=new ArrayList<Object>();
        if(files.containsKey("bindings.json")){var exporter=new CausalExporter(model,Json.read(root.resolve("bindings.json")));for(Object raw:Json.list(generation.get("cases"))){var test=Json.map(raw);var path=new ArrayList<DomainModel.Transition>();for(Object step:Json.list(test.get("path"))){var t=Json.map(step);path.add(new DomainModel.Transition(Json.str(t.get("operation")),Json.str(t.get("outcome")),Json.map(t.get("parameters")),Json.map(t.get("before")),Json.map(t.get("after")),Json.list(t.get("events")).stream().map(Json::str).toList()));}
                var exported=exporter.export(new Explorer.Case(Json.str(test.get("id")),path,List.of(),"verification"),Json.integer(Json.at(generation,"/options/seed")));Path dest=root.resolve("cases").resolve(Json.str(test.get("id")));expectedExports.add(SuiteFiles.index(Json.str(test.get("id")),exported));
                if(!Json.equal(Json.read(dest.resolve("scenario.json")),exported.scenario())||!Json.equal(Json.read(dest.resolve("policy.json")),exported.policy())||!Json.equal(Json.read(dest.resolve("mapping.json")),exported.mapping()))throw Json.bad("BUNDLE_EXPORT","Export recomputation mismatch");
            }}
        if(!Json.equal(expectedExports,Json.read(root.resolve("export-index.json"))))throw Json.bad("BUNDLE_EXPORT_INDEX","Export index differs from regenerated exports");
        var expectedNames=new TreeSet<>(Set.of("model.json","generation.json","checkpoint.json","export-index.json"));
        if(files.containsKey("bindings.json")){expectedNames.add("bindings.json");for(String id:caseIds)for(String name:List.of("scenario.json","policy.json","mapping.json"))expectedNames.add("cases/"+id+"/"+name);}
        if(!files.keySet().equals(expectedNames))throw Json.bad("BUNDLE_FILES","Unknown or missing suite artifacts");
    }
    private static void deleteOwned(Path directory)throws IOException {if(!Files.exists(directory))return;try(var stream=Files.walk(directory)){for(Path p:stream.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(p);}}
    private static void allowed(Map<String,String> opts,String... names){Set<String> valid=Set.of(names);for(String key:opts.keySet())if(!valid.contains(key))throw Json.bad("ARGUMENT",key);}
    private static String required(Map<String,String> opts,String key){if(!opts.containsKey(key))throw Json.bad("ARGUMENT","Missing --"+key);return opts.get(key);}
    private static long number(Map<String,String> opts,String key,long fallback){try{return Long.parseLong(opts.getOrDefault(key,Long.toString(fallback)));}catch(NumberFormatException ex){throw Json.bad("ARGUMENT","Invalid integer --"+key);}}
    private static int integer(Map<String,String> opts,String key,int fallback){try{return Math.toIntExact(number(opts,key,fallback));}catch(ArithmeticException ex){throw Json.bad("ARGUMENT","Integer range --"+key);}}
}
