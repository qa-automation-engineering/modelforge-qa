package io.modelforge;

import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Independent expected-state catalog and negative controls; no production evaluator builds the oracle. */
public final class ModelVerification {
    private static int checks;
    private static void check(boolean value,String name){if(!value)throw new AssertionError(name);checks++;}
    private static void reject(Runnable action,String code){try{action.run();throw new AssertionError("Accepted invalid input: "+code);}catch(IllegalArgumentException ex){check(ex.getMessage().contains(code),"Wrong error for "+code+": "+ex.getMessage());}}
    private static Explorer.Options options(Explorer.Strategy strategy,Duration time){return new Explorer.Options(strategy,42,10000,100,8,1000,time,16*1024*1024,Map.of(),List.of());}
    public static void main(String[] args)throws Exception {
        Path root=Path.of(args.length==0?".":args[0]);Object source=Json.read(root.resolve("models/orders.json"));DomainModel model=new DomainModel(source);
        reject(()->Json.parse("{\"x\":1,\"x\":2}"),"DUPLICATE_KEY");reject(()->Json.parse("01"),"JSON_SYNTAX");reject(()->Json.parse("[1,]"),"JSON_SYNTAX");reject(()->Json.parse("\"\\ud800\""),"UNICODE");reject(()->Json.parse("1e9999"),"NUMBER_LIMIT");
        check(Json.canonical(Json.parse("9007199254740993")).equals("9007199254740993"),"Exact int64 above JS range");
        check(Json.equal(Json.parse("1.00"),Json.parse("1")),"Exact decimal equality");
        check(Json.at(Json.parse("{\"x\":null}"),"/x")==null&&Json.at(Json.parse("{}"),"/x")==Json.MISSING,"Missing vs null");
        check(Json.canonical(Json.parse("{\"b\":2,\"a\":1.0}")).equals("{\"a\":1,\"b\":2}"),"Canonical keys and numbers");
        StableRandom random=new StableRandom(0);check(Long.toUnsignedString(random.nextLong(),16).equals("e220a8397b1dcdaf"),"SplitMix64 vector 1");check(Long.toUnsignedString(random.nextLong(),16).equals("6e789e6aa1b965f4"),"SplitMix64 vector 2");
        var result=new Explorer(model,new AtomicBoolean()).generate(options(Explorer.Strategy.BOUNDED_SYSTEMATIC,Duration.ofMinutes(1)));
        check(result.status().equals("COMPLETE_WITHIN_BOUNDS"),"Small model exhaustive completion");check(result.cases().size()==18,"Independent reference: exactly eighteen histories");check(result.transitions()==18,"Reference edge count");
        // Independent manually enumerated states: NEW plus CREATED, ACTIVE, CANCELLED for 3 quantities x 2 prices.
        var expectedStates=new TreeSet<String>();expectedStates.add(Json.canonical(Json.obj("state","NEW","units",0,"price",0,"captured",0,"refunded",0)));
        for(int units:List.of(1,2,3))for(int price:List.of(1,100))for(String stage:List.of("CREATED","ACTIVE","CANCELLED")){
            long amount=stage.equals("CREATED")?0:(long)units*price;expectedStates.add(Json.canonical(Json.obj("state",stage,"units",units,"price",price,"captured",amount,"refunded",stage.equals("CANCELLED")?amount:0)));
        }
        var actualStates=new TreeSet<String>();actualStates.add(Json.canonical(model.initial));result.cases().forEach(c->actualStates.add(Json.canonical(c.path().getLast().after())));
        check(actualStates.equals(expectedStates),"Independent complete state oracle");
        check(Json.integer(Json.at(result.coverage(),"/executed"))==0&&Json.integer(Json.at(result.coverage(),"/oracleVerified"))==0,"Generation does not credit execution");
        var repeated=new Explorer(new DomainModel(Json.parse(Json.canonical(source))),new AtomicBoolean()).generate(options(Explorer.Strategy.BOUNDED_SYSTEMATIC,Duration.ofMinutes(1)));
        check(Json.canonical(result.json()).equals(Json.canonical(repeated.json())),"Byte-identical repeat");
        var token=new AtomicBoolean(true);var cancelled=new Explorer(model,token).generate(options(Explorer.Strategy.BOUNDED_SYSTEMATIC,Duration.ofMinutes(1)));check(cancelled.status().equals("CANCELLED"),"Cancellation is not completion");
        var resumed=new Explorer(model,new AtomicBoolean()).generate(options(Explorer.Strategy.BOUNDED_SYSTEMATIC,Duration.ofMinutes(1)),cancelled.checkpoint());check(Json.canonical(result.json()).equals(Json.canonical(resumed.json())),"Checkpoint resume matches continuous run");
        var timed=new Explorer(model,new AtomicBoolean()).generate(options(Explorer.Strategy.BOUNDED_SYSTEMATIC,Duration.ofNanos(1)));check(timed.stopReason().equals("TIME_BUDGET"),"Wall-clock guard");
        var timedResume=new Explorer(model,new AtomicBoolean()).generate(options(Explorer.Strategy.BOUNDED_SYSTEMATIC,Duration.ofMinutes(1)),timed.checkpoint());check(Json.canonical(result.json()).equals(Json.canonical(timedResume.json())),"Timeout resume matches continuous run");
        for(var strategy:List.of(Explorer.Strategy.STATEFUL_RANDOM,Explorer.Strategy.BOUNDARIES,Explorer.Strategy.COVERAGE_GUIDED,Explorer.Strategy.RISK_WEIGHTED)){
            var generated=new Explorer(model,new AtomicBoolean()).generate(options(strategy,Duration.ofMinutes(1)));check(!generated.cases().isEmpty(),strategy+" real paths");
            check(generated.cases().stream().allMatch(c->!c.path().isEmpty()&&c.path().size()<=8),strategy+" depth bound");
            if(strategy!=Explorer.Strategy.COVERAGE_GUIDED)check(!Json.bool(Json.at(generated.coverage(),"/planned/denominatorKnown")),strategy+" unknown full denominator");
        }
        var bad=Json.map(Json.copy(source));bad.put("unrecognized",true);reject(()->new DomainModel(bad),"UNKNOWN_FIELD");
        var overlap=Json.map(Json.copy(source));var operation=Json.map(Json.list(overlap.get("operations")).getFirst());var outcomes=new ArrayList<>(Json.list(operation.get("outcomes")));var duplicate=Json.map(Json.copy(outcomes.getFirst()));duplicate.put("id","overlap");outcomes.add(duplicate);operation.put("outcomes",outcomes);
        reject(()->new DomainModel(overlap).successors(model.initial),"OUTCOME_OVERLAP");
        var contradictory=Json.map(Json.copy(source));contradictory.put("constraints",List.of(Json.obj("literal",false)));reject(()->new DomainModel(contradictory),"MODEL_CONTRADICTION");
        var unknown=Json.map(Json.copy(source));Json.map(Json.list(unknown.get("operations")).getFirst()).put("precondition",Json.obj("var","/absent"));reject(()->new DomainModel(unknown),"UNKNOWN_VARIABLE");
        var atomic=Json.map(Json.copy(source));var effects=Json.map(Json.map(Json.list(Json.map(Json.list(atomic.get("operations")).getFirst()).get("outcomes")).getFirst()).get("effects"));effects.put("/units",Json.obj("literal",999));DomainModel invalidEffects=new DomainModel(atomic);String before=Json.canonical(invalidEffects.initial);reject(()->invalidEffects.successors(invalidEffects.initial),"VALUE_RANGE");check(before.equals(Json.canonical(invalidEffects.initial)),"Failed effects leave initial state unchanged");
        System.out.println("MODEL_REFERENCE_VERIFIED checks="+checks+" states="+actualStates.size()+" histories="+result.cases().size());
    }
}
