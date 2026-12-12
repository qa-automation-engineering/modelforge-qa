package io.modelforge;

import java.util.*;

/** Explicit trusted execution configuration, never discovered inside an imported model. */
public final class CompatibilityLock {
    private CompatibilityLock(){}
    public static Object admit(Object raw,String jarHash,Map<String,Object> binding){
        Set<String> required=new TreeSet<>();Json.list(Json.need(binding,"requiredCapabilities")).forEach(c->required.add(Json.identifier(c)));
        String profile=Json.str(binding.get("targetProfile"));
        if(raw==null){if(!Set.of(profile).containsAll(required))throw Json.bad("UNSUPPORTED_CAPABILITY","Additional lab/native capabilities require an explicit compatibility lock");return Json.freeze(Json.obj("sourceRevisionVerified",false,"capabilities",required,"profile",profile,"causalqaJarSha256",jarHash));}
        var lock=Json.map(raw);Json.keys(lock,"schemaVersion","causalqaSourceCommit","causalqaJarSha256","adapterVersion","profiles","capabilities","limits","conformanceDigest","labSourceCommit","bindingDigests");
        if(Json.integer(Json.need(lock,"schemaVersion"))!=1||!jarHash.equals(lock.get("causalqaJarSha256"))||!"1.0.0".equals(lock.get("adapterVersion"))||!Json.str(Json.need(lock,"causalqaSourceCommit")).matches("[a-f0-9]{40}")||!Json.str(Json.need(lock,"conformanceDigest")).matches("[a-f0-9]{64}"))throw Json.bad("COMPATIBILITY_LOCK","Target/source/adapter identity differs");
        if(!"CONFORMANCE_PASSED".equals(Json.at(Json.need(lock,"profiles"),"/"+profile)))throw Json.bad("UNSUPPORTED_CAPABILITY","Target profile has no locked conformance result");
        Set<String> capabilities=new TreeSet<>();for(Object value:Json.list(Json.need(lock,"capabilities")))capabilities.add(Json.identifier(value));if(!capabilities.containsAll(required))throw Json.bad("UNSUPPORTED_CAPABILITY","Required capabilities absent from trusted lock");
        if(required.stream().anyMatch(c->!c.equals(profile))){if(!Json.str(Json.need(lock,"labSourceCommit")).matches("[a-f0-9]{40}")||!Json.list(Json.need(lock,"bindingDigests")).contains(Json.digest(binding)))throw Json.bad("COMPATIBILITY_LOCK","Explicit lab revision/binding registration required");}
        return Json.freeze(lock);
    }
}
