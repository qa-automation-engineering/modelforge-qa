package io.modelforge;

import java.time.Duration;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Distinguishes strategy semantics with a separately specified finite branching model. */
public final class StrategyVerification {
    private static int checks;
    private static void check(boolean value,String name){if(!value)throw new AssertionError(name);checks++;}
    private static Object lit(Object value){return Json.obj("literal",value);}
    private static Object op(String name,Object... values){return Json.obj("op",name,"args",List.of(values));}
    private static Explorer.Options options(Explorer.Strategy strategy,long seed,int limit,Map<String,Integer> weights,List<List<Map<String,Object>>> corpus){return new Explorer.Options(strategy,seed,10000,1000,3,limit,Duration.ofMinutes(1),16*1024*1024,weights,corpus);}
    public static void main(String[] args){
        var model=new DomainModel(model());var breadth=new Explorer(model,new AtomicBoolean()).generate(options(Explorer.Strategy.BOUNDED_SYSTEMATIC,42,10000,Map.of(),List.of()));
        var boundary=new Explorer(model,new AtomicBoolean()).generate(options(Explorer.Strategy.BOUNDARIES,42,10000,Map.of(),List.of()));
        Set<Long> boundaryValues=new TreeSet<>();boundary.cases().stream().flatMap(c->c.path().stream()).filter(t->t.operation().equals("A")).forEach(t->boundaryValues.add(Json.integer(t.parameters().get("value"))));check(boundaryValues.equals(Set.of(0L,1L,8L,9L)),"Boundary strategy chooses min/min+1/max-1/max from declared classes");
        Set<Long> allValues=new TreeSet<>();breadth.cases().stream().flatMap(c->c.path().stream()).filter(t->t.operation().equals("A")).forEach(t->allValues.add(Json.integer(t.parameters().get("value"))));check(allValues.size()==10,"Systematic retains all finite parameter classes");
        var guided=new Explorer(model,new AtomicBoolean()).generate(options(Explorer.Strategy.COVERAGE_GUIDED,42,10000,Map.of(),List.of()));
        check(breadth.cases().get(11).path().getFirst().operation().equals("A"),"Systematic keeps breadth-first frontier order");check(guided.cases().get(11).path().getFirst().operation().equals("B"),"Coverage feedback prioritizes the unreached risk goal");
        check(!Json.canonical(breadth.json()).equals(Json.canonical(guided.json())),"Guided strategy is not a relabelled systematic run");
        int riskFirst=0,randomFirst=0;for(long seed=0;seed<20;seed++){
            var risk=new Explorer(model,new AtomicBoolean()).generate(options(Explorer.Strategy.RISK_WEIGHTED,seed,50,Map.of("B",1000),List.of()));var random=new Explorer(model,new AtomicBoolean()).generate(options(Explorer.Strategy.STATEFUL_RANDOM,seed,50,Map.of(),List.of()));
            if(risk.cases().getFirst().path().getFirst().operation().equals("B"))riskFirst++;if(random.cases().getFirst().path().getFirst().operation().equals("B"))randomFirst++;
            check(Json.canonical(random.json()).equals(Json.canonical(new Explorer(model,new AtomicBoolean()).generate(options(Explorer.Strategy.STATEFUL_RANDOM,seed,50,Map.of(),List.of())).json())),"Stateful random repeat seed "+seed);
        }
        check(riskFirst>=18&&randomFirst<=5,"Published weights change the measured selection distribution");
        var legal=List.of(Json.obj("operation","B","outcome","ok","parameters",Map.of()));var illegal=List.of(Json.obj("operation","ABSENT","outcome","ok","parameters",Map.of()));
        var corpus=new Explorer(model,new AtomicBoolean()).generate(options(Explorer.Strategy.REGRESSION_SEEDED,42,10000,Map.of(),List.of(legal,illegal,legal)));
        check(corpus.cases().getFirst().reason().equals("REGRESSION_SEED")&&corpus.cases().getFirst().path().getFirst().operation().equals("B"),"Verified regression seed executes first");check(corpus.quarantined().size()==2,"Stale and duplicate seeds explicitly quarantined");
        check(corpus.cases().stream().anyMatch(c->c.path().size()>1&&c.path().getFirst().operation().equals("B")),"Seed expanded by legal model successors");
        System.out.println("STRATEGY_SEMANTICS_VERIFIED checks="+checks+" seeds=20 riskFirstB="+riskFirst+" randomFirstB="+randomFirst);
    }
    private static Object operation(String id,Map<String,Object> parameters){return Json.obj("id",id,"parameters",parameters,"precondition",op("lt",Json.obj("var","/depth"),lit(3)),"outcomes",List.of(Json.obj("id","ok","guard",lit(true),"effects",Json.obj("/depth",op("add",Json.obj("var","/depth"),lit(1)),"/risk",lit(id.equals("B"))),"result",Map.of(),"events",List.of())),"reads",List.of("/depth"),"writes",List.of("/depth","/risk"),"bindingId",id,"idempotency",Json.obj("mode","NONE"));}
    private static Object model(){return Json.obj("schemaVersion",1,"id","strategy-catalog","version","1","description","Finite independent strategy witness","bounds",Json.obj("maxEntities",0,"maxSteps",3,"maxStates",10000),"variables",Json.obj("depth",Json.obj("type","INTEGER","min",0,"max",3,"initial",0),"risk",Json.obj("type","BOOLEAN","initial",false)),"entities",Map.of(),"operations",List.of(operation("A",Json.obj("value",Json.obj("type","INTEGER","values",java.util.stream.IntStream.range(0,10).boxed().toList()))),operation("B",Map.of())),"constraints",List.of(lit(true)),"invariants",List.of(Json.obj("id","depth-bounded","expression",op("le",Json.obj("var","/depth"),lit(3)),"oracleBindingId","depth")),"goals",List.of(Json.obj("id","risk-goal","predicate",Json.obj("var","/risk"))),"coverage",Json.obj("metrics",List.of("STATES","TRANSITIONS","PARAMETER_CLASSES","GOALS"),"historyDepth",1));}
}
