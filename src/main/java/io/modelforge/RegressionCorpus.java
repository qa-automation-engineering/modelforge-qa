package io.modelforge;

import java.io.IOException;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Immutable verified regression entries. Reproduction executes the saved export, not a new random generation. */
public final class RegressionCorpus {
    private RegressionCorpus(){}
    public static void remember(Path campaign,Path jar,String hash,String caseId,String signature,Path destination)throws IOException{
        Object summary=CampaignVerifier.verify(campaign,jar,hash);var record=Json.list(Json.at(summary,"/results")).stream().filter(x->caseId.equals(Json.at(x,"/caseId"))).findFirst().orElseThrow(()->Json.bad("CORPUS_CASE","Unknown case"));
        if(!Boolean.TRUE.equals(Json.at(record,"/oracleVerified"))||!"REGRESSION".equals(Json.at(record,"/status"))||!Json.list(Json.at(record,"/signatures")).contains(signature))throw Json.bad("CORPUS_UNCONFIRMED","Only independently verified regressions may enter the corpus");
        Path dest=destination.toAbsolutePath().normalize();if(Files.exists(dest,LinkOption.NOFOLLOW_LINKS))throw Json.bad("OUTPUT_EXISTS","Choose a new corpus entry directory");Files.createDirectories(dest);EvidenceFiles.copyTree(campaign,dest.resolve("source"));
        Object model=Json.read(campaign.resolve("suite/model.json")),binding=Json.read(campaign.resolve("suite/bindings.json")),mapping=Json.read(campaign.resolve("suite/cases/"+caseId+"/mapping.json"));
        Json.writeNew(dest.resolve("entry.json"),Json.obj("schemaVersion",1,"kind","VERIFIED_REGRESSION","caseId",caseId,"signature",signature,"modelDigest",Json.digest(model),"bindingDigest",Json.digest(binding),"sourceCampaignDigest",Json.at(summary,"/campaignDigest"),"rootSeed",Json.at(mapping,"/rootSeed"),"caseSeed",Json.at(mapping,"/caseSeed"),"reduction","ORIGINAL_CONFIRMED_CASE","sourceDirectory","source"));EvidenceFiles.seal(dest,"regression-entry-v1");
    }
    public static int reproduce(Path entry,Path jar,String hash,Path baseline,Path candidate,Path output,Object trustedLock)throws IOException{
        Path root=entry.toAbsolutePath().normalize().getParent();if(!entry.getFileName().toString().equals("entry.json"))throw Json.bad("CORPUS_ENTRY","Expected entry.json");EvidenceFiles.verify(root,"regression-entry-v1");var data=Json.map(Json.read(entry));Json.keys(data,"schemaVersion","kind","caseId","signature","modelDigest","bindingDigest","sourceCampaignDigest","rootSeed","caseSeed","reduction","sourceDirectory");
        if(Json.integer(Json.need(data,"schemaVersion"))!=1||!"VERIFIED_REGRESSION".equals(data.get("kind"))||!"source".equals(data.get("sourceDirectory")))throw Json.bad("CORPUS_ENTRY","Unsupported corpus contract");
        Path source=root.resolve("source"),suite=source.resolve("suite");Object summary=CampaignVerifier.verify(source,jar,hash);if(!Objects.equals(Json.at(summary,"/campaignDigest"),data.get("sourceCampaignDigest"))||!Json.digest(Json.read(suite.resolve("model.json"))).equals(data.get("modelDigest"))||!Json.digest(Json.read(suite.resolve("bindings.json"))).equals(data.get("bindingDigest")))throw Json.bad("MODEL_INCOMPATIBLE","Saved model, binding or source evidence changed");
        String id=Json.str(Json.need(data,"caseId")),signature=Json.str(Json.need(data,"signature"));Object record=Json.list(Json.at(summary,"/results")).stream().filter(x->id.equals(Json.at(x,"/caseId"))).findFirst().orElseThrow(()->Json.bad("CORPUS_CASE","Source case missing"));
        if(!Boolean.TRUE.equals(Json.at(record,"/oracleVerified"))||!"REGRESSION".equals(Json.at(record,"/status"))||!Json.list(Json.at(record,"/signatures")).contains(signature))throw Json.bad("CORPUS_UNCONFIRMED","Source regression no longer verifies");
        String variant=Json.str(Json.at(Json.read(source.resolve("execution-index.json")),"/candidate"));CausalBridge.execute(suite,jar,hash,variant,id,output,baseline,candidate,Duration.ofMinutes(10),new AtomicBoolean(),trustedLock);
        Object fresh=CampaignVerifier.verify(output,jar,hash);Object result=Json.list(Json.at(fresh,"/results")).stream().filter(x->id.equals(Json.at(x,"/caseId"))).findFirst().orElseThrow();boolean confirmed=Boolean.TRUE.equals(Json.at(result,"/oracleVerified"))&&"REGRESSION".equals(Json.at(result,"/status"))&&Json.list(Json.at(result,"/signatures")).contains(signature);
        System.out.println(Json.canonical(Json.obj("kind","REGRESSION_REPRODUCTION","confirmed",confirmed,"signature",signature,"freshResult",result,"suiteExit",Json.at(fresh,"/exit"))));return confirmed?2:3;
    }
}
