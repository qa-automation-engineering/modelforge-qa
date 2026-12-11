package io.modelforge;

import java.time.Duration;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Recomputes discovery state, coverage and case metadata; recomputed hashes alone are insufficient. */
public final class GenerationVerifier {
    private GenerationVerifier(){}
    public static void verify(DomainModel model,Object generation,Object checkpoint){
        var g=Json.map(generation);Json.keys(g,"schemaVersion","generatorVersion","rngVersion","modelDigest","options","cases","quarantined","coverage","status","stopReason","transitions");
        if(Json.integer(Json.need(g,"schemaVersion"))!=1||!"0.2.0".equals(g.get("generatorVersion"))||!"mf-rng-v1".equals(g.get("rngVersion"))||!model.digest.equals(g.get("modelDigest")))throw Json.bad("GENERATION_IDENTITY","Unsupported or inconsistent generator/model identity");
        var options=Explorer.optionsFrom(Json.need(g,"options"),Duration.ofMinutes(1));
        var replay=new Explorer(model,new AtomicBoolean()).verifyCheckpoint(options,checkpoint,System.nanoTime()+Duration.ofMinutes(1).toNanos());
        Object expected=replay.json();
        for(String field:List.of("modelDigest","options","cases","quarantined","coverage","transitions"))if(!Json.equal(g.get(field),Json.at(expected,"/"+field)))throw Json.bad("GENERATION_RECOMPUTE","Recorded "+field+" differs from deterministic exploration");
        String status=Json.str(Json.need(g,"status")),reason=Json.str(Json.need(g,"stopReason"));
        if(status.equals("COMPLETE_WITHIN_BOUNDS")){
            if(!replay.status().equals(status)||!reason.equals("EXHAUSTED_WITHIN_BOUNDS"))throw Json.bad("GENERATION_COMPLETENESS","Frontier or strategy cannot establish complete exploration");
        }else if(status.equals("CANCELLED")){
            if(!reason.equals("CANCELLED"))throw Json.bad("GENERATION_STATUS","Invalid cancellation status");
        }else if(status.equals("PARTIAL")){
            if(!Set.of("TIME_BUDGET","SCENARIO_BUDGET","STATE_BUDGET","TRANSITION_BUDGET","OUTPUT_BUDGET","MEMORY_BUDGET","WORK_BUDGET","NO_ENABLED_INITIAL_OPERATION","EXHAUSTED_WITHIN_BOUNDS").contains(reason))throw Json.bad("GENERATION_STATUS","Unknown partial stop reason");
        }else throw Json.bad("GENERATION_STATUS",status);
    }
}
