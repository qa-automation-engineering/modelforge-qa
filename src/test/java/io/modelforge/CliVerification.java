package io.modelforge;

import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Serialized artifacts, not just in-memory interpreter results, are the acceptance boundary. */
public final class CliVerification {
    private static int checks;
    private static void check(boolean value,String name){if(!value)throw new AssertionError(name);checks++;}
    private static void reject(Path suite,String code)throws Exception{try{Main.verify(suite);throw new AssertionError("Accepted "+code);}catch(IllegalArgumentException ex){check(ex.getMessage().contains(code),ex.getMessage());}}
    private static void reseal(Path suite)throws Exception{Files.delete(suite.resolve("manifest.json"));Main.writeManifest(suite);}
    public static void main(String[] args)throws Exception{
        Path root=Path.of(args[0]),work=Files.createTempDirectory("modelforge-cli-check-");
        try{
            var model=new DomainModel(Json.read(root.resolve("models/orders.json")));Object binding=Json.read(root.resolve("models/orders.bindings.json"));
            var options=new Explorer.Options(Explorer.Strategy.BOUNDED_SYSTEMATIC,Long.MAX_VALUE,1000,100,8,10000,Duration.ofMinutes(1),16*1024*1024,Map.of(),List.of());var result=new Explorer(model,new AtomicBoolean()).generate(options);
            Path suite=work.resolve("suite");SuiteFiles.write(suite,model,result.json(),result.checkpoint(),binding);Main.verify(suite);checks++;
            var generation=Json.map(Json.read(suite.resolve("generation.json")));var resumed=new Explorer(model,new AtomicBoolean()).generate(options,Json.read(suite.resolve("checkpoint.json")));check(Json.canonical(generation).equals(Json.canonical(resumed.json())),"Serialized generation/checkpoint round-trip");
            Path reexport=work.resolve("reexport");SuiteFiles.write(reexport,model,generation,Json.read(suite.resolve("checkpoint.json")),binding);check(Json.equal(Json.read(suite.resolve("manifest.json")),Json.read(reexport.resolve("manifest.json"))),"Byte-identical immutable re-export");
            Path report=work.resolve("report.html");HtmlReport.write(suite,null,report);String html=Files.readString(report);check(html.contains("No application execution")&&html.contains("Oracle verified pairs"),"Offline report distinguishes actual execution");check(!html.contains("<script")&&!html.contains("https://"),"No active scripts or external report assets");check(HtmlReport.escape("<script>'\"&").equals("&lt;script&gt;&#39;&quot;&amp;"),"HTML escaping");
            String first=Json.str(Json.at(Json.list(Json.read(suite.resolve("export-index.json"))).getFirst(),"/caseId"));long seed=Json.integer(Json.at(Json.read(suite.resolve("cases/"+first+"/scenario.json")),"/seed"));check(seed>=0&&seed==CausalExporter.caseSeed(Long.MAX_VALUE,first),"Case sub-seed retains exact root int64");
            Path forged=work.resolve("forged-coverage");EvidenceFiles.copyTree(suite,forged);var g=Json.map(Json.read(forged.resolve("generation.json")));Json.map(Json.at(g,"/coverage/planned")).put("states",999);Files.delete(forged.resolve("generation.json"));Json.writeNew(forged.resolve("generation.json"),g);reseal(forged);reject(forged,"GENERATION_RECOMPUTE");
            Path index=work.resolve("forged-index");EvidenceFiles.copyTree(suite,index);var entries=Json.list(Json.read(index.resolve("export-index.json")));Json.map(entries.getFirst()).put("conformance","PASS");Files.delete(index.resolve("export-index.json"));Json.writeNew(index.resolve("export-index.json"),entries);reseal(index);reject(index,"BUNDLE_EXPORT_INDEX");
            Path extra=work.resolve("extra");EvidenceFiles.copyTree(suite,extra);Files.writeString(extra.resolve("extra.json"),"{}");reseal(extra);reject(extra,"BUNDLE_FILES");
            Path cp=work.resolve("forged-cp");EvidenceFiles.copyTree(suite,cp);var checkpoint=Json.map(Json.read(cp.resolve("checkpoint.json")));checkpoint.put("iterations",Json.integer(checkpoint.get("iterations"))+1);Files.delete(cp.resolve("checkpoint.json"));Json.writeNew(cp.resolve("checkpoint.json"),checkpoint);reseal(cp);reject(cp,"CHECKPOINT_MISMATCH");
            Path cancellation=work.resolve("cancelled");var cancelled=new Explorer(model,new AtomicBoolean(true)).generate(options);SuiteFiles.write(cancellation,model,cancelled.json(),cancelled.checkpoint(),binding);Main.verify(cancellation);check(Json.list(Json.read(cancellation.resolve("export-index.json"))).isEmpty(),"Cancelled suite verifies but has no execution coverage");
            check(Main.run(new String[]{"explain","--model",root.resolve("models/orders.json").toString(),"--goal","cancel-paid-order"})==0,"Explain returns a real model witness");
            System.out.println("CLI_ARTIFACT_VERIFIED checks="+checks);
        }finally{EvidenceFiles.deleteOwned(work);}
    }
}
