package io.modelforge;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;

/** Atomic, immutable generation suites. */
final class SuiteFiles {
    private SuiteFiles(){}
    static Explorer.Case decode(Object raw){
        var test=Json.map(raw);var path=new ArrayList<DomainModel.Transition>();for(Object step:Json.list(test.get("path"))){var t=Json.map(step);path.add(new DomainModel.Transition(Json.str(t.get("operation")),Json.str(t.get("outcome")),Json.map(t.get("parameters")),Json.map(t.get("before")),Json.map(t.get("after")),Json.list(t.get("events")).stream().map(Json::str).toList()));}
        return new Explorer.Case(Json.str(test.get("id")),path,Json.list(test.get("goals")).stream().map(Json::str).toList(),Json.str(test.get("reason")));
    }
    static void write(Path destination,DomainModel model,Object generation,Object checkpoint,Object binding)throws IOException{
        Path output=destination.toAbsolutePath().normalize();if(Files.exists(output,LinkOption.NOFOLLOW_LINKS))throw Json.bad("OUTPUT_EXISTS","Choose a new output directory");Files.createDirectories(output.getParent());Path staging=Files.createTempDirectory(output.getParent(),".modelforge-staging-");boolean saved=false;
        try{
            Json.writeNew(staging.resolve("model.json"),model.source);Json.writeNew(staging.resolve("generation.json"),generation);Json.writeNew(staging.resolve("checkpoint.json"),checkpoint);
            var exports=new ArrayList<Object>();if(binding!=null){var exporter=new CausalExporter(model,binding);Json.writeNew(staging.resolve("bindings.json"),binding);
                for(Object raw:Json.list(Json.at(generation,"/cases"))){var test=decode(raw);var exported=exporter.export(test,Json.integer(Json.at(generation,"/options/seed")));Path dest=staging.resolve("cases/"+test.id());
                    Json.writeNew(dest.resolve("scenario.json"),exported.scenario());Json.writeNew(dest.resolve("policy.json"),exported.policy());Json.writeNew(dest.resolve("mapping.json"),exported.mapping());exports.add(index(test.id(),exported));
                }}Json.writeNew(staging.resolve("export-index.json"),exports);Main.writeManifest(staging);
            try{Files.move(staging,output,StandardCopyOption.ATOMIC_MOVE);}catch(AtomicMoveNotSupportedException ex){Files.move(staging,output);}saved=true;
        }finally{if(!saved)EvidenceFiles.deleteOwned(staging);}
    }
    static Object index(String id,CausalExporter.Export exported){return Json.obj("caseId",id,"scenarioDigest",exported.scenarioDigest(),"policyDigest",exported.policyDigest(),"conformance","NOT_RUN","execution","NOT_RUN");}
}
