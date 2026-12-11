package io.modelforge;

import java.io.IOException;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Offline model exploration CLI. Generated coverage never implies real system execution. */
public final class Main {
    private Main(){}
    public static void main(String[] args){int code;try{code=run(args);}catch(IllegalArgumentException ex){System.err.println(Json.canonical(Json.obj("status","INVALID_INPUT","detail",ex.getMessage())));code=64;}catch(IOException ex){System.err.println(Json.canonical(Json.obj("status","INFRA_ERROR","detail",ex.getMessage())));code=4;}if(code!=0)System.exit(code);}
    public static int run(String[] args)throws IOException {
        if(args.length==0||args[0].equals("--help")){System.out.println("ModelForge QA development core\nvalidate --model file\ngenerate --model file --strategy NAME --seed N --out NEW_DIRECTORY [--bindings file] [--seconds N]\nverify --bundle DIRECTORY\nStrategies: bounded-systematic, stateful-random, boundaries, coverage-guided, risk-weighted, regression-seeded\nRuntime execution and release acceptance are separate gates.");return 0;}
        var options=new TreeMap<String,String>();for(int i=1;i<args.length;i+=2){if(!args[i].startsWith("--")||i+1>=args.length||options.putIfAbsent(args[i].substring(2),args[i+1])!=null)throw Json.bad("ARGUMENTS","Expected unique --key value pairs");}
        if(args[0].equals("execute")){allowed(options,"suite","causalqa-jar","jar-sha256","variant","case","out");return CausalBridge.execute(Path.of(required(options,"suite")),Path.of(required(options,"causalqa-jar")),required(options,"jar-sha256"),options.getOrDefault("variant","CLEAN"),options.get("case"),Path.of(required(options,"out")));}
        if(args[0].equals("verify")){allowed(options,"bundle");verify(Path.of(required(options,"bundle")));System.out.println("SUITE_STRUCTURE_AND_MODEL_PATHS_VERIFIED; LIVE_EXECUTION_NOT_CLAIMED");return 0;}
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
        Path output=Path.of(required(options,"out")).toAbsolutePath().normalize();if(Files.exists(output,LinkOption.NOFOLLOW_LINKS))throw Json.bad("OUTPUT_EXISTS","Choose a new output directory");
        Files.createDirectories(output.getParent());Path staging=Files.createTempDirectory(output.getParent(),".modelforge-staging-");boolean saved=false;
        try{
            Json.writeNew(staging.resolve("model.json"),model.source);Json.writeNew(staging.resolve("generation.json"),result.json());Json.writeNew(staging.resolve("checkpoint.json"),result.checkpoint());
            var exports=new ArrayList<Object>();
            if(exporter!=null){Json.writeNew(staging.resolve("bindings.json"),Json.read(Path.of(options.get("bindings"))));for(var test:result.cases()){
                var exported=exporter.export(test,budget.seed());Path dest=staging.resolve("cases").resolve(test.id());
                Json.writeNew(dest.resolve("scenario.json"),exported.scenario());Json.writeNew(dest.resolve("policy.json"),exported.policy());Json.writeNew(dest.resolve("mapping.json"),exported.mapping());
                exports.add(Json.obj("caseId",test.id(),"scenarioDigest",exported.scenarioDigest(),"policyDigest",exported.policyDigest(),"conformance","NOT_RUN","execution","NOT_RUN"));
            }}
            Json.writeNew(staging.resolve("export-index.json"),exports);writeManifest(staging);
            try{Files.move(staging,output,StandardCopyOption.ATOMIC_MOVE);}catch(AtomicMoveNotSupportedException ex){Files.move(staging,output);}saved=true;
        }finally{if(!saved)deleteOwned(staging);}
        System.out.println(Json.canonical(Json.obj("status",result.status(),"stopReason",result.stopReason(),"cases",result.cases().size(),"coverage",result.coverage(),"output",output.toString(),"liveExecution","NOT_RUN")));
        return result.status().equals("COMPLETE_WITHIN_BOUNDS")?0:3;
    }
    private static void writeManifest(Path directory)throws IOException{
        var files=new TreeMap<String,Object>();try(var stream=Files.walk(directory)){for(Path p:stream.filter(Files::isRegularFile).sorted().toList()){byte[] data=Files.readAllBytes(p);files.put(directory.relativize(p).toString().replace('\\','/'),Json.obj("sha256",Json.sha(data),"bytes",data.length));}}
        Json.writeNew(directory.resolve("manifest.json"),Json.obj("schemaVersion",1,"files",files));
    }
    public static void verify(Path directory)throws IOException {
        Path root=directory.toAbsolutePath().normalize();if(Files.isSymbolicLink(root)||!Files.isDirectory(root,LinkOption.NOFOLLOW_LINKS))throw Json.bad("BUNDLE_PATH","Expected real directory");
        var manifest=Json.map(Json.read(root.resolve("manifest.json")));Json.keys(manifest,"schemaVersion","files");if(Json.integer(Json.need(manifest,"schemaVersion"))!=1)throw Json.bad("BUNDLE_VERSION","Unsupported manifest");
        var files=Json.map(Json.need(manifest,"files"));if(!files.keySet().containsAll(Set.of("model.json","generation.json","checkpoint.json","export-index.json")))throw Json.bad("BUNDLE_FILES","Required files missing");
        var expected=new TreeSet<>(files.keySet());expected.add("manifest.json");var actual=new TreeSet<String>();
        try(var stream=Files.walk(root)){for(Path p:stream.toList()){if(Files.isSymbolicLink(p))throw Json.bad("BUNDLE_SYMLINK","Symlink forbidden");if(Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS))actual.add(root.relativize(p).toString().replace('\\','/'));}}
        if(!actual.equals(expected))throw Json.bad("BUNDLE_FILES","Extra or missing files");
        for(var e:files.entrySet()){
            if(e.getKey().startsWith("/")||e.getKey().contains("\\")||Arrays.asList(e.getKey().split("/")).contains(".."))throw Json.bad("BUNDLE_PATH","Unsafe manifest entry");Path p=root.resolve(e.getKey()).normalize();if(!p.startsWith(root)||Files.size(p)>Json.MAX_BYTES)throw Json.bad("BUNDLE_LIMIT","File too large or outside bundle");var record=Json.map(e.getValue());Json.keys(record,"sha256","bytes");byte[] data=Files.readAllBytes(p);if(!Json.sha(data).equals(record.get("sha256"))||data.length!=Json.integer(record.get("bytes")))throw Json.bad("BUNDLE_HASH",e.getKey());
        }
        var model=new DomainModel(Json.read(root.resolve("model.json")));var generation=Json.map(Json.read(root.resolve("generation.json")));if(!model.digest.equals(generation.get("modelDigest")))throw Json.bad("BUNDLE_MODEL","Model digest differs");
        var caseIds=new HashSet<String>();for(Object raw:Json.list(Json.need(generation,"cases"))){var test=Json.map(raw);String id=Json.str(Json.need(test,"id"));if(!caseIds.add(id))throw Json.bad("BUNDLE_DUPLICATE",id);Map<String,Object> state=model.initial;var logical=new ArrayList<Object>();for(Object item:Json.list(Json.need(test,"path"))){var step=Json.map(item);var matches=model.successors(state).stream().filter(t->t.operation().equals(step.get("operation"))&&t.outcome().equals(step.get("outcome"))&&Json.equal(t.parameters(),step.get("parameters"))).toList();if(matches.size()!=1)throw Json.bad("BUNDLE_TRANSITION","Recorded transition unavailable");var chosen=matches.getFirst();if(!Json.equal(chosen.before(),step.get("before"))||!Json.equal(chosen.after(),step.get("after"))||!Json.equal(chosen.events(),step.get("events")))throw Json.bad("BUNDLE_TRANSITION","Stored model state or events differ");logical.add(Json.obj("operation",chosen.operation(),"outcome",chosen.outcome(),"parameters",chosen.parameters()));state=chosen.after();}
            if(!id.equals(Json.digest(Json.obj("modelDigest",model.digest,"path",logical))))throw Json.bad("BUNDLE_CASE","Case digest differs");
        }
        if(files.containsKey("bindings.json")){var exporter=new CausalExporter(model,Json.read(root.resolve("bindings.json")));for(Object raw:Json.list(generation.get("cases"))){var test=Json.map(raw);var path=new ArrayList<DomainModel.Transition>();for(Object step:Json.list(test.get("path"))){var t=Json.map(step);path.add(new DomainModel.Transition(Json.str(t.get("operation")),Json.str(t.get("outcome")),Json.map(t.get("parameters")),Json.map(t.get("before")),Json.map(t.get("after")),Json.list(t.get("events")).stream().map(Json::str).toList()));}
                var exported=exporter.export(new Explorer.Case(Json.str(test.get("id")),path,List.of(),"verification"),Json.integer(Json.at(generation,"/options/seed")));Path dest=root.resolve("cases").resolve(Json.str(test.get("id")));
                if(!Json.equal(Json.read(dest.resolve("scenario.json")),exported.scenario())||!Json.equal(Json.read(dest.resolve("policy.json")),exported.policy())||!Json.equal(Json.read(dest.resolve("mapping.json")),exported.mapping()))throw Json.bad("BUNDLE_EXPORT","Export recomputation mismatch");
            }}
    }
    private static void deleteOwned(Path directory)throws IOException {if(!Files.exists(directory))return;try(var stream=Files.walk(directory)){for(Path p:stream.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(p);}}
    private static void allowed(Map<String,String> opts,String... names){Set<String> valid=Set.of(names);for(String key:opts.keySet())if(!valid.contains(key))throw Json.bad("ARGUMENT",key);}
    private static String required(Map<String,String> opts,String key){if(!opts.containsKey(key))throw Json.bad("ARGUMENT","Missing --"+key);return opts.get(key);}
    private static long number(Map<String,String> opts,String key,long fallback){try{return Long.parseLong(opts.getOrDefault(key,Long.toString(fallback)));}catch(NumberFormatException ex){throw Json.bad("ARGUMENT","Invalid integer --"+key);}}
    private static int integer(Map<String,String> opts,String key,int fallback){try{return Math.toIntExact(number(opts,key,fallback));}catch(ArithmeticException ex){throw Json.bad("ARGUMENT","Integer range --"+key);}}
}
