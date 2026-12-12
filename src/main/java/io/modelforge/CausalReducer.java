package io.modelforge;

import java.io.*;
import java.lang.reflect.*;
import java.net.URLClassLoader;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;

/** Delegates dependency-closed reduction to CausalQA, with fresh owned environments per trial. */
public final class CausalReducer {
    private CausalReducer(){}
    public record Environments(Object baseline,Object candidate,AutoCloseable owner) implements AutoCloseable{
        public void close()throws IOException{try{owner.close();}catch(InterruptedException ex){Thread.currentThread().interrupt();throw new IOException("Owned environment cleanup interrupted",ex);}catch(Exception ex){throw new IOException("Owned environment cleanup failed",ex);}}
    }
    @FunctionalInterface public interface Factory {Environments fresh(Path evidence,Duration remaining)throws Exception;}
    public static Object minimize(Path suite,String caseId,String signature,Path executable,String hash,Path output,Factory environments)throws Exception{
        Main.verify(suite);CausalBridge.pin(executable,hash);if(Files.exists(output))throw Json.bad("OUTPUT_EXISTS","Reduction needs a new directory");Files.createDirectories(output);
        Object original=Json.read(suite.resolve("cases/"+caseId+"/scenario.json")),policyDocument=Json.read(suite.resolve("cases/"+caseId+"/policy.json"));if(Json.integer(Json.at(original,"/schemaVersion"))!=2)throw Json.bad("REDUCTION_PROFILE","Fresh lab reduction requires workflow-v2");
        var generation=Json.list(Json.at(Json.read(suite.resolve("generation.json")),"/cases"));Object logical=generation.stream().filter(c->caseId.equals(Json.at(c,"/id"))).findFirst().orElseThrow();
        long end=System.nanoTime()+Duration.ofMinutes(10).toNanos();
        try(var loader=new URLClassLoader(new java.net.URL[]{executable.toUri().toURL()},ClassLoader.getPlatformClassLoader())){
            Class<?> json=loader.loadClass("io.causalqa.core.Json"),workflow=loader.loadClass("io.causalqa.application.HttpWorkflow"),policy=loader.loadClass("io.causalqa.classification.Policy"),storeType=loader.loadClass("io.causalqa.evidence.EvidenceStore"),minimizer=loader.loadClass("io.causalqa.minimizer.FailureMinimizer"),trialType=loader.loadClass("io.causalqa.minimizer.FailureMinimizer$Trial");
            Method parse=json.getMethod("parse",String.class),canonical=json.getMethod("canonical",Object.class);Object wire=parse.invoke(null,Json.canonical(original));Object plan=workflow.getMethod("compile",Object.class).invoke(null,wire),scenario=plan.getClass().getMethod("scenario").invoke(plan);Object fullPolicy=policy.getMethod("compile",scenario.getClass(),Object.class).invoke(null,scenario,parse.invoke(null,Json.canonical(policyDocument)));
            var retained=new ArrayList<Object>();int[] trialCount={0};
            class Runner {
                Object blocked(Object sub,Object subPolicy,Path destination,String reason)throws Exception{
                    Json.writeNew(destination.resolve("admission.json"),Json.obj("status","MODEL_ILLEGAL_REDUCTION","networkAdmitted",false,"detail",reason));
                    Class<?> runType=loader.loadClass("io.causalqa.core.Model$Run");String digest=(String)sub.getClass().getMethod("digest").invoke(sub),fixture=(String)sub.getClass().getMethod("fixture").invoke(sub);long seed=(long)sub.getClass().getMethod("seed").invoke(sub);
                    var a=Json.obj("schemaVersion",1,"runId",UUID.randomUUID().toString(),"version","MODEL_LEGALITY_REJECTED","fixture",fixture,"scenarioDigest",digest,"seed",seed,"outcome","BLOCKED","observations",List.of(),"completed",List.of(),"detail",reason);Object ra=runType.getMethod("from",Object.class).invoke(null,parse.invoke(null,Json.canonical(a)));a.put("runId",UUID.randomUUID().toString());Object rb=runType.getMethod("from",Object.class).invoke(null,parse.invoke(null,Json.canonical(a)));Object store=storeType.getConstructor(Path.class).newInstance(destination.resolve("causalqa-evidence"));Object bundle=storeType.getMethod("save",sub.getClass(),policy,runType,runType).invoke(store,sub,subPolicy,ra,rb);Object comparison=bundle.getClass().getMethod("comparison").invoke(bundle);retained.add(Json.obj("directory",output.relativize(destination).toString().replace('\\','/'),"networkAdmitted",false,"reason",reason));return comparison;
                }
                Object run(Object sub,Object subPolicy,Duration budget,Path destination)throws Exception{
                    Object source=Json.parse((String)canonical.invoke(null,sub.getClass().getMethod("source").invoke(sub)));var ids=Json.list(Json.at(source,"/steps")).stream().map(s->Json.str(Json.at(s,"/id"))).toList();var fullSteps=Json.list(Json.at(original,"/steps"));
                    if(ids.size()%2!=0||ids.isEmpty()||ids.size()>fullSteps.size())return blocked(sub,subPolicy,destination,"Reduction must retain whole logical operations");for(int i=0;i<ids.size();i++)if(!ids.get(i).equals(Json.at(fullSteps.get(i),"/id")))return blocked(sub,subPolicy,destination,"Only a legal logical prefix is admitted");
                    int operations=ids.size()/2;var model=new DomainModel(Json.read(suite.resolve("model.json")));var state=model.initial;for(Object step:Json.list(Json.at(logical,"/path")).subList(0,operations)){Object before=state;var next=model.successors(state).stream().filter(t->t.operation().equals(Json.at(step,"/operation"))&&t.outcome().equals(Json.at(step,"/outcome"))&&Json.equal(t.parameters(),Json.at(step,"/parameters"))).toList();if(next.size()!=1||!Json.equal(before,Json.at(step,"/before")))throw Json.bad("MODEL_ILLEGAL_REDUCTION","Retained model path is illegal");state=next.getFirst().after();}
                    var reduced=new TreeMap<>(Json.map(Json.copy(original)));reduced.put("steps",fullSteps.subList(0,ids.size()));Object reducedPolicy=Json.parse((String)canonical.invoke(null,subPolicy.getClass().getMethod("source").invoke(subPolicy)));Json.writeNew(destination.resolve("workflow.json"),reduced);Json.writeNew(destination.resolve("policy.json"),reducedPolicy);Json.writeNew(destination.resolve("model-path.json"),Json.list(Json.at(logical,"/path")).subList(0,operations));
                    long left=Math.min(end-System.nanoTime(),budget.toNanos());if(left<Duration.ofSeconds(5).toNanos())throw new IOException("Fresh reduction confirmation budget exhausted");
                    try(var env=environments.fresh(destination,Duration.ofNanos(left))){
                        left=Math.min(end-System.nanoTime(),budget.toNanos());if(left<=0)throw new IOException("Fresh environment startup consumed reduction budget");Object store=storeType.getConstructor(Path.class).newInstance(destination.resolve("causalqa-evidence"));Object bundle=workflow.getMethod("compare",storeType,Object.class,Object.class,Object.class,Object.class,Duration.class).invoke(null,store,parse.invoke(null,Json.canonical(reduced)),parse.invoke(null,Json.canonical(reducedPolicy)),parse.invoke(null,Json.canonical(env.baseline())),parse.invoke(null,Json.canonical(env.candidate())),Duration.ofNanos(Math.min(Duration.ofSeconds(90).toNanos(),left)));
                        String id=(String)bundle.getClass().getMethod("id").invoke(bundle);Object reloaded=storeType.getMethod("load",String.class).invoke(store,id),comparison=reloaded.getClass().getMethod("comparison").invoke(reloaded);Object result=Json.parse((String)canonical.invoke(null,comparison.getClass().getMethod("json").invoke(comparison)));Json.writeNew(destination.resolve("comparison-recomputed.json"),result);retained.add(Json.obj("directory",output.relativize(destination).toString().replace('\\','/'),"bundleId",id,"logicalOperations",operations,"comparison",result));return comparison;
                    }
                }
            }
            var runner=new Runner();Object trial=Proxy.newProxyInstance(loader,new Class<?>[]{trialType},(proxy,method,args)->{if(method.getName().equals("execute"))return runner.run(args[0],args[1],(Duration)args[2],output.resolve(String.format(Locale.ROOT,"attempt-%03d",trialCount[0]++)));if(method.getName().equals("toString"))return "FreshOwnedLabTrial";throw new UnsupportedOperationException(method.getName());});
            Object result;try{result=minimizer.getMethod("minimize",scenario.getClass(),policy,String.class,int.class,Duration.class,trialType).invoke(minimizer.getConstructor().newInstance(),scenario,fullPolicy,signature,12,Duration.ofMinutes(8),trial);}catch(InvocationTargetException ex){throw new IOException("Upstream minimization failed; retained trials remain available",ex.getCause());}
            Object details=Json.parse((String)canonical.invoke(null,result.getClass().getMethod("json").invoke(result)));Json.writeNew(output.resolve("upstream-minimization.json"),details);Object finalScenario=result.getClass().getMethod("scenario").invoke(result),finalPolicy=result.getClass().getMethod("policy").invoke(result);boolean confirmed=false;
            if(Boolean.TRUE.equals(Json.at(details,"/reproduced"))&&end-System.nanoTime()>Duration.ofSeconds(5).toNanos()){
                Object comparison=runner.run(finalScenario,finalPolicy,Duration.ofNanos(end-System.nanoTime()),output.resolve("fresh-replay"));Object data=Json.parse((String)canonical.invoke(null,comparison.getClass().getMethod("json").invoke(comparison)));confirmed="REGRESSION".equals(Json.at(data,"/status"))&&Boolean.TRUE.equals(Json.at(data,"/complete"))&&Json.list(Json.at(data,"/signatures")).contains(signature);
            }
            Object summary=Json.obj("schemaVersion",1,"originalCaseId",caseId,"modelDigest",Json.digest(Json.read(suite.resolve("model.json"))),"signature",signature,"status",confirmed?"CONFIRMED_REDUCTION":"UNCONFIRMED_REDUCTION","upstream",details,"trials",retained,"verifiedSignature",confirmed,"oneMinimal",confirmed&&Boolean.TRUE.equals(Json.at(details,"/oneMinimal")));Json.writeNew(output.resolve("reduction.json"),summary);EvidenceFiles.seal(output,"model-reduction-v1");return summary;
        }
    }
}
