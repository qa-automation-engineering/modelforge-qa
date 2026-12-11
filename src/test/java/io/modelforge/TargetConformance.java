package io.modelforge;

import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Real pinned target compilers; no environment or network is constructed by this check. */
public final class TargetConformance {
    private TargetConformance(){}
    public static void main(String[] args)throws Exception{
        Path root=Path.of(args[0]),jar=CausalBridge.pin(Path.of(args[1]),args[2]),output=Path.of(args[3]);Files.createDirectory(output);var results=new ArrayList<Object>();int count=0;
        try(var compiler=new CausalProbe.Session(jar)){for(String name:List.of("orders","orders-live","subscriptions-live","banking-live")){
            var model=new DomainModel(Json.read(root.resolve("models/"+name+".json")));var exporter=new CausalExporter(model,Json.read(root.resolve("models/"+name+".bindings.json")));
            var result=new Explorer(model,new AtomicBoolean()).generate(new Explorer.Options(Explorer.Strategy.BOUNDED_SYSTEMATIC,42,10000,1000,model.maxSteps,100000,Duration.ofMinutes(1),128L*1024*1024,Map.of(),List.of()));
            Path suite=output.resolve(name);SuiteFiles.write(suite,model,result.json(),result.checkpoint(),Json.read(root.resolve("models/"+name+".bindings.json")));Main.verify(suite);var checks=new ArrayList<Object>();
            String profile=name.equals("orders")?"fixture-v1":"workflow-v2";for(var test:result.cases()){
                Path paths=suite.resolve("cases/"+test.id());Object compiled=compiler.compile(paths.resolve("scenario.json"),paths.resolve("policy.json"),profile);checks.add(Json.obj("caseId",test.id(),"compiler",compiled));count++;
            }
            Json.writeNew(output.resolve(name+"-compilers.json"),checks);results.add(Json.obj("model",name,"modelDigest",model.digest,"bindingDigest",exporter.digest,"profile",profile,"cases",checks.size(),"exploration",result.status(),"stopReason",result.stopReason(),"liveExecution","NOT_RUN"));
        }
        }
        Object summary=Json.obj("schemaVersion",1,"causalqaJarSha256",args[2],"compiledCases",count,"models",results,"status","CONFORMANCE_PASSED","networkExecution","NOT_RUN");Json.writeNew(output.resolve("conformance.json"),summary);EvidenceFiles.seal(output,"compiler-conformance-v1");System.out.println(Json.canonical(summary));
    }
}
