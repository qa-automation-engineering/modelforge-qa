package io.modelforge;

import java.io.IOException;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Derives coverage from target-recomputed evidence, never from a saved PASS flag or a hash alone. */
public final class CampaignVerifier {
    private CampaignVerifier(){}
    public static Object verify(Path campaign,Path executable,String expectedHash)throws IOException{
        return verify(campaign,executable,expectedHash,Duration.ofMinutes(10));
    }
    public static Object verify(Path campaign,Path executable,String expectedHash,Duration budget)throws IOException{
        if(budget.isNegative()||budget.isZero())throw new IOException("Campaign verification budget exhausted");
        try{return verified(campaign,executable,expectedHash,System.nanoTime()+budget.toNanos());}catch(IllegalArgumentException ex){throw new IOException("CAMPAIGN_EVIDENCE_INVALID: "+ex.getMessage(),ex);}
    }
    private static Object verified(Path campaign,Path executable,String expectedHash,long deadline)throws IOException{
        campaign=campaign.toAbsolutePath().normalize();String campaignDigest=EvidenceFiles.verify(campaign,"campaign-v2");Path jar=CausalBridge.pin(executable,expectedHash),suite=campaign.resolve("suite");Main.verify(suite);
        var generation=Json.map(Json.read(suite.resolve("generation.json")));var binding=Json.map(Json.read(suite.resolve("bindings.json")));var index=Json.map(Json.read(campaign.resolve("execution-index.json")));var lock=Json.map(Json.read(campaign.resolve("execution-lock.json")));
        Json.keys(index,"schemaVersion","kind","modelDigest","suiteManifestDigest","targetProfile","causalqaJarSha256","candidate","results","exit");
        if(Json.integer(Json.need(index,"schemaVersion"))!=2||!"MODEL_FORGE_CAMPAIGN".equals(index.get("kind"))||!expectedHash.equals(index.get("causalqaJarSha256"))||!expectedHash.equals(lock.get("causalqaJarSha256"))||!Objects.equals(index.get("modelDigest"),generation.get("modelDigest"))||!Json.digest(Json.read(suite.resolve("manifest.json"))).equals(index.get("suiteManifestDigest"))||!Objects.equals(index.get("targetProfile"),binding.get("targetProfile")))throw Json.bad("CAMPAIGN_IDENTITY","Campaign/suite/target identity differs");
        Object admitted=Json.read(campaign.resolve("compatibility-lock.json"));
        if(Json.map(admitted).containsKey("sourceRevisionVerified")){if(!Json.equal(admitted,CompatibilityLock.admit(null,expectedHash,binding)))throw Json.bad("COMPATIBILITY_LOCK","Development admission differs");}
        else CompatibilityLock.admit(admitted,expectedHash,binding);
        var tests=Json.list(generation.get("cases")).stream().map(Json::map).toList();var records=Json.list(Json.need(index,"results"));if(records.size()!=tests.size())throw Json.bad("CAMPAIGN_CASES","Every generated case requires an explicit execution record");
        var runs=new HashSet<String>();var bundles=new HashSet<String>();var summaries=new ArrayList<Object>();var transitions=new TreeSet<String>();var goals=new TreeSet<String>();var invariants=new TreeSet<String>();
        int executed=0,verified=0,exit=0;String profile=Json.str(binding.get("targetProfile"));
        for(int i=0;i<tests.size();i++){
            var test=tests.get(i);var record=Json.map(records.get(i));String caseId=Json.str(Json.need(test,"id")),execution=Json.str(Json.need(record,"execution"));if(!caseId.equals(record.get("caseId")))throw Json.bad("CAMPAIGN_CASES","Cases missing, reordered or substituted");
            if(!execution.equals("RECORDED")){
                if(!Set.of("INFRA_ERROR","NOT_SELECTED","CANCELLED","DEADLINE").contains(execution))throw Json.bad("CAMPAIGN_EXECUTION",execution);
                Json.keys(record,"caseId","execution","code","detail");exit=CausalBridge.combine(exit,execution.equals("INFRA_ERROR")?4:3);summaries.add(Json.obj("caseId",caseId,"execution",execution,"executed",false,"oracleVerified",false));continue;
            }
            Json.keys(record,"caseId","execution","bundleId","status","complete","releaseAllowed","signatures","gateExit");String bundle=Json.str(Json.need(record,"bundleId"));if(!bundle.matches("[a-f0-9-]{36}")||!bundles.add(bundle))throw Json.bad("CAMPAIGN_BUNDLE","Invalid or reused bundle");
            Path original=campaign.resolve(caseId+"/causalqa-evidence/"+bundle),paths=suite.resolve("cases/"+caseId);Object compiler=CausalProbe.compile(jar,paths.resolve("scenario.json"),paths.resolve("policy.json"),profile);
            if(!Json.equal(compiler,Json.read(campaign.resolve(caseId+"/compiler.json"))))throw Json.bad("CAMPAIGN_COMPILER","Stored compiler outcome differs");
            var comparison=Json.map(Json.read(original.resolve("comparison.json")));var a=Json.map(Json.read(original.resolve("baseline.json")));var b=Json.map(Json.read(original.resolve("candidate.json")));
            if(!Json.digest(Json.read(original.resolve("scenario.json"))).equals(Json.at(compiler,"/scenarioSourceDigest"))||!Json.digest(Json.read(original.resolve("policy.json"))).equals(Json.at(compiler,"/policySourceDigest")))throw Json.bad("CAMPAIGN_EXPORT","Target did not execute exactly the compiled scenario and policy");
            Object exported=Json.read(paths.resolve("scenario.json"));long seed=Json.integer(Json.at(exported,"/seed"));
            for(var side:List.of(a,b)){
                String run=Json.str(Json.need(side,"runId"));if(!run.matches("[a-f0-9-]{36}")||!runs.add(run)||!Objects.equals(side.get("scenarioDigest"),Json.at(compiler,"/scenarioDigest"))||Json.integer(Json.need(side,"seed"))!=seed)throw Json.bad("CAMPAIGN_PROVENANCE","Duplicate run, wrong scenario or seed");
            }
            if(!a.get("runId").equals(comparison.get("baselineRun"))||!b.get("runId").equals(comparison.get("candidateRun"))||!Objects.equals(comparison.get("policyDigest"),Json.at(compiler,"/policyDigest"))||!Objects.equals(comparison.get("scenarioDigest"),Json.at(compiler,"/scenarioDigest")))throw Json.bad("CAMPAIGN_PROVENANCE","Comparison/run identities differ");
            for(String field:List.of("status","complete","releaseAllowed","signatures"))if(!Json.equal(record.get(field),comparison.get(field)))throw Json.bad("CAMPAIGN_CLAIM","Stored "+field+" differs from target evidence");
            Path temporary=Files.createTempDirectory("modelforge-gate-");ChildProcess.Reply gate;
            try{
                EvidenceFiles.copyTree(original,temporary.resolve("store/"+bundle));long remaining=deadline-System.nanoTime();if(remaining<=0)throw new IOException("Campaign verification deadline reached");
                gate=ChildProcess.invoke(jar,List.of("gate","--id",bundle,"--store",temporary.resolve("store").toString()),temporary,"gate",Duration.ofNanos(Math.min(Duration.ofSeconds(30).toNanos(),remaining)),new AtomicBoolean());
            }finally{EvidenceFiles.deleteOwned(temporary);}
            var reply=Json.map(gate.document());if(!bundle.equals(reply.get("id"))||gate.exit()!=Json.integer(Json.need(record,"gateExit")))throw Json.bad("CAMPAIGN_GATE","Independent gate identity or exit differs");for(String field:List.of("status","complete","releaseAllowed","signatures"))if(!Json.equal(reply.get(field),comparison.get(field)))throw Json.bad("CAMPAIGN_GATE","Independent target analysis differs");
            boolean ranComplete=completeRun(a,exported)&&completeRun(b,exported);
            boolean complete=Boolean.TRUE.equals(comparison.get("complete"))&&ranComplete;
            Map<String,String> aChecks=checks(comparison.get("baselineChecks")),bChecks=checks(comparison.get("candidateChecks"));
            var mapping=Json.list(Json.at(Json.read(paths.resolve("mapping.json")),"/trace"));var expectedOracles=new HashSet<String>();var semanticByInstance=new HashMap<String,String>();
            for(Object item:mapping){var entry=Json.map(item);if(entry.containsKey("instanceInvariantId")){String instance=Json.str(entry.get("instanceInvariantId"));expectedOracles.add(instance);semanticByInstance.put(instance,Json.str(entry.get("semanticInvariantId")));}}
            if(!aChecks.keySet().equals(expectedOracles)||!bChecks.keySet().equals(expectedOracles))throw Json.bad("CAMPAIGN_ORACLES","Missing, extra or unbound oracle checks");
            boolean oracleVerified=complete&&!expectedOracles.isEmpty()&&expectedOracles.stream().allMatch(id->"PASS".equals(aChecks.get(id))&&Set.of("PASS","FAIL").contains(bChecks.get(id)));
            if(ranComplete)executed++;if(oracleVerified){verified++;for(String instance:expectedOracles)invariants.add(semanticByInstance.get(instance));for(Object step:Json.list(test.get("path"))){var t=Json.map(step);transitions.add(Json.str(t.get("operation"))+"/"+Json.str(t.get("outcome")));}Json.list(test.get("goals")).forEach(g->goals.add(Json.str(g)));}
            int code=gate.exit();if(!complete||!oracleVerified)code=CausalBridge.combine(code,3);exit=CausalBridge.combine(exit,code);
            summaries.add(Json.obj("caseId",caseId,"execution","RECORDED","bundleId",bundle,"baselineRun",a.get("runId"),"candidateRun",b.get("runId"),"status",comparison.get("status"),"complete",complete,"releaseAllowed",comparison.get("releaseAllowed"),"executed",ranComplete,"oracleVerified",oracleVerified,"signatures",comparison.get("signatures"),"evidence",caseId+"/causalqa-evidence/"+bundle+"/report.html"));
        }
        if(!"COMPLETE_WITHIN_BOUNDS".equals(generation.get("status")))exit=CausalBridge.combine(exit,3);
        if(exit!=Json.integer(Json.need(index,"exit")))throw Json.bad("CAMPAIGN_GATE","Recorded campaign exit differs from recomputed obligations");
        return Json.obj("schemaVersion",1,"campaignDigest",campaignDigest,"modelDigest",generation.get("modelDigest"),"targetProfile",profile,"kind",profile.equals("fixture-v1")?"OWNED_HTTP_FIXTURE_EXECUTION":"OWNED_WORKFLOW_EXECUTION","distributedInfrastructure","NOT_INFERRED_FROM_HTTP_RESULTS","exploration",generation.get("status"),"coverage",Json.obj("planned",Json.at(generation,"/coverage/planned"),"generatedCases",tests.size(),"exportedCases",Json.list(Json.read(suite.resolve("export-index.json"))).size(),"executedCases",executed,"oracleVerifiedCases",verified,"oracleVerifiedTransitions",transitions,"oracleVerifiedGoals",goals,"oracleVerifiedInvariants",invariants),"results",summaries,"releaseAllowed",exit==0,"exit",exit,"integrityNote","Hashes establish integrity; evidence origin remains a separate trust assumption");
    }
    private static boolean completeRun(Map<String,Object> run,Object scenario){
        if(!"COMPLETE".equals(run.get("outcome")))return false;
        var expected=new TreeSet<String>();for(Object step:Json.list(Json.at(scenario,"/steps")))expected.add(Json.str(Json.at(step,"/id")));
        var completed=Json.list(Json.need(run,"completed")).stream().map(Json::str).toList();if(completed.size()!=expected.size()||!expected.equals(new TreeSet<>(completed)))return false;
        var ids=new HashSet<String>();var observed=new HashSet<String>();for(Object value:Json.list(Json.need(run,"observations"))){var obs=Json.map(value);if(!Boolean.TRUE.equals(obs.get("complete"))||!ids.add(Json.str(Json.need(obs,"id"))))return false;observed.add(Json.str(Json.need(obs,"step")));}
        return observed.equals(expected);
    }
    private static Map<String,String> checks(Object value){var result=new TreeMap<String,String>();for(Object raw:Json.list(value)){var check=Json.map(raw);if(result.putIfAbsent(Json.str(Json.need(check,"id")),Json.str(Json.need(check,"verdict")))!=null)throw Json.bad("CAMPAIGN_ORACLES","Repeated oracle check");}return result;}
}
