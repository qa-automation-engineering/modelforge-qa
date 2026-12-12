package io.modelforge;

import java.io.IOException;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Preflights the entire selected plan before admitting any target execution. */
public final class CausalBridge {
    private CausalBridge(){}
    public static Path pin(Path executable,String expectedHash)throws IOException{
        Path jar=executable.toAbsolutePath().normalize();
        if(!expectedHash.matches("[a-f0-9]{64}")||!Files.isRegularFile(jar,LinkOption.NOFOLLOW_LINKS)||Files.size(jar)>256L*1024*1024||!Json.sha(Files.readAllBytes(jar)).equals(expectedHash))throw Json.bad("CAUSALQA_PIN","Executable digest mismatch");return jar;
    }
    public static int execute(Path suite,Path executable,String expectedHash,String variant,String caseId,Path output,Path baselineEnvironment,Path candidateEnvironment)throws IOException{
        return execute(suite,executable,expectedHash,variant,caseId,output,baselineEnvironment,candidateEnvironment,Duration.ofMinutes(10),new AtomicBoolean(),null);
    }
    public static int execute(Path suite,Path executable,String expectedHash,String variant,String caseId,Path output,Path baselineEnvironment,Path candidateEnvironment,Duration timeout,AtomicBoolean cancelled,Object compatibilityLock)throws IOException{
        long deadline=System.nanoTime()+timeout.toNanos();if(timeout.isNegative()||timeout.isZero()||timeout.compareTo(Duration.ofHours(2))>0)throw Json.bad("CAMPAIGN_BUDGET","Expected 1..7200 seconds");
        suite=suite.toAbsolutePath().normalize();Main.verify(suite);Path jar=pin(executable,expectedHash);
        if(!variant.matches("[A-Z][A-Z0-9_]{0,63}"))throw Json.bad("CANDIDATE_VARIANT","Invalid variant");
        var binding=Json.map(Json.read(suite.resolve("bindings.json")));String profile=Json.str(binding.get("targetProfile"));
        if(!Set.of("fixture-v1","workflow-v2").contains(profile))throw Json.bad("UNSUPPORTED_CAPABILITY",profile);
        if(profile.equals("workflow-v2")&&(baselineEnvironment==null||candidateEnvironment==null))throw Json.bad("ENVIRONMENT","Workflow requires explicit independent environments");
        Object admitted=CompatibilityLock.admit(compatibilityLock,expectedHash,binding);
        var generation=Json.map(Json.read(suite.resolve("generation.json")));var all=Json.list(generation.get("cases")).stream().map(Json::map).toList();
        var cases=all.stream().filter(c->caseId==null||caseId.equals(c.get("id"))).toList();if(cases.isEmpty())throw Json.bad("CASE_ID","No matching generated case");
        var compilers=new TreeMap<String,Object>();
        // Preflight ALL exports, not just the first one; none of these pure calls constructs a transport.
        try(var compiler=new CausalProbe.Session(jar)){for(var test:all){if(cancelled.get()||System.nanoTime()>=deadline)throw Json.bad("PREFLIGHT_BUDGET","Cancelled or deadline reached before execution");String id=Json.str(test.get("id"));Path paths=suite.resolve("cases").resolve(id);
            compilers.put(id,compiler.compile(paths.resolve("scenario.json"),paths.resolve("policy.json"),profile));
            if(profile.equals("workflow-v2"))compiler.environments(paths.resolve("scenario.json"),baselineEnvironment,candidateEnvironment);
        }}
        Path dest=output.toAbsolutePath().normalize();if(Files.exists(dest,LinkOption.NOFOLLOW_LINKS))throw Json.bad("OUTPUT_EXISTS","Campaign requires a new directory");Files.createDirectories(dest);
        Json.writeNew(dest.resolve("compatibility-lock.json"),admitted);
        EvidenceFiles.copyTree(suite,dest.resolve("suite"));var records=new ArrayList<Object>();var selected=new HashSet<String>();cases.forEach(c->selected.add(Json.str(c.get("id"))));
        Json.writeNew(dest.resolve("execution-lock.json"),Json.obj("schemaVersion",1,"causalqaJarSha256",expectedHash,"adapterVersion","1.0.0","profile",profile,"sourceRevisionVerified",false,"baselineEnvironmentDigest",baselineEnvironment==null?null:Json.digest(Json.read(baselineEnvironment)),"candidateEnvironmentDigest",candidateEnvironment==null?null:Json.digest(Json.read(candidateEnvironment))));
        int aggregate=0;
        for(var test:all){String id=Json.str(test.get("id"));
            if(!selected.contains(id)){records.add(Json.obj("caseId",id,"execution","NOT_SELECTED"));aggregate=combine(aggregate,3);continue;}
            if(cancelled.get()||System.nanoTime()>=deadline-Duration.ofSeconds(3).toNanos()){records.add(Json.obj("caseId",id,"execution",cancelled.get()?"CANCELLED":"DEADLINE"));aggregate=combine(aggregate,3);continue;}
            Path work=dest.resolve(id);Files.createDirectory(work);Json.writeNew(work.resolve("compiler.json"),compilers.get(id));Path paths=dest.resolve("suite/cases").resolve(id),store=work.resolve("causalqa-evidence");
            try{
                long remaining=deadline-System.nanoTime()-Duration.ofSeconds(2).toNanos();if(remaining<Duration.ofSeconds(5).toNanos())throw new IOException("Insufficient campaign reserve for a new comparison");
                var runArgs=new ArrayList<>(List.of(profile.equals("workflow-v2")?"workflow":"run","--scenario",paths.resolve("scenario.json").toString(),"--policy",paths.resolve("policy.json").toString(),"--store",store.toString()));
                if(profile.equals("workflow-v2"))runArgs.addAll(List.of("--baseline",baselineEnvironment.toAbsolutePath().toString(),"--candidate",candidateEnvironment.toAbsolutePath().toString(),"--confirm","owned-test-lab","--seconds",Long.toString(Math.max(1,Math.min(90,Duration.ofNanos(remaining).toSeconds()-3)))));
                else runArgs.addAll(List.of("--variant",variant,"--mode","SEQUENTIAL"));
                var run=ChildProcess.invoke(jar,runArgs,work,"execute",Duration.ofNanos(Math.min(Duration.ofSeconds(120).toNanos(),remaining)),cancelled);
                String bundleId=Json.str(Json.at(run.document(),"/id"));if(!bundleId.matches("[a-f0-9-]{36}"))throw Json.bad("CAUSALQA_BUNDLE","Invalid returned bundle identity");
                var gate=ChildProcess.invoke(jar,List.of("gate","--id",bundleId,"--store",store.toString()),work,"verify",Duration.ofNanos(Math.max(1,Math.min(Duration.ofSeconds(30).toNanos(),deadline-System.nanoTime()))),cancelled);
                if(run.exit()!=gate.exit()||!Json.equal(run.document(),gate.document()))throw Json.bad("CAUSALQA_RECOMPUTE","Independent saved evidence gate differs");
                var comparison=Json.map(Json.read(store.resolve(bundleId).resolve("comparison.json")));
                records.add(Json.obj("caseId",id,"execution","RECORDED","bundleId",bundleId,"status",comparison.get("status"),"complete",comparison.get("complete"),"releaseAllowed",comparison.get("releaseAllowed"),"signatures",comparison.get("signatures"),"gateExit",gate.exit()));aggregate=combine(aggregate,gate.exit());
            }catch(IOException|IllegalArgumentException ex){
                // No rerun-to-green. A failed trial stays in the inventory and subsequent obligations remain visible.
                records.add(Json.obj("caseId",id,"execution","INFRA_ERROR","code","TARGET_EXECUTION_FAILED","detail","Inspect retained owned child logs"));aggregate=combine(aggregate,4);
            }
        }
        if(!"COMPLETE_WITHIN_BOUNDS".equals(generation.get("status")))aggregate=combine(aggregate,3);
        Object index=Json.obj("schemaVersion",2,"kind","MODEL_FORGE_CAMPAIGN","modelDigest",generation.get("modelDigest"),"suiteManifestDigest",Json.digest(Json.read(suite.resolve("manifest.json"))),"targetProfile",profile,"causalqaJarSha256",expectedHash,"candidate",variant,"results",records,"exit",aggregate);
        Json.writeNew(dest.resolve("execution-index.json"),index);EvidenceFiles.seal(dest,"campaign-v2");
        Object reconciled=CampaignVerifier.verify(dest,jar,expectedHash,Duration.ofNanos(Math.max(0,deadline-System.nanoTime())));System.out.println(Json.canonical(reconciled));return (int)Json.integer(Json.at(reconciled,"/exit"));
    }
    static int combine(int a,int b){if(a==4||b==4)return 4;if(a==3||b==3)return 3;if(a==2||b==2)return 2;return 0;}
}
