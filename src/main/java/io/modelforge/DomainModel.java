package io.modelforge;

import java.math.BigDecimal;
import java.util.*;
import java.util.regex.*;

/** Finite reference model. Effects are evaluated against the old state and committed together. */
public final class DomainModel {
    public record Outcome(String id,Object guard,Map<String,Object> effects,Map<String,Object> result,List<String> events) {}
    public record Operation(String id,Map<String,Map<String,Object>> parameters,Object precondition,
                            List<Outcome> outcomes,List<String> reads,List<String> writes,String bindingId,Map<String,Object> idempotency) {
        public Operation {parameters=Collections.unmodifiableMap(new TreeMap<>(parameters));outcomes=List.copyOf(outcomes);reads=List.copyOf(reads);writes=List.copyOf(writes);idempotency=Json.map(Json.freeze(idempotency));}
    }
    public record Transition(String operation,String outcome,Map<String,Object> parameters,Map<String,Object> before,
                             Map<String,Object> after,List<String> events) {
        public Object json(){return Json.obj("operation",operation,"outcome",outcome,"parameters",parameters,"before",before,"after",after,"events",events);}
        public Transition {parameters=Json.map(Json.freeze(parameters));before=Json.map(Json.freeze(before));after=Json.map(Json.freeze(after));events=List.copyOf(events);}
        public String key(){return operation+"/"+outcome;}
    }
    public record Goal(String id,Object predicate) {}
    public record Property(String id,Object expression,String binding) {}
    public final Map<String,Object> source;
    public final String id,digest;
    public final int maxSteps,maxStates,historyDepth;
    public final Map<String,Object> initial;
    public final List<Operation> operations;
    public final List<Property> properties;
    public final List<Goal> goals;
    private final Map<String,Map<String,Object>> variables,entities;
    private final List<Object> constraints;
    private static final Pattern PLACEHOLDER=Pattern.compile("\\{([A-Za-z0-9_-]+)\\}");
    private static final Map<String,Integer> ARITY=Map.ofEntries(
        Map.entry("eq",2),Map.entry("ne",2),Map.entry("le",2),Map.entry("lt",2),Map.entry("ge",2),Map.entry("gt",2),
        Map.entry("add",2),Map.entry("sub",2),Map.entry("mul",2),Map.entry("and",2),Map.entry("or",2),Map.entry("not",1),
        Map.entry("implies",2),Map.entry("count",1),Map.entry("sum",1),Map.entry("unique",1),Map.entry("contains",2),Map.entry("before",3),Map.entry("in",2));
    private int expressionNodes;
    public DomainModel(Object value) {
        var diagnostics=SchemaCheck.model(value);
        if(!diagnostics.isEmpty()){
            var first=diagnostics.getFirst();String code=first.keyword().equals("additionalProperties")?"UNKNOWN_FIELD":"MODEL_SCHEMA";
            throw new ModelProblem(code,first.detail(),first.pointer(),diagnostics.stream().map(SchemaCheck.Error::json).toList());
        }
        source=Json.map(Json.freeze(Json.copy(value)));
        Json.keys(source,"schemaVersion","id","version","description","bounds","variables","entities","operations","constraints","invariants","goals","coverage");
        if(Json.integer(Json.need(source,"schemaVersion"))!=1)throw Json.bad("MODEL_VERSION","Unsupported model version");
        id=Json.identifier(Json.need(source,"id"));Json.str(Json.need(source,"version"));Json.str(Json.need(source,"description"));
        var bounds=Json.map(Json.need(source,"bounds"));Json.keys(bounds,"maxEntities","maxSteps","maxStates");
        maxSteps=bounded(Json.need(bounds,"maxSteps"),1,500,"maxSteps");maxStates=bounded(Json.need(bounds,"maxStates"),1,100000,"maxStates");
        int entityLimit=bounded(Json.need(bounds,"maxEntities"),0,100,"maxEntities");
        variables=definitions(Json.need(source,"variables"));if(variables.isEmpty()||variables.size()>100)throw Json.bad("MODEL_LIMIT","Expected 1..100 variables");
        if(variables.containsKey("entities"))throw Json.bad("RESERVED_NAME","entities is reserved");
        var state=new TreeMap<String,Object>();variables.forEach((name,def)->state.put(name,initialValue(def,name)));
        entities=new TreeMap<>();var allEntities=new TreeMap<String,Object>();int slots=0;
        for(var e:Json.map(Json.need(source,"entities")).entrySet()){
            Json.identifier(e.getKey());var definition=Json.map(e.getValue());Json.keys(definition,"maxInstances","fields");
            int n=bounded(Json.need(definition,"maxInstances"),1,100,"maxInstances");slots+=n;var fields=definitions(Json.need(definition,"fields"));
            if(fields.isEmpty())throw Json.bad("MODEL_ENTITY","Entity fields required");
            var ofType=new TreeMap<String,Object>();
            for(int i=0;i<n;i++){String slot=e.getKey()+"-"+i;var row=new TreeMap<String,Object>();fields.forEach((name,def)->row.put(name,initialValue(def,name)));row.put("$lifecycle","FREE");row.put("$handle",slot);ofType.put(slot,row);}
            allEntities.put(e.getKey(),ofType);entities.put(e.getKey(),definition);
        }
        if(slots>entityLimit)throw Json.bad("MODEL_LIMIT","Entity bounds exceed maxEntities");
        if(!allEntities.isEmpty())state.put("entities",allEntities);
        initial=Json.map(Json.freeze(state));
        constraints=List.copyOf(Json.list(Json.need(source,"constraints")));if(constraints.size()>1000)throw Json.bad("MODEL_LIMIT","Too many constraints");
        var opList=new ArrayList<Operation>();var ids=new HashSet<String>();
        for(Object raw:Json.list(Json.need(source,"operations"))){
            var m=Json.map(raw);Json.keys(m,"id","parameters","precondition","outcomes","reads","writes","bindingId","idempotency");
            String opId=Json.identifier(Json.need(m,"id"));if(!ids.add(opId))throw Json.bad("MODEL_DUPLICATE",opId);
            var parameters=definitions(Json.need(m,"parameters"));if(parameters.size()>8)throw Json.bad("MODEL_LIMIT","At most 8 parameters per operation");long combinations=1;
            for(var p:parameters.entrySet()){
                var def=p.getValue();Json.keys(def,"type","values","scale","entityType");
                String type=Json.str(Json.need(def,"type"));var values=Json.list(Json.need(def,"values"));
                if(values.isEmpty()||values.size()>1000||new HashSet<>(values.stream().map(Json::canonical).toList()).size()!=values.size())throw Json.bad("PARAMETER_DOMAIN",p.getKey());
                for(Object v:values){var member=new TreeMap<>(def);member.put("values",Collections.singletonList(v));validateValue(member,v,"parameter "+p.getKey());}
                if(type.equals("ENTITY_REF")){String entity=Json.identifier(Json.need(def,"entityType"));if(!entities.containsKey(entity))throw Json.bad("ENTITY_TYPE",entity);for(Object v:values)if(Json.at(state,"/entities/"+entity+"/"+Json.str(v))==Json.MISSING)throw Json.bad("ENTITY_SLOT",Json.str(v));}
                combinations=Math.multiplyExact(combinations,values.size());if(combinations>10000)throw Json.bad("MODEL_LIMIT","Parameter product exceeds 10000");
            }
            var outcomes=new ArrayList<Outcome>();var outcomeIds=new HashSet<String>();
            for(Object out:Json.list(Json.need(m,"outcomes"))){
                var o=Json.map(out);Json.keys(o,"id","guard","effects","result","events");String oid=Json.identifier(Json.need(o,"id"));if(!outcomeIds.add(oid))throw Json.bad("MODEL_DUPLICATE",opId+"/"+oid);
                var effects=Json.map(Json.need(o,"effects"));effects.keySet().forEach(Json::pointer);
                var result=Json.map(Json.need(o,"result"));result.keySet().forEach(Json::identifier);
                var events=strings(Json.need(o,"events"));events.forEach(Json::identifier);
                outcomes.add(new Outcome(oid,Json.need(o,"guard"),effects,result,events));
            }
            if(outcomes.isEmpty()||outcomes.size()>32)throw Json.bad("MODEL_LIMIT","Expected 1..32 outcomes");
            var reads=strings(Json.need(m,"reads"));var writes=strings(Json.need(m,"writes"));reads.forEach(Json::pointer);writes.forEach(Json::pointer);
            var idem=Json.map(Json.need(m,"idempotency"));Json.keys(idem,"mode","keyParameter");String mode=Json.str(Json.need(idem,"mode"));
            if(!Set.of("NONE","STATE","REQUEST_KEY").contains(mode))throw Json.bad("IDEMPOTENCY_MODE",mode);
            if(mode.equals("REQUEST_KEY")&&!parameters.containsKey(Json.str(Json.need(idem,"keyParameter"))))throw Json.bad("IDEMPOTENCY_KEY","Undeclared key parameter");
            opList.add(new Operation(opId,parameters,Json.need(m,"precondition"),List.copyOf(outcomes),reads,writes,Json.identifier(Json.need(m,"bindingId")),idem));
        }
        if(Json.canonical(initial).getBytes(java.nio.charset.StandardCharsets.UTF_8).length>16384)throw Json.bad("MODEL_STATE_LIMIT","Initial state exceeds 16 KiB bounded profile");
        if(opList.isEmpty()||opList.size()>100)throw Json.bad("MODEL_LIMIT","Expected 1..100 operations");
        operations=opList.stream().sorted(Comparator.comparing(Operation::id)).toList();
        var propertyList=new ArrayList<Property>();ids.clear();
        for(Object raw:Json.list(Json.need(source,"invariants"))){var p=Json.map(raw);Json.keys(p,"id","expression","oracleBindingId");String pid=Json.identifier(Json.need(p,"id"));if(!ids.add(pid))throw Json.bad("MODEL_DUPLICATE",pid);propertyList.add(new Property(pid,Json.need(p,"expression"),Json.identifier(Json.need(p,"oracleBindingId"))));}
        properties=List.copyOf(propertyList);
        if(properties.isEmpty()||properties.size()>1000)throw Json.bad("MODEL_ORACLE","Expected 1..1000 invariants");
        var goalList=new ArrayList<Goal>();ids.clear();
        for(Object raw:Json.list(Json.need(source,"goals"))){var g=Json.map(raw);Json.keys(g,"id","predicate");String gid=Json.identifier(Json.need(g,"id"));if(!ids.add(gid))throw Json.bad("MODEL_DUPLICATE",gid);goalList.add(new Goal(gid,Json.need(g,"predicate")));}
        goals=List.copyOf(goalList);
        var coverage=Json.map(Json.need(source,"coverage"));Json.keys(coverage,"metrics","historyDepth");historyDepth=bounded(Json.need(coverage,"historyDepth"),0,500,"historyDepth");
        for(String metric:strings(Json.need(coverage,"metrics")))if(!Set.of("STATES","TRANSITIONS","OUTCOMES","TRANSITION_PAIRS","PARAMETER_CLASSES","GOALS","ORACLES").contains(metric))throw Json.bad("COVERAGE_METRIC",metric);
        for(Object c:constraints)validateExpression(c,Set.of(),0);
        for(Property p:properties)validateExpression(p.expression(),Set.of(),0);
        for(Goal g:goals)validateExpression(g.predicate(),Set.of(),0);
        for(Operation o:operations){
            Set<String> names=o.parameters().keySet();validateExpression(o.precondition(),names,0);
            for(Outcome out:o.outcomes()){validateExpression(out.guard(),names,0);out.effects().values().forEach(e->validateExpression(e,names,0));out.result().values().forEach(e->validateExpression(e,names,0));}
        }
        new ModelTypes(source).check();
        validateState(initial);checkProperties(initial,"initial");
        // Typed paths are validated symbolically; never enumerate a parameter cross-product to compile.
        for(Operation o:operations)for(Outcome out:o.outcomes())for(String target:out.effects().keySet()){
            if(target.endsWith("/$handle"))throw Json.bad("EFFECT_TARGET","Entity handles are immutable");
            if(o.writes().stream().noneMatch(p->target.equals(p)||target.startsWith(p+"/")))throw Json.bad("WRITE_SET","Undeclared effect "+target);
        }
        digest=Json.digest(source);
    }
    public static int bounded(Object value,int min,int max,String field){long n=Json.integer(value);if(n<min||n>max)throw Json.bad("MODEL_LIMIT",field+" must be "+min+".."+max);return (int)n;}
    private static List<String> strings(Object value){var result=Json.list(value).stream().map(Json::str).toList();if(new HashSet<>(result).size()!=result.size())throw Json.bad("DUPLICATE_VALUE","Repeated string");return result;}
    private static Map<String,Map<String,Object>> definitions(Object value){var result=new TreeMap<String,Map<String,Object>>();Json.map(value).forEach((k,v)->{Json.identifier(k);result.put(k,Json.map(v));});return result;}
    private static Object initialValue(Map<String,Object> definition,String name){
        Json.keys(definition,"type","initial","min","max","scale","values","nullable","maxItems","items","fields","entityType","maxLength","alphabet");
        Object value=Json.need(definition,"initial");validateValue(definition,value,name);return Json.copy(value);
    }
    public static void validateValue(Map<String,Object> d,Object v,String path){
        if(v==null){if(Json.bool(d.getOrDefault("nullable",false)))return;throw Json.bad("VALUE_NULL",path);}
        String type=Json.str(Json.need(d,"type"));
        switch(type){
            case "BOOLEAN"->Json.bool(v);
            case "INTEGER","DECIMAL"->{BigDecimal n=Json.number(v);if(type.equals("INTEGER"))Json.integer(v);else{int scale=bounded(Json.need(d,"scale"),0,18,"scale");if(n.stripTrailingZeros().scale()>scale)throw Json.bad("VALUE_SCALE",path);}
                if(d.containsKey("min")&&n.compareTo(Json.number(d.get("min")))<0||d.containsKey("max")&&n.compareTo(Json.number(d.get("max")))>0)throw Json.bad("VALUE_RANGE",path);
                if(!d.containsKey("values")&&(!d.containsKey("min")||!d.containsKey("max")))throw Json.bad("FINITE_DOMAIN",path);}
            case "STRING","ENUM","ENTITY_REF"->{String s=Json.str(v);if(type.equals("ENUM")&&!d.containsKey("values"))throw Json.bad("FINITE_DOMAIN",path);
                if(type.equals("ENTITY_REF"))Json.identifier(s);
                if(d.containsKey("maxLength")&&s.codePointCount(0,s.length())>bounded(d.get("maxLength"),0,1024,"maxLength"))throw Json.bad("VALUE_LENGTH",path);
                if(d.containsKey("alphabet")&&s.codePoints().anyMatch(c->Json.str(d.get("alphabet")).indexOf(c)<0))throw Json.bad("VALUE_ALPHABET",path);
                if(type.equals("STRING")&&!d.containsKey("values")&&(!d.containsKey("maxLength")||!d.containsKey("alphabet")))throw Json.bad("FINITE_DOMAIN",path);}
            case "ARRAY"->{var values=Json.list(v);int max=bounded(Json.need(d,"maxItems"),0,1000,"maxItems");if(values.size()>max)throw Json.bad("VALUE_LENGTH",path);for(Object item:values)validateValue(Json.map(Json.need(d,"items")),item,path+"[]");}
            case "RECORD"->{var fields=Json.map(Json.need(d,"fields"));var object=Json.map(v);if(!object.keySet().equals(fields.keySet()))throw Json.bad("VALUE_FIELDS",path);fields.forEach((k,def)->validateValue(Json.map(def),object.get(k),path+"/"+k));}
            default->throw Json.bad("VALUE_TYPE",type);
        }
        if(d.containsKey("values")&&Json.list(d.get("values")).stream().noneMatch(x->Json.equal(x,v)))throw Json.bad("VALUE_DOMAIN",path);
    }
    private void validateState(Map<String,Object> state){
        variables.forEach((name,def)->validateValue(def,state.get(name),"/"+name));
        entities.forEach((name,def)->{
            Object slots=Json.need(Json.map(state.get("entities")),name);
            var fields=definitions(Json.need(def,"fields"));for(var e:Json.map(slots).entrySet()){
                var row=Json.map(e.getValue());if(!Set.of("FREE","LIVE","RETIRED").contains(Json.str(row.get("$lifecycle")))||!e.getKey().equals(row.get("$handle")))throw Json.bad("ENTITY_LIFECYCLE",e.getKey());
                fields.forEach((field,d)->validateValue(d,row.get(field),"/entities/"+name+"/"+e.getKey()+"/"+field));
            }
        });
        for(Object c:constraints)if(!Json.bool(evaluate(c,state,Map.of())))throw Json.bad("MODEL_CONTRADICTION","State violates a declared constraint");
    }
    private void checkProperties(Map<String,Object> state,String witness){for(Property p:properties)if(!Json.bool(evaluate(p.expression(),state,Map.of())))throw Json.bad("MODEL_INVARIANT",p.id()+" at "+witness);}
    private void validateExpression(Object expr,Set<String> parameters,int depth){
        if(depth>32||++expressionNodes>10000)throw Json.bad("EXPRESSION_LIMIT","Model expression budget exceeded");var m=Json.map(expr);
        if(m.keySet().equals(Set.of("literal")))return;
        if(m.keySet().equals(Set.of("var"))){Json.pointer(Json.str(m.get("var")));return;}
        if(m.keySet().equals(Set.of("param"))){if(!parameters.contains(Json.identifier(m.get("param"))))throw Json.bad("UNKNOWN_PARAMETER",Json.str(m.get("param")));return;}
        Json.keys(m,"op","args");String op=Json.str(Json.need(m,"op"));var args=Json.list(Json.need(m,"args"));if(!ARITY.containsKey(op)||args.size()!=ARITY.get(op))throw Json.bad("EXPRESSION_ARITY",op);for(Object arg:args)validateExpression(arg,parameters,depth+1);
    }
    private String resolvePath(String path,Map<String,Object> args,Operation operation){
        var matcher=PLACEHOLDER.matcher(path);var b=new StringBuilder();while(matcher.find()){
            String name=matcher.group(1);var definition=operation.parameters().get(name);
            if(definition==null||!"ENTITY_REF".equals(definition.get("type")))throw Json.bad("PATH_PARAMETER",name);
            String slot=Json.identifier(args.get(name));String entity=Json.str(definition.get("entityType"));if(!path.startsWith("/entities/"+entity+"/{"+name+"}/"))throw Json.bad("PATH_PARAMETER","Entity path type mismatch");matcher.appendReplacement(b,slot);
        }matcher.appendTail(b);return b.toString();
    }
    public Object evaluate(Object expr,Map<String,Object> state,Map<String,Object> args){return evaluate(expr,state,args,new int[]{0});}
    private Object evaluate(Object expr,Map<String,Object> state,Map<String,Object> args,int[] work){
        if(++work[0]>10000)throw Json.bad("EXPRESSION_LIMIT","Evaluation budget exceeded");var m=Json.map(expr);
        if(m.containsKey("literal"))return m.get("literal");
        if(m.containsKey("param")){String k=Json.str(m.get("param"));if(!args.containsKey(k))throw Json.bad("UNKNOWN_PARAMETER",k);return args.get(k);}
        if(m.containsKey("var")){
            String path=Json.str(m.get("var"));var matcher=PLACEHOLDER.matcher(path);var b=new StringBuilder();while(matcher.find()){String p=matcher.group(1);if(!args.containsKey(p))throw Json.bad("UNKNOWN_PARAMETER",p);matcher.appendReplacement(b,Json.identifier(args.get(p)));}matcher.appendTail(b);
            String resolved=b.toString();var tokens=Json.pointer(resolved);
            if(tokens.size()>=4&&tokens.getFirst().equals("entities")&&!tokens.get(3).startsWith("$")){
                String lifecycle="/entities/"+tokens.get(1)+"/"+tokens.get(2)+"/$lifecycle";
                if(!"LIVE".equals(Json.at(state,lifecycle)))throw Json.bad("ENTITY_ACCESS","Only LIVE entity fields can be read");
            }
            Object v=Json.at(state,resolved);if(v==Json.MISSING)throw Json.bad("UNKNOWN_VARIABLE",b.toString());return v;
        }
        String operator=Json.str(m.get("op"));var expressionArgs=Json.list(m.get("args"));
        if(Set.of("and","or","implies").contains(operator)){
            boolean left=Json.bool(evaluate(expressionArgs.getFirst(),state,args,work));
            if(operator.equals("and")&&!left)return false;if(operator.equals("or")&&left)return true;if(operator.equals("implies")&&!left)return true;
            return Json.bool(evaluate(expressionArgs.get(1),state,args,work));
        }
        var values=Json.list(m.get("args")).stream().map(x->evaluate(x,state,args,work)).toList();Object a=values.getFirst(),b=values.size()>1?values.get(1):null;
        return switch(operator){
            case "eq"->Json.equal(a,b);case "ne"->!Json.equal(a,b);
            case "le"->Json.number(a).compareTo(Json.number(b))<=0;case "lt"->Json.number(a).compareTo(Json.number(b))<0;case "ge"->Json.number(a).compareTo(Json.number(b))>=0;case "gt"->Json.number(a).compareTo(Json.number(b))>0;
            case "add"->Json.number(a).add(Json.number(b));case "sub"->Json.number(a).subtract(Json.number(b));case "mul"->Json.number(a).multiply(Json.number(b));
            case "and"->Json.bool(a)&&Json.bool(b);case "or"->Json.bool(a)||Json.bool(b);case "not"->!Json.bool(a);case "implies"->!Json.bool(a)||Json.bool(b);
            case "count"->BigDecimal.valueOf(Json.list(a).size());case "sum"->Json.list(a).stream().map(Json::number).reduce(BigDecimal.ZERO,BigDecimal::add);
            case "unique"->new HashSet<>(Json.list(a).stream().map(Json::canonical).toList()).size()==Json.list(a).size();
            case "contains"->Json.list(a).stream().anyMatch(x->Json.equal(x,b));case "in"->Json.list(b).stream().anyMatch(x->Json.equal(x,a));
            case "before"->{var l=Json.list(a);int x=index(l,b),y=index(l,values.get(2));yield x>=0&&y>=0&&x<y;}
            default->throw Json.bad("EXPRESSION_OPERATOR",operator);
        };
    }
    private static int index(List<Object> values,Object item){for(int i=0;i<values.size();i++)if(Json.equal(values.get(i),item))return i;return -1;}
    public List<Map<String,Object>> arguments(Operation operation){var out=new ArrayList<Map<String,Object>>();parameterProduct(new ArrayList<>(operation.parameters().keySet()),operation.parameters(),0,new TreeMap<>(),out);return out;}
    private static void parameterProduct(List<String> names,Map<String,Map<String,Object>> definitions,int at,Map<String,Object> chosen,List<Map<String,Object>> out){
        if(at==names.size()){out.add(new TreeMap<>(chosen));return;}String name=names.get(at);for(Object v:Json.list(definitions.get(name).get("values"))){chosen.put(name,v);parameterProduct(names,definitions,at+1,chosen,out);}chosen.remove(name);
    }
    public List<Transition> successors(Map<String,Object> state){
        var result=new ArrayList<Transition>();long retained=0;for(Operation o:operations)for(Map<String,Object> args:arguments(o)){
            if(!Json.bool(evaluate(o.precondition(),state,args)))continue;
            var enabled=o.outcomes().stream().filter(x->Json.bool(evaluate(x.guard(),state,args))).toList();
            if(enabled.size()!=1)throw Json.bad(enabled.isEmpty()?"MODEL_INCOMPLETE":"OUTCOME_OVERLAP",o.id()+" args="+Json.canonical(args)+" state="+Json.canonical(state));
            Outcome outcome=enabled.getFirst();var replacements=new TreeMap<String,Object>();
            for(var e:outcome.effects().entrySet()){
                String path=resolvePath(e.getKey(),args,o);if(replacements.containsKey(path))throw Json.bad("EFFECT_OVERLAP",path);replacements.put(path,evaluate(e.getValue(),state,args));
            }
            var targets=new ArrayList<>(replacements.keySet());for(String a:targets)for(String b:targets)if(!a.equals(b)&&a.startsWith(b+"/"))throw Json.bad("EFFECT_OVERLAP",a);
            var next=Json.map(Json.copy(state));replacements.forEach((path,value)->Json.replace(next,path,value));
            if(state.containsKey("entities"))for(var type:Json.map(state.get("entities")).entrySet())for(var slot:Json.map(type.getValue()).entrySet()){
                String path="/entities/"+type.getKey()+"/"+slot.getKey()+"/$lifecycle";String before=Json.str(Json.at(state,path)),after=Json.str(Json.at(next,path));
                if(before.equals("RETIRED")&&!after.equals("RETIRED")||before.equals("LIVE")&&after.equals("FREE"))throw Json.bad("ENTITY_LIFECYCLE",path);
                String prefix="/entities/"+type.getKey()+"/"+slot.getKey()+"/";
                boolean fieldsChanged=replacements.keySet().stream().anyMatch(p->p.startsWith(prefix)&&!p.equals(path));
                if(fieldsChanged&&!before.equals("LIVE")&&!after.equals("LIVE"))throw Json.bad("ENTITY_ACCESS","Only allocation or LIVE entities accept field changes");
            }
            validateState(next);checkProperties(next,o.id()+" "+Json.canonical(args));
            retained+=Json.canonical(next).length()*4L+1024;
            if(retained>32L*1024*1024||result.size()>=10000)throw Json.bad("SUCCESSOR_BUDGET","Enabled successor set exceeds bounded profile; narrow parameter domains");
            result.add(new Transition(o.id(),outcome.id(),args,state,next,outcome.events()));
        }return result;
    }
    public List<String> reachedGoals(Map<String,Object> state){return goals.stream().filter(g->Json.bool(evaluate(g.predicate(),state,Map.of()))).map(Goal::id).toList();}
}
