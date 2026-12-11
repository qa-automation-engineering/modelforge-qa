package io.modelforge;

import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

public final class AdversarialVerification {
    private static int checks;
    private static void check(boolean value,String name){if(!value)throw new AssertionError(name);checks++;}
    private static void reject(Runnable action,String code){try{action.run();throw new AssertionError("Accepted invalid "+code);}catch(IllegalArgumentException ex){check(ex.getMessage().contains(code),ex.getMessage());}}
    private static Object lit(Object v){return Json.obj("literal",v);}
    private static Object var(String path){return Json.obj("var",path);}
    private static Object op(String name,Object... args){return Json.obj("op",name,"args",List.of(args));}
    public static void main(String[] args)throws Exception {
        Path root=Path.of(args[0]);Object source=Json.read(root.resolve("models/orders.json"));DomainModel model=new DomainModel(source);
        var badEffect=Json.map(Json.copy(source));Json.map(Json.map(Json.list(Json.map(Json.list(badEffect.get("operations")).getFirst()).get("outcomes")).getFirst()).get("effects")).put("/units",lit("wrong"));reject(()->new DomainModel(badEffect),"EXPRESSION_TYPE");
        var badGoal=Json.map(Json.copy(source));badGoal.put("goals",List.of(Json.obj("id","invalid","predicate",var("/noSuchField"))));reject(()->new DomainModel(badGoal),"UNKNOWN_VARIABLE");
        var hidden=Json.map(Json.copy(source));Json.map(Json.list(hidden.get("operations")).getFirst()).put("precondition",op("and",lit(false),op("add",lit("bad"),lit(1))));reject(()->new DomainModel(hidden),"EXPRESSION_TYPE");
        var nullable=Json.map(Json.copy(source));var field=Json.map(Json.map(nullable.get("variables")).get("price"));field.put("nullable",true);field.put("initial",null);reject(()->new DomainModel(nullable),"EXPRESSION_TYPE");
        try{model.initial.put("state","bad");throw new AssertionError("Mutable state");}catch(UnsupportedOperationException expected){checks++;}
        var options=new Explorer.Options(Explorer.Strategy.BOUNDED_SYSTEMATIC,42,10000,100,8,1000,Duration.ofMinutes(1),16*1024*1024,Map.of(),List.of());
        var full=new Explorer(model,new AtomicBoolean()).generate(options);
        for(String name:List.of("visits","bytes","iterations")){var cp=Json.map(Json.copy(full.checkpoint()));cp.put(name,Json.integer(cp.get(name))+1);reject(()->new Explorer(model,new AtomicBoolean()).generate(options,cp),"CHECKPOINT_MISMATCH");}
        var cp=Json.map(Json.copy(full.checkpoint()));cp.put("states",List.of("invented state"));reject(()->new Explorer(model,new AtomicBoolean()).generate(options,cp),"CHECKPOINT_MISMATCH");
        var altered=Json.map(Json.copy(full.checkpoint()));Json.map(Json.list(altered.get("cases")).getFirst()).put("goals",List.of("invented"));reject(()->new Explorer(model,new AtomicBoolean()).generate(options,altered),"CHECKPOINT_MISMATCH");
        Object wire=Json.parse(Json.canonical(full.checkpoint()));var restored=new Explorer(model,new AtomicBoolean()).generate(options,wire);check(Json.canonical(restored.json()).equals(Json.canonical(full.json())),"Serialized checkpoint verification");
        Object bindings=Json.read(root.resolve("models/orders.bindings.json"));var exporter=new CausalExporter(model,bindings);
        var test=full.cases().stream().filter(c->c.path().size()==3).findFirst().orElseThrow();var export=exporter.export(test,42);
        check(Json.list(Json.at(export.scenario(),"/steps")).size()==6,"Business and observation expansion");
        check(Json.list(Json.at(export.policy(),"/invariants")).size()==3,"Independent observed refund assertions");
        check(!Json.canonical(export.scenario()).contains("$mf"),"No unresolved placeholders");
        var injected=Json.map(Json.copy(bindings));var create=Json.map(Json.map(injected.get("operations")).get("create"));var template=Json.map(Json.map(Json.list(create.get("steps")).getFirst()).get("template"));template.put("baseUri","https://outside.invalid");reject(()->new CausalExporter(model,injected),"BINDING_ENVIRONMENT");
        var unknownPlaceholder=Json.map(Json.copy(bindings));var t=Json.map(Json.map(Json.list(Json.map(Json.map(unknownPlaceholder.get("operations")).get("create")).get("steps")).getFirst()).get("template"));Json.map(t.get("args")).put("units",Json.obj("$mf","param","name","units","path","ignored"));reject(()->new CausalExporter(model,unknownPlaceholder),"UNKNOWN_FIELD");
        Object entitySource=entityModel();var entities=new DomainModel(entitySource);var reachable=new Explorer(entities,new AtomicBoolean()).generate(new Explorer.Options(Explorer.Strategy.BOUNDED_SYSTEMATIC,1,1000,1000,4,10000,Duration.ofMinutes(1),16*1024*1024,Map.of(),List.of()));
        check(reachable.status().equals("COMPLETE_WITHIN_BOUNDS"),"Two-entity lifecycle exploration completes");
        check(Json.integer(Json.at(reachable.coverage(),"/planned/states"))==9,"Independent 3x3 FREE/LIVE/RETIRED state catalog");
        for(var c:reachable.cases())for(var step:c.path())for(String slot:List.of("order-0","order-1")){
            String path="/entities/order/"+slot+"/$lifecycle";if("RETIRED".equals(Json.at(step.before(),path)))check("RETIRED".equals(Json.at(step.after(),path)),"Retired handle cannot be reused");
        }
        System.out.println("ADVERSARIAL_VERIFIED checks="+checks+" entityStates=9");
    }
    private static Object entityModel(){
        Object parameter=Json.obj("target",Json.obj("type","ENTITY_REF","entityType","order","values",List.of("order-0","order-1")));
        String life="/entities/order/{target}/$lifecycle";
        Object allocate=Json.obj("id","ALLOCATE","parameters",parameter,"precondition",op("eq",var(life),lit("FREE")),"outcomes",List.of(Json.obj("id","allocated","guard",lit(true),"effects",Json.obj(life,lit("LIVE"),"/active",op("add",var("/active"),lit(1))),"result",Map.of(),"events",List.of())),"reads",List.of(life,"/active"),"writes",List.of(life,"/active"),"bindingId","allocate","idempotency",Json.obj("mode","STATE"));
        Object retire=Json.obj("id","RETIRE","parameters",parameter,"precondition",op("eq",var(life),lit("LIVE")),"outcomes",List.of(Json.obj("id","retired","guard",lit(true),"effects",Json.obj(life,lit("RETIRED"),"/active",op("sub",var("/active"),lit(1))),"result",Map.of(),"events",List.of())),"reads",List.of(life,"/active"),"writes",List.of(life,"/active"),"bindingId","retire","idempotency",Json.obj("mode","STATE"));
        return Json.obj("schemaVersion",1,"id","entity-reference","version","1","description","Independent two-slot lifecycle catalog","bounds",Json.obj("maxEntities",2,"maxSteps",4,"maxStates",1000),"variables",Json.obj("active",Json.obj("type","INTEGER","min",0,"max",2,"initial",0)),"entities",Json.obj("order",Json.obj("maxInstances",2,"fields",Json.obj("amount",Json.obj("type","INTEGER","min",0,"max",100,"initial",0)))),"operations",List.of(allocate,retire),"constraints",List.of(op("le",var("/active"),lit(2))),"invariants",List.of(Json.obj("id","active-nonnegative","expression",op("ge",var("/active"),lit(0)),"oracleBindingId","active-count")),"goals",List.of(Json.obj("id","both-active","predicate",op("eq",var("/active"),lit(2)))),"coverage",Json.obj("metrics",List.of("STATES","TRANSITIONS","GOALS"),"historyDepth",2));
    }
}
