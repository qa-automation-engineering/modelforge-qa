package io.modelforge;

import java.time.Duration;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Bounded exploration; no generated path is credited as executed or oracle-verified coverage. */
public final class Explorer {
    public enum Strategy { BOUNDED_SYSTEMATIC, STATEFUL_RANDOM, BOUNDARIES, COVERAGE_GUIDED, RISK_WEIGHTED, REGRESSION_SEEDED }
    public record Options(Strategy strategy,long seed,int maxStates,int maxScenarios,int maxSteps,int maxTransitions,
                          Duration timeout,long maxOutputBytes,Map<String,Integer> weights,List<List<Map<String,Object>>> regressionSeeds) {
        public Options {
            Objects.requireNonNull(strategy);Objects.requireNonNull(timeout);weights=Map.copyOf(weights);regressionSeeds=List.copyOf(regressionSeeds);
            if(seed<0||maxStates<1||maxStates>100000||maxScenarios<1||maxScenarios>1000||maxSteps<1||maxSteps>500||maxTransitions<1||maxTransitions>1000000||timeout.isNegative()||timeout.isZero()||timeout.compareTo(Duration.ofMinutes(10))>0||maxOutputBytes<1024||maxOutputBytes>1024L*1024*1024)throw Json.bad("OPTIONS","Exploration limits invalid");
            if(regressionSeeds.size()>maxScenarios||regressionSeeds.stream().anyMatch(seedPath->seedPath.size()>maxSteps))throw Json.bad("CORPUS_LIMIT","Corpus exceeds configured case/depth budget");
            weights.forEach((id,w)->{Json.identifier(id);if(w<1||w>1000)throw Json.bad("OPTIONS","Risk weight must be 1..1000");});
        }
        public Object canonical(){return Json.obj("strategy",strategy.name(),"seed",seed,"maxStates",maxStates,"maxScenarios",maxScenarios,"maxSteps",maxSteps,"maxTransitions",maxTransitions,"maxOutputBytes",maxOutputBytes,"weights",weights,"regressionSeeds",regressionSeeds);}
    }
    public static Options optionsFrom(Object input,Duration timeout){
        var m=Json.map(input);Json.keys(m,"strategy","seed","maxStates","maxScenarios","maxSteps","maxTransitions","maxOutputBytes","weights","regressionSeeds");
        var weights=new TreeMap<String,Integer>();Json.map(Json.need(m,"weights")).forEach((k,v)->weights.put(k,DomainModel.bounded(v,1,1000,"weight")));
        var seeds=new ArrayList<List<Map<String,Object>>>();for(Object value:Json.list(Json.need(m,"regressionSeeds")))seeds.add(Json.list(value).stream().map(Json::map).toList());
        return new Options(Strategy.valueOf(Json.str(Json.need(m,"strategy"))),Json.integer(Json.need(m,"seed")),DomainModel.bounded(Json.need(m,"maxStates"),1,100000,"maxStates"),DomainModel.bounded(Json.need(m,"maxScenarios"),1,1000,"maxScenarios"),DomainModel.bounded(Json.need(m,"maxSteps"),1,500,"maxSteps"),DomainModel.bounded(Json.need(m,"maxTransitions"),1,1000000,"maxTransitions"),timeout,Json.integer(Json.need(m,"maxOutputBytes")),weights,seeds);
    }
    public record Case(String id,List<DomainModel.Transition> path,List<String> goals,String reason) {
        public Case {path=List.copyOf(path);goals=List.copyOf(goals);}
        public Object json(){return Json.obj("id",id,"path",path.stream().map(DomainModel.Transition::json).toList(),"goals",goals,"reason",reason);}
    }
    public record Result(String modelDigest,Options options,List<Case> cases,List<Object> quarantined,Object coverage,
                         String status,String stopReason,long transitions,Object checkpoint) {
        public Result {cases=List.copyOf(cases);quarantined=List.copyOf(quarantined);coverage=Json.freeze(coverage);}
        public Object json(){return Json.obj("schemaVersion",1,"generatorVersion","0.2.0","rngVersion","mf-rng-v1","modelDigest",modelDigest,"options",options.canonical(),"cases",cases.stream().map(Case::json).toList(),"quarantined",quarantined,"coverage",coverage,"status",status,"stopReason",stopReason,"transitions",transitions);}
    }
    private record Node(Map<String,Object> state,List<DomainModel.Transition> path,long encodedBytes) {
        Node(Map<String,Object> state,List<DomainModel.Transition> path){this(state,path,Json.canonical(Json.obj("path",path.stream().map(DomainModel.Transition::json).toList())).getBytes(java.nio.charset.StandardCharsets.UTF_8).length);}
    }
    private final DomainModel model;
    private final AtomicBoolean cancelled;
    public Explorer(DomainModel model,AtomicBoolean cancelled){this.model=model;this.cancelled=cancelled;}
    public Result generate(Options options){return generate(options,null);}
    public Result generate(Options o,Object resume){
        long deadline=System.nanoTime()+o.timeout().toNanos();
        if(resume!=null)verifyCheckpoint(o,resume,deadline);
        return generateInternal(o,resume,Long.MAX_VALUE,deadline);
    }
    public Result verifyCheckpoint(Options o,Object resume,long deadline){
        String encoded=Json.canonical(resume);if(encoded.getBytes(java.nio.charset.StandardCharsets.UTF_8).length>Json.MAX_BYTES)throw Json.bad("CHECKPOINT_LIMIT","Checkpoint exceeds file budget");
        var cp=Json.map(resume);long ticks=Json.integer(Json.need(cp,"iterations"));if(ticks<0||ticks>2000000)throw Json.bad("CHECKPOINT_LIMIT","Invalid replay work budget");
        Result replay=new Explorer(model,new AtomicBoolean()).generateInternal(o,null,ticks,deadline);
        if(!Json.canonical(replay.checkpoint()).equals(encoded))throw Json.bad("CHECKPOINT_MISMATCH","Saved state/counters/frontier do not match deterministic replay");
        return replay;
    }
    private Result generateInternal(Options o,Object resume,long pauseAfter,long deadline){
        long optionsBytes=Json.canonical(o.canonical()).getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
        if(optionsBytes>1024*1024)throw Json.bad("OPTIONS_LIMIT","Canonical options/corpus exceed 1 MiB retention profile");
        for(String id:o.weights().keySet())if(model.operations.stream().noneMatch(op->op.id().equals(id)))throw Json.bad("OPTIONS","Unknown risk operation "+id);
        if(o.strategy()!=Strategy.REGRESSION_SEEDED&&!o.regressionSeeds().isEmpty())throw Json.bad("OPTIONS","Regression seeds require their explicit strategy");
        var rng=new StableRandom(o.seed());var pending=new ArrayDeque<Node>();var seen=new TreeSet<String>();var states=new TreeSet<String>();
        var transitions=new TreeSet<String>();var goals=new TreeSet<String>();var pairs=new TreeSet<String>();var parameters=new TreeSet<String>();
        var cases=new ArrayList<Case>();var caseIds=new HashSet<String>();var quarantine=new ArrayList<Object>();long visits=0,bytes=0,iterations=0;
        pending.add(new Node(model.initial,List.of()));seen.add(nodeKey(model.initial,List.of()));states.add(Json.canonical(model.initial));goals.addAll(model.reachedGoals(model.initial));
        if(o.strategy()==Strategy.REGRESSION_SEEDED){
            int index=0;
            for(var seed:o.regressionSeeds()){
                try{
                    var node=replaySeed(seed);if(node.path().size()>Math.min(o.maxSteps(),model.maxSteps))throw Json.bad("CORPUS_LIMIT","Seed exceeds depth");
                    if(node.path().isEmpty())throw Json.bad("CORPUS_EMPTY","Empty regression seed");
                    Case c=new Case(caseId(node.path()),node.path(),model.reachedGoals(node.state()),"REGRESSION_SEED");
                    if(caseIds.contains(c.id()))throw Json.bad("CORPUS_DUPLICATE","Duplicate regression seed");
                    long size=Json.canonical(c.json()).getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
                    if(bytes+size>Math.min(o.maxOutputBytes(),2L*1024*1024))throw Json.bad("CORPUS_LIMIT","Regression seeds exceed output retention budget");
                    pending.addFirst(node);cases.add(c);caseIds.add(c.id());bytes+=size;
                    var prefix=new ArrayList<DomainModel.Transition>();for(var t:node.path()){
                        if(!prefix.isEmpty())pairs.add(prefix.getLast().key()+"->"+t.key());prefix.add(t);seen.add(nodeKey(t.after(),prefix));states.add(Json.canonical(t.after()));transitions.add(t.key());parameters.add(t.operation()+"|"+Json.canonical(t.parameters()));goals.addAll(model.reachedGoals(t.after()));
                    }
                }catch(IllegalArgumentException ex){quarantine.add(Json.obj("index",index,"status","MODEL_INCOMPATIBLE","reason",ex.getMessage()));}index++;
            }
        }
        if(resume!=null){
            var cp=Json.map(resume);Json.keys(cp,"schemaVersion","modelDigest","optionsDigest","rngState","frontier","cases","quarantine","seen","states","transitions","goals","pairs","parameters","visits","bytes","iterations");
            if(Json.integer(Json.need(cp,"schemaVersion"))!=1||!model.digest.equals(cp.get("modelDigest"))||!Json.digest(o.canonical()).equals(cp.get("optionsDigest")))throw Json.bad("CHECKPOINT_MISMATCH","Model or logical options changed");
            pending.clear();for(Object value:Json.list(Json.need(cp,"frontier"))){Node n=decodeNode(value);pending.add(n);}
            seen=stringSet(cp.get("seen"));states=stringSet(cp.get("states"));transitions=stringSet(cp.get("transitions"));goals=stringSet(cp.get("goals"));pairs=stringSet(cp.get("pairs"));parameters=stringSet(cp.get("parameters"));
            cases.clear();for(Object value:Json.list(cp.get("cases"))){var c=Json.map(value);Node node=decodeNode(Json.obj("path",c.get("path")));String id=caseId(node.path());if(!id.equals(c.get("id")))throw Json.bad("CHECKPOINT_MISMATCH","Case identity changed");Case restored=new Case(id,node.path(),Json.list(c.get("goals")).stream().map(Json::str).toList(),Json.str(c.get("reason")));cases.add(restored);caseIds.add(id);}
            quarantine=new ArrayList<>(Json.list(cp.get("quarantine")));rng.restore(Json.integer(cp.get("rngState")));visits=Json.integer(cp.get("visits"));bytes=Json.integer(cp.get("bytes"));iterations=Json.integer(cp.get("iterations"));
        }
        final long end=deadline;String reason="EXHAUSTED_WITHIN_BOUNDS";boolean stopped=false;
        while(!pending.isEmpty()){
            if(iterations>=pauseAfter){reason="CHECKPOINT_STOP";stopped=true;break;}
            if(cancelled.get()||Thread.currentThread().isInterrupted()){reason="CANCELLED";stopped=true;break;}
            if(System.nanoTime()>=end){reason="TIME_BUDGET";stopped=true;break;}
            if(cases.size()>=o.maxScenarios()){reason="SCENARIO_BUDGET";stopped=true;break;}
            if(visits>=o.maxTransitions()){reason="TRANSITION_BUDGET";stopped=true;break;}
            if(iterations++>=2000000){reason="WORK_BUDGET";stopped=true;break;}
            Node node=pending.peek();if(node.path().size()>=Math.min(o.maxSteps(),model.maxSteps)){pending.remove();if(o.strategy()==Strategy.STATEFUL_RANDOM||o.strategy()==Strategy.RISK_WEIGHTED)pending.add(new Node(model.initial,List.of()));continue;}
            long rngBefore=rng.state();
            List<DomainModel.Transition> next=model.successors(node.state());
            if(o.strategy()==Strategy.BOUNDARIES)next=boundaries(next);
            if(o.strategy()==Strategy.STATEFUL_RANDOM||o.strategy()==Strategy.RISK_WEIGHTED){
                if(next.isEmpty()){pending.remove();if(node.path().isEmpty()){reason="NO_ENABLED_INITIAL_OPERATION";break;}pending.add(new Node(model.initial,List.of()));continue;}
                int selected;
                if(o.strategy()==Strategy.RISK_WEIGHTED){int sum=0;for(var t:next)sum+=o.weights().getOrDefault(t.operation(),1);int draw=rng.nextInt(sum);selected=0;for(;selected<next.size()-1;selected++){draw-=o.weights().getOrDefault(next.get(selected).operation(),1);if(draw<0)break;}}
                else selected=rng.nextInt(next.size());next=List.of(next.get(selected));
            }else if(o.strategy()==Strategy.COVERAGE_GUIDED){
                Set<String> covered=transitions;Set<String> reached=goals;Set<String> coveredPairs=pairs;
                next=next.stream().sorted(Comparator.<DomainModel.Transition>comparingInt(t->(covered.contains(t.key())?0:10)+(int)model.reachedGoals(t.after()).stream().filter(g->!reached.contains(g)).count()*20+(!node.path().isEmpty()&&!coveredPairs.contains(node.path().getLast().key()+"->"+t.key())?5:0)).reversed().thenComparing(t->Json.canonical(t.parameters()))).toList();
            }
            // All children of a frontier node are committed atomically. Budget stops leave the node untouched.
            var candidates=new ArrayList<Case>();var children=new ArrayList<Node>();long neededBytes=0;
            for(var t:next){var path=new ArrayList<>(node.path());path.add(t);var c=new Case(caseId(path),path,model.reachedGoals(t.after()),selectionReason(o.strategy(),t));if(!caseIds.contains(c.id())){candidates.add(c);neededBytes+=Json.canonical(c.json()).getBytes(java.nio.charset.StandardCharsets.UTF_8).length;}String key=nodeKey(t.after(),path);if(!seen.contains(key))children.add(new Node(t.after(),List.copyOf(path)));}
            if(cases.size()+candidates.size()>o.maxScenarios()){reason="SCENARIO_BUDGET";rng.restore(rngBefore);stopped=true;break;}
            if(seen.size()+children.size()>Math.min(o.maxStates(),model.maxStates)){reason="STATE_BUDGET";rng.restore(rngBefore);stopped=true;break;}
            if(visits+next.size()>o.maxTransitions()){reason="TRANSITION_BUDGET";rng.restore(rngBefore);stopped=true;break;}
            if(bytes+neededBytes>Math.min(o.maxOutputBytes(),2L*1024*1024)){reason="OUTPUT_BUDGET";rng.restore(rngBefore);stopped=true;break;}
            long keys=seen.stream().mapToLong(String::length).sum()+states.stream().mapToLong(String::length).sum();
            if((bytes+neededBytes)*16+keys*4>128L*1024*1024){reason="MEMORY_BUDGET";rng.restore(rngBefore);stopped=true;break;}
            long frontierBytes=pending.stream().mapToLong(Node::encodedBytes).sum()-node.encodedBytes()+children.stream().mapToLong(Node::encodedBytes).sum();
            long newKeys=children.stream().mapToLong(child->nodeKey(child.state(),child.path()).length()+Json.canonical(child.state()).length()).sum();
            // JSON files have an explicit 4 MiB limit. Account for escaped key strings and both retained paths.
            if(bytes+neededBytes+frontierBytes+6*(keys+newKeys)+optionsBytes+65536>Json.MAX_BYTES){reason="OUTPUT_BUDGET";rng.restore(rngBefore);stopped=true;break;}
            pending.remove();visits+=next.size();bytes+=neededBytes;
            for(Case c:candidates){cases.add(c);caseIds.add(c.id());}
            for(var t:next){states.add(Json.canonical(t.after()));transitions.add(t.key());parameters.add(t.operation()+"|"+Json.canonical(t.parameters()));goals.addAll(model.reachedGoals(t.after()));if(!node.path().isEmpty())pairs.add(node.path().getLast().key()+"->"+t.key());}
            for(Node child:children)seen.add(nodeKey(child.state(),child.path()));
            if(o.strategy()==Strategy.COVERAGE_GUIDED||o.strategy()==Strategy.REGRESSION_SEEDED){for(Node child:children.reversed())pending.addFirst(child);}else pending.addAll(children);
            if((o.strategy()==Strategy.STATEFUL_RANDOM||o.strategy()==Strategy.RISK_WEIGHTED)&&pending.isEmpty())pending.add(new Node(model.initial,List.of()));
        }
        boolean systematic=Set.of(Strategy.BOUNDED_SYSTEMATIC,Strategy.COVERAGE_GUIDED).contains(o.strategy());
        boolean complete=!stopped&&systematic;
        String status=reason.equals("CANCELLED")?"CANCELLED":complete?"COMPLETE_WITHIN_BOUNDS":"PARTIAL";
        Object coverage=Json.obj("planned",Json.obj("states",states.size(),"augmentedStates",seen.size(),"transitions",transitions,"transitionPairs",pairs,"parameterClasses",parameters,"goals",goals,"denominatorKnown",complete,"bounds",Json.obj("maxSteps",Math.min(o.maxSteps(),model.maxSteps),"historyDepth",model.historyDepth)),"exported",0,"executed",0,"oracleVerified",0);
        Object cp=Json.obj("schemaVersion",1,"modelDigest",model.digest,"optionsDigest",Json.digest(o.canonical()),"rngState",rng.state(),"frontier",pending.stream().map(n->Json.obj("path",n.path().stream().map(DomainModel.Transition::json).toList())).toList(),"cases",cases.stream().map(Case::json).toList(),"quarantine",quarantine,"seen",seen,"states",states,"transitions",transitions,"goals",goals,"pairs",pairs,"parameters",parameters,"visits",visits,"bytes",bytes,"iterations",iterations);
        return new Result(model.digest,o,cases,quarantine,coverage,status,reason,visits,Json.freeze(cp));
    }
    private static String selectionReason(Strategy strategy,DomainModel.Transition t){return strategy.name()+": "+t.key();}
    private String caseId(List<DomainModel.Transition> path){return Json.digest(Json.obj("modelDigest",model.digest,"path",path.stream().map(t->Json.obj("operation",t.operation(),"outcome",t.outcome(),"parameters",t.parameters())).toList()));}
    private String nodeKey(Map<String,Object> state,List<DomainModel.Transition> path){int start=Math.max(0,path.size()-model.historyDepth);return Json.canonical(Json.obj("state",state,"history",path.subList(start,path.size()).stream().map(t->Json.obj("operation",t.operation(),"outcome",t.outcome(),"parameters",t.parameters())).toList()));}
    private Node replaySeed(List<Map<String,Object>> steps){
        Map<String,Object> state=model.initial;var path=new ArrayList<DomainModel.Transition>();
        for(var step:steps){Json.keys(step,"operation","outcome","parameters");var enabled=model.successors(state).stream().filter(t->t.operation().equals(step.get("operation"))&&t.outcome().equals(step.get("outcome"))&&Json.equal(t.parameters(),step.get("parameters"))).toList();if(enabled.size()!=1)throw Json.bad("CORPUS_INCOMPATIBLE","Seed transition unavailable");var t=enabled.getFirst();path.add(t);state=t.after();}
        return new Node(state,List.copyOf(path));
    }
    private Node decodeNode(Object input){var m=Json.map(input);var steps=new ArrayList<Map<String,Object>>();for(Object raw:Json.list(Json.need(m,"path"))){var t=Json.map(raw);steps.add(Json.obj("operation",t.get("operation"),"outcome",t.get("outcome"),"parameters",t.get("parameters")));}return replaySeed(steps);}
    private static TreeSet<String> stringSet(Object v){if(!(v instanceof Collection<?> values))throw Json.bad("CHECKPOINT_TYPE","Expected string collection");return new TreeSet<>(values.stream().map(Json::str).toList());}
    private List<DomainModel.Transition> boundaries(List<DomainModel.Transition> values){
        return values.stream().filter(t->{var op=model.operations.stream().filter(o->o.id().equals(t.operation())).findFirst().orElseThrow();for(var p:op.parameters().entrySet()){
            var domain=Json.list(p.getValue().get("values"));if(domain.size()<=4)continue;var sorted=domain.stream().sorted((a,b)->a instanceof Number&&b instanceof Number?Json.number(a).compareTo(Json.number(b)):Json.canonical(a).compareTo(Json.canonical(b))).toList();Object v=t.parameters().get(p.getKey());if(!List.of(sorted.get(0),sorted.get(1),sorted.get(sorted.size()-2),sorted.getLast()).stream().anyMatch(x->Json.equal(x,v)))return false;
        }return true;}).toList();
    }
}
