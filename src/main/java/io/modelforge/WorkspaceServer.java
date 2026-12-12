package io.modelforge;

import com.sun.net.httpserver.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Loopback Models/Exploration workspace. Imported documents cannot select executables or destinations. */
public final class WorkspaceServer implements AutoCloseable {
    private final HttpServer server;
    private final ExecutorService http=Executors.newFixedThreadPool(4),worker=Executors.newSingleThreadExecutor();
    private final Path root,models;
    private final String nonce=UUID.randomUUID().toString();
    private final Map<String,Job> jobs=new ConcurrentHashMap<>();
    private final AtomicBoolean busy=new AtomicBoolean();
    private final Object trusted;
    private static final class Job{
        final String id;final AtomicBoolean cancelled=new AtomicBoolean();volatile String status="QUEUED",kind="GENERATION";volatile Object result,error;
        Job(String id){this.id=id;}
        Object json(){return Json.obj("id",id,"kind",kind,"status",status,"result",result,"error",error);}
    }
    public WorkspaceServer(Path root,Path models,int port,Object trusted)throws IOException{
        this.root=root.toAbsolutePath().normalize();this.models=models.toAbsolutePath().normalize();this.trusted=trusted;Files.createDirectories(this.root);
        if(Files.isSymbolicLink(this.root))throw Json.bad("WORKSPACE_PATH","Symlink workspace forbidden");
        try(var files=Files.list(this.root)){for(Path p:files.filter(x->x.getFileName().toString().matches("[a-f0-9-]{36}")).toList()){Path state=p.resolve("job.json");if(Files.isRegularFile(state)){var raw=Json.map(Json.read(state));var j=new Job(Json.str(raw.get("id")));j.status=Json.str(raw.get("status"));j.kind=Json.str(raw.getOrDefault("kind","LEGACY"));j.result=raw.get("result");j.error=raw.get("error");if(Set.of("RUNNING","QUEUED").contains(j.status)){j.status="INTERRUPTED";j.error=Json.obj("code","SERVER_RESTARTED","detail","Previous work was interrupted; its files remain available");save(j);}jobs.put(j.id,j);}}}
        server=HttpServer.create(new InetSocketAddress("127.0.0.1",port),16);server.setExecutor(http);server.createContext("/",this::handle);server.start();
    }
    public int port(){return server.getAddress().getPort();}
    private void save(Job job)throws IOException{Path directory=root.resolve(job.id);Files.createDirectories(directory);Path staging=directory.resolve("job-next.json");Files.writeString(staging,Json.canonical(job.json()),StandardCharsets.UTF_8);try{Files.move(staging,directory.resolve("job.json"),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}catch(AtomicMoveNotSupportedException ex){Files.move(staging,directory.resolve("job.json"),StandardCopyOption.REPLACE_EXISTING);}}
    private void handle(HttpExchange exchange)throws IOException{
        try{
            String host=exchange.getRequestHeaders().getFirst("Host"),origin=exchange.getRequestHeaders().getFirst("Origin"),site=exchange.getRequestHeaders().getFirst("Sec-Fetch-Site");String expected="127.0.0.1:"+port();
            String path=exchange.getRequestURI().getPath(),method=exchange.getRequestMethod();
            boolean navigation=method.equals("GET")&&path.equals("/")&&"navigate".equals(exchange.getRequestHeaders().getFirst("Sec-Fetch-Mode"))&&"document".equals(exchange.getRequestHeaders().getFirst("Sec-Fetch-Dest"));
            if(!expected.equals(host)||origin!=null&&!origin.equals("http://"+expected)||site!=null&&!Set.of("same-origin","none").contains(site)&&!navigation){reply(exchange,403,Json.obj("code","ORIGIN_REJECTED"));return;}
            if(method.equals("GET")&&path.equals("/")){String page=resource("/ui/workspace.html");bytes(exchange,200,"text/html; charset=utf-8",page.getBytes(StandardCharsets.UTF_8));return;}
            if(method.equals("GET")&&path.equals("/workspace.js")){bytes(exchange,200,"application/javascript",resource("/ui/workspace.js").getBytes(StandardCharsets.UTF_8));return;}
            if(method.equals("GET")&&path.equals("/api/session")){reply(exchange,200,Json.obj("nonce",nonce,"executionConfigured",trusted!=null,"jobs",jobs.values().stream().sorted(Comparator.comparing(j->j.id)).map(Job::json).toList()));return;}
            if(method.equals("GET")&&path.startsWith("/api/sample/")){
                String name=path.substring("/api/sample/".length());if(!Set.of("orders","orders-live","subscriptions-live","banking-live").contains(name))throw Json.bad("SAMPLE","Unknown sample");reply(exchange,200,Json.obj("model",Files.readString(models.resolve(name+".json")),"bindings",Files.readString(models.resolve(name+".bindings.json"))));return;
            }
            if(method.equals("GET")&&path.matches("/api/jobs/[a-f0-9-]{36}")){Job j=job(path.substring(path.lastIndexOf('/')+1));reply(exchange,200,j.json());return;}
            if(method.equals("GET")&&path.startsWith("/files/")){
                String[] parts=path.substring(7).split("/",2);if(parts.length!=2||!parts[0].matches("[a-f0-9-]{36}"))throw Json.bad("FILE_PATH","Invalid job file path");Job j=job(parts[0]);String relative=parts[1];if(!relative.equals("report.html")&&!relative.startsWith("suite/")&&!relative.startsWith("campaign/")&&!relative.startsWith("corpus/"))throw Json.bad("FILE_PATH","Only generated evidence is served");Path owned=root.resolve(j.id),file=EvidenceFiles.child(owned,relative);for(Path cursor=file;cursor!=null&&cursor.startsWith(owned);cursor=cursor.getParent())if(Files.isSymbolicLink(cursor))throw Json.bad("FILE_PATH","Symlink forbidden");if(!Files.isRegularFile(file)||Files.size(file)>EvidenceFiles.FILE_LIMIT){reply(exchange,404,Json.obj("code","FILE_NOT_AVAILABLE"));return;}String type=file.toString().endsWith(".html")?"text/html; charset=utf-8":file.toString().endsWith(".json")?"application/json; charset=utf-8":"text/plain; charset=utf-8";bytes(exchange,200,type,Files.readAllBytes(file));return;
            }
            if(method.equals("GET")&&path.matches("/reports/[a-f0-9-]{36}")){Job j=job(path.substring(path.lastIndexOf('/')+1));Path report=root.resolve(j.id+"/report.html");if(!Files.isRegularFile(report)){reply(exchange,404,Json.obj("code","REPORT_NOT_AVAILABLE"));return;}bytes(exchange,200,"text/html; charset=utf-8",Files.readAllBytes(report));return;}
            if(!method.equals("POST")){reply(exchange,404,Json.obj("code","NOT_FOUND"));return;}
            if(!nonce.equals(exchange.getRequestHeaders().getFirst("X-ModelForge-Nonce"))){reply(exchange,403,Json.obj("code","NONCE_REQUIRED"));return;}
            byte[] body=exchange.getRequestBody().readNBytes(1024*1024+1);if(body.length>1024*1024){reply(exchange,413,Json.obj("code","REQUEST_LIMIT"));return;}var request=Json.map(Json.parse(new String(body,StandardCharsets.UTF_8)));
            if(path.equals("/api/validate")){Json.keys(request,"model","bindings");var model=new DomainModel(Json.parse(Json.str(Json.need(request,"model"))));String binding=Json.str(Json.need(request,"bindings"));var exporter=binding.isBlank()?null:new CausalExporter(model,Json.parse(binding));reply(exchange,200,Json.obj("status","VALID","modelId",model.id,"modelDigest",model.digest,"bindingDigest",exporter==null?null:exporter.digest));return;}
            if(path.equals("/api/generate")){
                Json.keys(request,"model","bindings","strategy","seed","maxCases","seconds");var model=new DomainModel(Json.parse(Json.str(Json.need(request,"model"))));String bindingText=Json.str(Json.need(request,"bindings"));Object binding=bindingText.isBlank()?null:Json.parse(bindingText);if(binding!=null)new CausalExporter(model,binding);
                Explorer.Strategy strategy=Explorer.Strategy.valueOf(Json.str(Json.need(request,"strategy")));long seed=Long.parseLong(Json.str(Json.need(request,"seed")));int maxCases=Integer.parseInt(Json.str(Json.need(request,"maxCases"))),seconds=Integer.parseInt(Json.str(Json.need(request,"seconds")));if(maxCases<1||maxCases>1000||seconds<1||seconds>300)throw Json.bad("BUDGET","Cases 1..1000 and seconds 1..300 required");
                if(!busy.compareAndSet(false,true)){reply(exchange,409,Json.obj("code","WORKER_BUSY","detail","Cancel or wait for the current job"));return;}
                Job j=new Job(UUID.randomUUID().toString());jobs.put(j.id,j);save(j);worker.submit(()->{
                    try{j.status="RUNNING";save(j);var options=new Explorer.Options(strategy,seed,10000,maxCases,model.maxSteps,100000,Duration.ofSeconds(seconds),128L*1024*1024,Map.of(),List.of());var generated=new Explorer(model,j.cancelled).generate(options);Path suite=root.resolve(j.id+"/suite");SuiteFiles.write(suite,model,generated.json(),generated.checkpoint(),binding);HtmlReport.write(suite,null,root.resolve(j.id+"/report.html"));j.result=Json.obj("exploration",generated.status(),"stopReason",generated.stopReason(),"plannedCoverage",Json.at(generated.coverage(),"/planned"),"generatedCases",generated.cases().size(),"exportedCases",binding==null?0:generated.cases().size(),"frontierEntries",Json.list(Json.at(generated.checkpoint(),"/frontier")).size(),"executedPairs",0,"oracleVerifiedPairs",0,"report","/files/"+j.id+"/report.html");j.status=j.cancelled.get()?"CANCELLED":"COMPLETED";
                    }catch(Exception ex){fail(j,ex);}finally{try{save(j);}catch(IOException ex){j.status="PERSISTENCE_ERROR";}busy.set(false);}
                });reply(exchange,202,j.json());return;
            }
            if(path.equals("/api/cancel")){Json.keys(request,"jobId");Job j=job(Json.str(Json.need(request,"jobId")));if(j.kind.equals("CORPUS")&&Set.of("QUEUED","RUNNING").contains(j.status)){reply(exchange,409,Json.obj("code","ARCHIVE_IN_PROGRESS","detail","The verified archive operation must finish"));return;}j.cancelled.set(true);reply(exchange,200,j.json());return;}
            if(path.equals("/api/remember")){
                Json.keys(request,"jobId","caseId","signature");Job source=job(Json.str(Json.need(request,"jobId")));if(!source.status.equals("COMPLETED")||trusted==null||!Files.isRegularFile(root.resolve(source.id+"/campaign/execution-index.json")))throw Json.bad("JOB_STATE","A completed execution and trusted target are required");String caseId=Json.str(Json.need(request,"caseId")),signature=Json.str(Json.need(request,"signature"));if(!caseId.matches("[a-f0-9]{64}")||signature.length()>1024)throw Json.bad("CORPUS_SELECTION","Invalid case or signature");if(!busy.compareAndSet(false,true)){reply(exchange,409,Json.obj("code","WORKER_BUSY"));return;}
                Job j=new Job(UUID.randomUUID().toString());j.kind="CORPUS";jobs.put(j.id,j);save(j);worker.submit(()->{try{j.status="RUNNING";save(j);var config=Json.map(trusted);Path entry=root.resolve(j.id+"/corpus");RegressionCorpus.remember(root.resolve(source.id+"/campaign"),Path.of(Json.str(Json.need(config,"causalqaJar"))),Json.str(Json.need(config,"jarSha256")),caseId,signature,entry);j.result=Json.obj("status","CONFIRMED_REGRESSION_SAVED","caseId",caseId,"signature",signature,"entry","/files/"+j.id+"/corpus/entry.json","localEntry",entry.resolve("entry.json").toString());j.status="COMPLETED";}catch(Exception ex){fail(j,ex);}finally{try{save(j);}catch(IOException ex){j.status="PERSISTENCE_ERROR";}busy.set(false);}});reply(exchange,202,j.json());return;
            }
            if(path.equals("/api/execute")){
                Json.keys(request,"jobId");Job source=job(Json.str(Json.need(request,"jobId")));if(!source.status.equals("COMPLETED"))throw Json.bad("JOB_STATE","Completed generation required");if(trusted==null){reply(exchange,409,Json.obj("code","CAUSALQA_NOT_CONFIGURED","detail","Start with a trusted execution configuration"));return;}
                var config=Json.map(trusted);Json.keys(config,"causalqaJar","jarSha256","baseline","candidate","compatibilityLock","variant");Path suite=root.resolve(source.id+"/suite");Main.verify(suite);if(!busy.compareAndSet(false,true)){reply(exchange,409,Json.obj("code","WORKER_BUSY"));return;}
                Job j=new Job(UUID.randomUUID().toString());j.kind="EXECUTION";jobs.put(j.id,j);save(j);worker.submit(()->{try{j.status="RUNNING";save(j);Path campaign=root.resolve(j.id+"/campaign"),jar=Path.of(Json.str(Json.need(config,"causalqaJar")));String hash=Json.str(Json.need(config,"jarSha256"));int exit=CausalBridge.execute(suite,jar,hash,Json.str(config.getOrDefault("variant","CLEAN")),null,campaign,config.containsKey("baseline")?Path.of(Json.str(config.get("baseline"))):null,config.containsKey("candidate")?Path.of(Json.str(config.get("candidate"))):null,Duration.ofMinutes(10),j.cancelled,config.get("compatibilityLock"));Object summary=CampaignVerifier.verify(campaign,jar,hash);HtmlReport.write(campaign,summary,root.resolve(j.id+"/report.html"));j.result=Json.obj("exit",exit,"coverage",Json.at(summary,"/coverage"),"regressions",Json.list(Json.at(summary,"/results")).stream().filter(r->Boolean.TRUE.equals(Json.at(r,"/oracleVerified"))&&"REGRESSION".equals(Json.at(r,"/status"))).flatMap(r->Json.list(Json.at(r,"/signatures")).stream().map(signature->Json.obj("caseId",Json.at(r,"/caseId"),"signature",signature))).limit(200).toList(),"report","/files/"+j.id+"/report.html");j.status=j.cancelled.get()?"CANCELLED":"COMPLETED";}catch(Exception ex){fail(j,ex);}finally{try{save(j);}catch(IOException ex){j.status="PERSISTENCE_ERROR";}busy.set(false);}});reply(exchange,202,j.json());return;
            }
            reply(exchange,404,Json.obj("code","NOT_FOUND"));
        }catch(IllegalArgumentException ex){reply(exchange,400,ex instanceof ModelProblem problem?problem.json():Json.obj("code","INVALID_INPUT","detail",Objects.toString(ex.getMessage(),"Invalid input")));}catch(Exception ex){reply(exchange,500,Json.obj("code","WORKSPACE_FAILURE","detail","Workspace operation failed; retained files are unchanged"));}
    }
    private Job job(String id){Job j=jobs.get(id);if(j==null)throw Json.bad("JOB_NOT_FOUND","Unknown job");return j;}
    private static void fail(Job j,Exception ex){j.status=j.cancelled.get()?"CANCELLED":"FAILED";j.error=ex instanceof ModelProblem problem?problem.json():Json.obj("code","JOB_FAILED","detail",Objects.toString(ex.getMessage(),"Job failed"));}
    private static String resource(String name)throws IOException{try(InputStream in=WorkspaceServer.class.getResourceAsStream(name)){if(in==null)throw new IOException("Workspace resource missing");return new String(in.readAllBytes(),StandardCharsets.UTF_8);}}
    private static void reply(HttpExchange e,int status,Object value)throws IOException{bytes(e,status,"application/json; charset=utf-8",Json.canonical(value).getBytes(StandardCharsets.UTF_8));}
    private static void bytes(HttpExchange e,int status,String type,byte[] data)throws IOException{var h=e.getResponseHeaders();h.set("Content-Type",type);h.set("X-Content-Type-Options","nosniff");h.set("Cache-Control","no-store");h.set("Content-Security-Policy","default-src 'self'; style-src 'self' 'unsafe-inline'; frame-ancestors http://127.0.0.1:18780; base-uri 'none'; form-action 'self'");e.sendResponseHeaders(status,data.length);try(var stream=e.getResponseBody()){stream.write(data);}e.close();}
    public void close(){jobs.values().forEach(j->j.cancelled.set(true));server.stop(0);worker.shutdownNow();http.shutdownNow();}
}
