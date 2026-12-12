package io.modelforge;

import java.util.*;

/** Typed placeholder expansion. Generated documents contain no ModelForge placeholders or destinations. */
public final class CausalExporter {
    public record Export(Object scenario,Object policy,Object mapping,String scenarioDigest,String policyDigest) {}
    private final DomainModel model;
    private final Map<String,Object> binding;
    private final String profile;
    public final String digest;
    public CausalExporter(DomainModel model,Object value){
        this.model=model;binding=Json.map(Json.copy(value));
        var structural=SchemaCheck.binding(binding);if(!structural.isEmpty())throw Json.bad("BINDING_SCHEMA",Json.canonical(structural.stream().map(SchemaCheck.Error::json).toList()));
        Json.keys(binding,"schemaVersion","modelId","modelDigest","targetProfile","fixture","operations","oracles","requiredCapabilities");
        if(Json.integer(Json.need(binding,"schemaVersion"))!=1||!model.id.equals(binding.get("modelId"))||!model.digest.equals(binding.get("modelDigest")))throw Json.bad("BINDING_IDENTITY","Model ID/digest mismatch");
        profile=Json.str(Json.need(binding,"targetProfile"));if(!Set.of("fixture-v1","workflow-v2").contains(profile))throw Json.bad("BINDING_PROFILE",profile);
        if(profile.equals("fixture-v1")&&!Set.of("orders","subscriptions").contains(Json.str(Json.need(binding,"fixture"))))throw Json.bad("BINDING_FIXTURE","Unsupported owned fixture");
        var operations=Json.map(Json.need(binding,"operations"));var oracles=Json.map(Json.need(binding,"oracles"));
        var expectedOperations=new HashSet<String>();model.operations.forEach(o->expectedOperations.add(o.bindingId()));var expectedOracles=new HashSet<String>();model.properties.forEach(p->expectedOracles.add(p.binding()));if(!expectedOperations.equals(operations.keySet())||!expectedOracles.equals(oracles.keySet()))throw Json.bad("BINDING_IDS","Missing or extra operation/oracle bindings");
        for(var operation:model.operations){
            var spec=Json.map(Json.need(operations,operation.bindingId()));Json.keys(spec,"steps","captures","normalization");
            var steps=Json.list(Json.need(spec,"steps"));if(steps.isEmpty()||steps.size()>20)throw Json.bad("BINDING_LIMIT","Expected 1..20 template steps");
            var names=new HashSet<String>();for(Object raw:steps){var step=Json.map(raw);Json.keys(step,"key","template");String key=Json.identifier(Json.need(step,"key"));if(!names.add(key))throw Json.bad("BINDING_DUPLICATE",key);var template=Json.map(Json.need(step,"template"));if(template.containsKey("id")||template.containsKey("depends"))throw Json.bad("BINDING_STEP","Step ID and dependencies are compiler-owned");validateTemplate(template);}
            var captures=Json.map(Json.need(spec,"captures"));for(var capture:captures.entrySet()){Json.identifier(capture.getKey());var ref=Json.map(capture.getValue());Json.keys(ref,"step","field");if(!names.contains(Json.identifier(Json.need(ref,"step"))))throw Json.bad("BINDING_CAPTURE","Unknown local capture step");Json.identifier(Json.need(ref,"field"));}
            for(Object raw:Json.list(Json.need(spec,"normalization"))){var n=Json.map(raw);Json.keys(n,"step","suffix","rules");if(!names.contains(Json.str(Json.need(n,"step"))))throw Json.bad("BINDING_OBSERVATION","Unknown normalization step");Json.list(Json.need(n,"rules"));}
        }
        for(var property:model.properties){var p=Json.map(Json.need(oracles,property.binding()));Json.keys(p,"operationBindings","expression","requiredObservations");for(Object target:Json.list(Json.need(p,"operationBindings")))if(!operations.containsKey(Json.str(target)))throw Json.bad("BINDING_ORACLE","Unknown operation binding");validateTemplate(Json.need(p,"expression"));validateTemplate(Json.need(p,"requiredObservations"));}
        for(Object capability:Json.list(Json.need(binding,"requiredCapabilities")))Json.identifier(capability);
        digest=Json.digest(binding);
    }
    private static void validateTemplate(Object value){
        if(value instanceof Map<?,?>){var m=Json.map(value);if(m.containsKey("$mf")){
            String type=Json.str(m.get("$mf"));switch(type){
                case "param","capture"->{Json.keys(m,"$mf","name");Json.identifier(Json.need(m,"name"));}
                case "expected"->{Json.keys(m,"$mf","path");Json.pointer(Json.str(Json.need(m,"path")));}
                case "step"->{Json.keys(m,"$mf","key");Json.identifier(Json.need(m,"key"));}
                case "observation"->{Json.keys(m,"$mf","key","suffix");Json.identifier(Json.need(m,"key"));Json.identifier(Json.need(m,"suffix"));}
                default->throw Json.bad("BINDING_PLACEHOLDER",type);
            }return;
        }for(var e:m.entrySet()){if(Set.of("baseUri","headers","password","passwordEnv","descriptor","port","connections").contains(e.getKey()))throw Json.bad("BINDING_ENVIRONMENT","Environment setting forbidden in templates: "+e.getKey());validateTemplate(e.getValue());}}
        else if(value instanceof List<?> list)list.forEach(CausalExporter::validateTemplate);
    }
    public Export export(Explorer.Case test,long seed){
        if(test.path().isEmpty())throw Json.bad("EXPORT_EMPTY","Case requires operations");
        var steps=new ArrayList<Object>();var invariants=new ArrayList<Object>();var normalization=new TreeMap<String,Object>();var mapping=new ArrayList<Object>();
        var handles=new HashMap<String,Object>();String previous=null;int index=0;
        for(var transition:test.path()){
            var operation=model.operations.stream().filter(o->o.id().equals(transition.operation())).findFirst().orElseThrow();
            var spec=Json.map(Json.map(binding.get("operations")).get(operation.bindingId()));var local=new TreeMap<String,String>();String prefix=String.format(Locale.ROOT,"s%03d-",++index);
            for(Object raw:Json.list(spec.get("steps"))){var step=Json.map(raw);String key=Json.str(step.get("key"));local.put(key,prefix+key);}
            for(Object raw:Json.list(spec.get("steps"))){var step=Json.map(raw);String key=Json.str(step.get("key"));var expanded=Json.map(expand(step.get("template"),transition,handles,local));expanded.put("id",local.get(key));expanded.put("depends",previous==null?List.of():List.of(previous));
                expanded.putIfAbsent("required",false);steps.add(expanded);previous=local.get(key);
                for(var capture:Json.map(spec.get("captures")).entrySet()){var ref=Json.map(capture.getValue());if(key.equals(ref.get("step")))handles.put(capture.getKey(),Json.obj("ref",local.get(key)+"."+Json.str(ref.get("field"))));}
                mapping.add(Json.obj("modelOperation",operation.id(),"modelOutcome",transition.outcome(),"logicalIndex",index,"step",previous));
            }
            for(var e:Json.map(spec.get("captures")).entrySet()){var ref=Json.map(e.getValue());handles.put(e.getKey(),Json.obj("ref",local.get(Json.str(ref.get("step")))+"."+Json.str(ref.get("field"))));}
            for(Object raw:Json.list(spec.get("normalization"))){var n=Json.map(raw);String obs=observation(local,Json.str(n.get("step")),Json.str(n.get("suffix")));normalization.put(obs,expand(n.get("rules"),transition,handles,local));}
            for(var property:model.properties){var oracle=Json.map(Json.map(binding.get("oracles")).get(property.binding()));if(!Json.list(oracle.get("operationBindings")).contains(operation.bindingId()))continue;
                Object expression=expand(oracle.get("expression"),transition,handles,local);Object required=expand(oracle.get("requiredObservations"),transition,handles,local);
                invariants.add(Json.obj("id",property.id()+"-"+index,"expression",expression,"requiredObservations",required));
                mapping.add(Json.obj("semanticInvariantId",property.id(),"instanceInvariantId",property.id()+"-"+index,"logicalIndex",index));
            }
        }
        if(steps.size()>500)throw Json.bad("EXPORT_LIMIT","Expansion exceeds CausalQA's 500-step bound");
        if(invariants.isEmpty())throw Json.bad("EXPORT_ORACLE","No bound business oracle on this case");
        long derivedSeed=caseSeed(seed,test.id());
        Object scenario=profile.equals("fixture-v1")?Json.obj("schemaVersion",1,"name","mf-"+test.id().substring(0,20),"fixture",binding.get("fixture"),"seed",derivedSeed,"steps",steps):Json.obj("schemaVersion",2,"name","mf-"+test.id().substring(0,20),"seed",derivedSeed,"steps",steps);
        Object policy=Json.obj("schemaVersion",1,"normalization",normalization,"invariants",invariants);
        return new Export(scenario,policy,Json.obj("caseId",test.id(),"rootSeed",seed,"caseSeed",derivedSeed,"modelDigest",model.digest,"bindingDigest",digest,"targetProfile",profile,"trace",mapping),Json.digest(scenario),Json.digest(policy));
    }
    public static long caseSeed(long rootSeed,String caseId){return new java.math.BigInteger(Json.digest(Json.obj("rngVersion","mf-rng-v1","rootSeed",rootSeed,"caseId",caseId)).substring(0,16),16).and(java.math.BigInteger.valueOf(Long.MAX_VALUE)).longValueExact();}
    private String observation(Map<String,String> steps,String key,String suffix){
        if(!steps.containsKey(key))throw Json.bad("BINDING_OBSERVATION","Missing local step "+key);
        if(profile.equals("workflow-v2")&&!suffix.equals("recorded"))throw Json.bad("BINDING_OBSERVATION","Workflow-v2 observations require recorded suffix");
        if(profile.equals("fixture-v1")&&!Set.of("http","aggregate","resource","ledger","notification","events").contains(suffix))throw Json.bad("BINDING_OBSERVATION","Unsupported v1 suffix");
        return steps.get(key)+":"+suffix;
    }
    private Object expand(Object value,DomainModel.Transition t,Map<String,Object> handles,Map<String,String> local){
        if(value instanceof Map<?,?>){var m=Json.map(value);if(m.containsKey("$mf"))return switch(Json.str(m.get("$mf"))){
            case "param"->{String name=Json.str(Json.need(m,"name"));if(!t.parameters().containsKey(name))throw Json.bad("BINDING_PARAMETER",name);yield Json.copy(t.parameters().get(name));}
            case "capture"->{String name=Json.str(Json.need(m,"name"));if(!handles.containsKey(name))throw Json.bad("BINDING_CAPTURE",name);yield Json.copy(handles.get(name));}
            case "expected"->{String path=Json.str(Json.need(m,"path"));Object expected=Json.at(t.after(),path);if(expected==Json.MISSING)throw Json.bad("BINDING_EXPECTED",path);yield Json.copy(expected);}
            case "step"->{String key=Json.str(Json.need(m,"key"));if(!local.containsKey(key))throw Json.bad("BINDING_STEP",key);yield local.get(key);}
            case "observation"->observation(local,Json.str(Json.need(m,"key")),Json.str(Json.need(m,"suffix")));
            default->throw Json.bad("BINDING_PLACEHOLDER","Unknown placeholder");
        };var result=new TreeMap<String,Object>();m.forEach((k,v)->result.put(k,k.equals("path")&&v instanceof String text?expandPath(text,handles):expand(v,t,handles,local)));return result;}
        if(value instanceof List<?> l)return l.stream().map(v->expand(v,t,handles,local)).toList();
        return value;
    }
    private static String expandPath(String s,Map<String,Object> handles){
        if(!s.contains("{{"))return s;
        var pattern=java.util.regex.Pattern.compile("\\{\\{([A-Za-z0-9_-]+)\\}\\}");var matcher=pattern.matcher(s);var out=new StringBuilder();
        while(matcher.find()){Object ref=handles.get(matcher.group(1));if(ref==null)throw Json.bad("BINDING_CAPTURE",matcher.group(1));String id=Json.str(Json.map(ref).get("ref"));matcher.appendReplacement(out,java.util.regex.Matcher.quoteReplacement("{"+id+"}"));}matcher.appendTail(out);return out.toString();
    }
}
