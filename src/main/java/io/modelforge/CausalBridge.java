package io.modelforge;

import java.io.IOException;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** Executes only an explicitly selected, hash-pinned CausalQA distribution. */
public final class CausalBridge {
    private CausalBridge(){}
    private record Reply(int exit,Object document) {}
    public static int execute(Path suite,Path executable,String expectedHash,String variant,String caseId,Path output)throws IOException {
        Main.verify(suite);Path jar=executable.toAbsolutePath().normalize();
        if(!expectedHash.matches("[a-f0-9]{64}")||!Files.isRegularFile(jar,LinkOption.NOFOLLOW_LINKS)||Files.size(jar)>256L*1024*1024||!Json.sha(Files.readAllBytes(jar)).equals(expectedHash))throw Json.bad("CAUSALQA_PIN","Executable digest mismatch");
        if(!variant.matches("[A-Z][A-Z0-9_]{0,63}"))throw Json.bad("CANDIDATE_VARIANT","Invalid variant");
        var binding=Json.map(Json.read(suite.resolve("bindings.json")));if(!"fixture-v1".equals(binding.get("targetProfile")))throw Json.bad("UNSUPPORTED_CAPABILITY","This bridge requires a pinned fixture-v1 compiler/executor; workflow-v2 release lock is not yet accepted");
        var generation=Json.map(Json.read(suite.resolve("generation.json")));var cases=Json.list(generation.get("cases")).stream().map(Json::map).filter(c->caseId==null||caseId.equals(c.get("id"))).toList();if(cases.isEmpty())throw Json.bad("CASE_ID","No matching generated case");
        Path dest=output.toAbsolutePath().normalize();if(Files.exists(dest,LinkOption.NOFOLLOW_LINKS))throw Json.bad("OUTPUT_EXISTS","Campaign requires a new directory");Files.createDirectories(dest);
        var results=new ArrayList<Object>();int exit=0;
        Json.writeNew(dest.resolve("execution-lock.json"),Json.obj("schemaVersion",1,"causalqaJarSha256",expectedHash,"adapterVersion","0.1.0","profile","fixture-v1","sourceRevisionVerified",false,"releaseAcceptance","OPEN"));
        for(var test:cases){String id=Json.str(test.get("id"));Path paths=suite.resolve("cases").resolve(id);Path work=dest.resolve(id);Files.createDirectory(work);
            Reply validation=invoke(jar,List.of("validate","--scenario",paths.resolve("scenario.json").toAbsolutePath().toString(),"--policy",paths.resolve("policy.json").toAbsolutePath().toString()),work,"compile",Duration.ofSeconds(30));
            if(validation.exit()!=0||!Json.bool(Json.at(validation.document(),"/valid")))throw Json.bad("CAUSALQA_COMPILE","Export rejected by target compiler");
            Path store=work.resolve("causalqa-evidence");
            Reply run=invoke(jar,List.of("run","--scenario",paths.resolve("scenario.json").toAbsolutePath().toString(),"--policy",paths.resolve("policy.json").toAbsolutePath().toString(),"--variant",variant,"--mode","SEQUENTIAL","--store",store.toString()),work,"execute",Duration.ofSeconds(120));
            String bundleId=Json.str(Json.at(run.document(),"/id"));if(!bundleId.matches("[a-f0-9-]{36}"))throw Json.bad("CAUSALQA_BUNDLE","Invalid returned bundle identity");
            Reply gate=invoke(jar,List.of("gate","--id",bundleId,"--store",store.toString()),work,"verify",Duration.ofSeconds(30));
            if(run.exit()!=gate.exit()||!Json.equal(run.document(),gate.document()))throw Json.bad("CAUSALQA_RECOMPUTE","Independent evidence gate differs");
            var comparison=Json.map(Json.read(store.resolve(bundleId).resolve("comparison.json")));
            var a=Json.map(Json.read(store.resolve(bundleId).resolve("baseline.json")));var b=Json.map(Json.read(store.resolve(bundleId).resolve("candidate.json")));
            if(a.get("runId").equals(b.get("runId"))||!Objects.equals(a.get("scenarioDigest"),Json.at(validation.document(),"/scenarioDigest"))||!Objects.equals(a.get("scenarioDigest"),b.get("scenarioDigest")))throw Json.bad("CAUSALQA_PROVENANCE","Run pair identities do not match compiled export");
            results.add(Json.obj("caseId",id,"bundleId",bundleId,"baselineRun",a.get("runId"),"candidateRun",b.get("runId"),"status",comparison.get("status"),"complete",comparison.get("complete"),"releaseAllowed",comparison.get("releaseAllowed"),"signatures",comparison.get("signatures"),"scenarioDigest",a.get("scenarioDigest"),"gateExit",gate.exit(),"evidence","./"+id+"/causalqa-evidence/"+bundleId));
            if(gate.exit()==4)exit=4;else if(exit!=4&&gate.exit()==3)exit=3;else if(exit==0&&gate.exit()==2)exit=2;
        }
        Object report=Json.obj("schemaVersion",1,"kind","OWNED_HTTP_FIXTURE_EXECUTION","distributedInfrastructure",false,"causalqaJarSha256",expectedHash,"candidate",variant,"results",results,"releaseAcceptance","OPEN","exit",exit);
        Json.writeNew(dest.resolve("execution-index.json"),report);System.out.println(Json.canonical(report));return exit;
    }
    private static Reply invoke(Path jar,List<String> args,Path work,String label,Duration timeout)throws IOException {
        Path stdout=work.resolve(label+".stdout.txt"),stderr=work.resolve(label+".stderr.txt");var command=new ArrayList<String>();
        command.add(Path.of(System.getProperty("java.home"),"bin",System.getProperty("os.name").startsWith("Windows")?"java.exe":"java").toString());command.add("-Xmx512m");command.add("-jar");command.add(jar.toString());command.addAll(args);
        Process process=new ProcessBuilder(command).directory(work.toFile()).redirectOutput(stdout.toFile()).redirectError(stderr.toFile()).start();
        try{
            if(!process.waitFor(timeout.toMillis(),TimeUnit.MILLISECONDS)){terminate(process);throw new IOException("CausalQA child exceeded execution deadline");}
        }catch(InterruptedException ex){terminate(process);Thread.currentThread().interrupt();throw new IOException("CausalQA execution interrupted",ex);}
        if(Files.size(stdout)>Json.MAX_BYTES||Files.size(stderr)>Json.MAX_BYTES)throw new IOException("CausalQA logs exceed evidence budget");
        var documents=new ArrayList<Object>();for(String line:Files.readAllLines(stdout))if(line.startsWith("{")&&line.endsWith("}"))documents.add(Json.parse(line));
        if(documents.size()!=1)throw new IOException("CausalQA did not return one structured result; inspect owned child logs");return new Reply(process.exitValue(),documents.getFirst());
    }
    private static void terminate(Process process){process.descendants().forEach(child->child.destroyForcibly());process.destroyForcibly();}
}
