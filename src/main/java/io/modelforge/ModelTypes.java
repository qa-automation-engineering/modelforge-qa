package io.modelforge;

import java.util.*;

/** Compile-time operand/path checking, independent of initial value and guard truth. */
final class ModelTypes {
    enum Kind { NUMBER, STRING, BOOLEAN, ARRAY, OBJECT, NULL }
    private record Type(Kind kind,Type item,boolean nullable) {}
    private static Type scalar(Kind kind){return new Type(kind,null,false);}
    private final Map<String,Object> source;
    private final Map<Map<String,Object>,Type> typeCache=new IdentityHashMap<>();
    private String context="";
    ModelTypes(Map<String,Object> source){this.source=source;}
    void check(){
        try{
            for(var entry:Json.map(source.get("variables")).entrySet()){context="/variables/"+escape(entry.getKey());definition(Json.map(entry.getValue()),0);}
            for(var entity:Json.map(source.get("entities")).entrySet())for(var field:Json.map(Json.map(entity.getValue()).get("fields")).entrySet()){context="/entities/"+escape(entity.getKey())+"/fields/"+escape(field.getKey());definition(Json.map(field.getValue()),0);}
            var constraints=Json.list(source.get("constraints"));for(int i=0;i<constraints.size();i++){context="/constraints/"+i;expect(infer(constraints.get(i),Map.of()),Kind.BOOLEAN,"constraint");}
            var invariants=Json.list(source.get("invariants"));for(int i=0;i<invariants.size();i++){context="/invariants/"+i+"/expression";expect(infer(Json.map(invariants.get(i)).get("expression"),Map.of()),Kind.BOOLEAN,"invariant");}
            var goals=Json.list(source.get("goals"));for(int i=0;i<goals.size();i++){context="/goals/"+i+"/predicate";expect(infer(Json.map(goals.get(i)).get("predicate"),Map.of()),Kind.BOOLEAN,"goal");}
            var operations=Json.list(source.get("operations"));for(int i=0;i<operations.size();i++){
                var operation=Json.map(operations.get(i));var parameters=Json.map(operation.get("parameters"));String base="/operations/"+i;
                context=base+"/precondition";expect(infer(operation.get("precondition"),parameters),Kind.BOOLEAN,"precondition");
                for(String access:List.of("reads","writes")){var paths=Json.list(operation.get(access));for(int j=0;j<paths.size();j++){context=base+"/"+access+"/"+j;path(Json.str(paths.get(j)),parameters);}}
                var outcomes=Json.list(operation.get("outcomes"));for(int j=0;j<outcomes.size();j++){
                    var outcome=Json.map(outcomes.get(j));String where=base+"/outcomes/"+j;
                    context=where+"/guard";expect(infer(outcome.get("guard"),parameters),Kind.BOOLEAN,"outcome guard");
                    for(var effect:Json.map(outcome.get("effects")).entrySet()){context=where+"/effects/"+escape(effect.getKey());compatible(path(effect.getKey(),parameters),infer(effect.getValue(),parameters),"effect "+effect.getKey());}
                    for(var result:Json.map(outcome.get("result")).entrySet()){context=where+"/result/"+escape(result.getKey());infer(result.getValue(),parameters);}
                }
            }
        }catch(IllegalArgumentException ex){if(ex instanceof ModelProblem problem)throw problem;String message=ex.getMessage();String code=message.contains(":")?message.substring(0,message.indexOf(":")):"MODEL_TYPE";throw new ModelProblem(code,message,context,List.of());}
    }
    private static String escape(String text){return text.replace("~","~0").replace("/","~1");}
    private Type definition(Map<String,Object> d,int depth){
        if(depth>32)throw Json.bad("TYPE_DEPTH","Nested type budget exceeded");
        Type cached=typeCache.get(d);if(cached!=null)return cached;
        Json.keys(d,"type","initial","min","max","scale","values","nullable","maxItems","items","fields","entityType","maxLength","alphabet");
        boolean nullable=Json.bool(d.getOrDefault("nullable",false));String name=Json.str(Json.need(d,"type"));
        if(d.containsKey("min")&&d.containsKey("max")&&Json.number(d.get("min")).compareTo(Json.number(d.get("max")))>0)throw Json.bad("TYPE_BOUNDS","min exceeds max");
        if(d.containsKey("values")){var values=Json.list(d.get("values"));if(values.isEmpty()||values.size()>1000||new HashSet<>(values.stream().map(Json::canonical).toList()).size()!=values.size())throw Json.bad("TYPE_DOMAIN","Invalid finite values");}
        Kind kind=switch(name){case "INTEGER","DECIMAL"->Kind.NUMBER;case "STRING","ENUM","ENTITY_REF"->Kind.STRING;case "BOOLEAN"->Kind.BOOLEAN;case "ARRAY"->Kind.ARRAY;case "RECORD"->Kind.OBJECT;default->throw Json.bad("VALUE_TYPE",name);};
        if(name.equals("DECIMAL"))DomainModel.bounded(Json.need(d,"scale"),0,18,"scale");
        if(kind==Kind.NUMBER&&!d.containsKey("values")&&(!d.containsKey("min")||!d.containsKey("max")))throw Json.bad("FINITE_DOMAIN",name);
        if(name.equals("ENUM")&&!d.containsKey("values"))throw Json.bad("FINITE_DOMAIN",name);
        if(name.equals("ENTITY_REF")&&!Json.map(source.get("entities")).containsKey(Json.identifier(Json.need(d,"entityType"))))throw Json.bad("ENTITY_TYPE","Unknown reference type");
        if(name.equals("STRING")&&!d.containsKey("values")&&(!d.containsKey("alphabet")||!d.containsKey("maxLength")))throw Json.bad("FINITE_DOMAIN",name);
        Type item=null;
        if(kind==Kind.ARRAY){DomainModel.bounded(Json.need(d,"maxItems"),0,1000,"maxItems");item=definition(Json.map(Json.need(d,"items")),depth+1);}
        if(kind==Kind.OBJECT)for(Object value:Json.map(Json.need(d,"fields")).values())definition(Json.map(value),depth+1);
        Type result=new Type(kind,item,nullable);typeCache.put(d,result);return result;
    }
    private Type path(String path,Map<String,Object> parameters){
        var tokens=Json.pointer(path);if(tokens.isEmpty())throw Json.bad("UNKNOWN_VARIABLE","Root has no scalar type");Map<String,Object> d;
        int index=1;
        if(tokens.getFirst().equals("entities")){
            if(tokens.size()<4)throw Json.bad("UNKNOWN_VARIABLE",path);var entities=Json.map(source.get("entities"));Object raw=entities.get(tokens.get(1));if(raw==null)throw Json.bad("ENTITY_TYPE",path);var e=Json.map(raw);String slot=tokens.get(2);
            if(slot.matches("\\{[A-Za-z0-9_-]+}")){String name=slot.substring(1,slot.length()-1);Object param=parameters.get(name);if(param==null||!"ENTITY_REF".equals(Json.map(param).get("type"))||!tokens.get(1).equals(Json.map(param).get("entityType")))throw Json.bad("PATH_PARAMETER",path);}
            else{String prefix=tokens.get(1)+"-";if(!slot.startsWith(prefix)||!slot.substring(prefix.length()).matches("0|[1-9][0-9]*"))throw Json.bad("ENTITY_SLOT",path);long n;try{n=Long.parseLong(slot.substring(prefix.length()));}catch(NumberFormatException ex){throw Json.bad("ENTITY_SLOT",path);}if(n>=Json.integer(e.get("maxInstances")))throw Json.bad("ENTITY_SLOT",path);}
            if(tokens.get(3).equals("$lifecycle")||tokens.get(3).equals("$handle")){if(tokens.size()!=4)throw Json.bad("UNKNOWN_VARIABLE",path);return scalar(Kind.STRING);}
            d=Json.map(Json.need(Json.map(e.get("fields")),tokens.get(3)));index=4;
        }else {var variables=Json.map(source.get("variables"));if(!variables.containsKey(tokens.getFirst()))throw Json.bad("UNKNOWN_VARIABLE",path);d=Json.map(variables.get(tokens.getFirst()));}
        for(;index<tokens.size();index++){
            String token=tokens.get(index);String type=Json.str(d.get("type"));
            if(type.equals("RECORD"))d=Json.map(Json.need(Json.map(d.get("fields")),token));
            else if(type.equals("ARRAY")&&token.matches("0|[1-9][0-9]*")){if(Long.parseLong(token)>=Json.integer(d.get("maxItems")))throw Json.bad("UNKNOWN_VARIABLE",path);d=Json.map(d.get("items"));}
            else throw Json.bad("UNKNOWN_VARIABLE",path);
        }
        return definition(d,0);
    }
    private Type literal(Object v){
        if(v==null)return scalar(Kind.NULL);if(v instanceof Boolean)return scalar(Kind.BOOLEAN);if(v instanceof Number)return scalar(Kind.NUMBER);if(v instanceof String)return scalar(Kind.STRING);if(v instanceof Map<?,?>)return scalar(Kind.OBJECT);
        var values=Json.list(v);Type item=null;for(Object x:values){Type t=literal(x);if(item==null)item=t;else if(item.kind()!=t.kind())throw Json.bad("EXPRESSION_TYPE","Heterogeneous literal arrays need explicit typed domains");}return new Type(Kind.ARRAY,item,false);
    }
    private Type infer(Object expression,Map<String,Object> parameters){
        var m=Json.map(expression);if(m.containsKey("literal"))return literal(m.get("literal"));if(m.containsKey("var"))return path(Json.str(m.get("var")),parameters);if(m.containsKey("param")){Object d=parameters.get(Json.str(m.get("param")));if(d==null)throw Json.bad("UNKNOWN_PARAMETER",Json.str(m.get("param")));return definition(Json.map(d),0);}
        String op=Json.str(m.get("op"));var args=Json.list(m.get("args")).stream().map(x->infer(x,parameters)).toList();Type a=args.getFirst(),b=args.size()>1?args.get(1):null;
        return switch(op){
            case "eq","ne"->{if(a.kind()!=Kind.NULL&&b.kind()!=Kind.NULL&&a.kind()!=b.kind())throw Json.bad("EXPRESSION_TYPE","Equality operands differ");yield scalar(Kind.BOOLEAN);}
            case "le","lt","ge","gt"->{expect(a,Kind.NUMBER,op);expect(b,Kind.NUMBER,op);yield scalar(Kind.BOOLEAN);}
            case "add","sub","mul"->{expect(a,Kind.NUMBER,op);expect(b,Kind.NUMBER,op);yield scalar(Kind.NUMBER);}
            case "and","or","implies"->{expect(a,Kind.BOOLEAN,op);expect(b,Kind.BOOLEAN,op);yield scalar(Kind.BOOLEAN);}
            case "not"->{expect(a,Kind.BOOLEAN,op);yield scalar(Kind.BOOLEAN);}
            case "count"->{expect(a,Kind.ARRAY,op);yield scalar(Kind.NUMBER);}
            case "sum"->{expect(a,Kind.ARRAY,op);if(a.item()!=null)expect(a.item(),Kind.NUMBER,op);yield scalar(Kind.NUMBER);}
            case "unique"->{expect(a,Kind.ARRAY,op);yield scalar(Kind.BOOLEAN);}
            case "contains","before"->{expect(a,Kind.ARRAY,op);if(a.item()!=null){compatible(a.item(),b,op);if(args.size()>2)compatible(a.item(),args.get(2),op);}yield scalar(Kind.BOOLEAN);}
            case "in"->{expect(b,Kind.ARRAY,op);if(b.item()!=null)compatible(b.item(),a,op);yield scalar(Kind.BOOLEAN);}
            default->throw Json.bad("EXPRESSION_OPERATOR",op);
        };
    }
    private static void compatible(Type target,Type value,String context){if(value.kind()==Kind.NULL&&target.nullable())return;if(target.kind()!=value.kind()||value.nullable()&&!target.nullable())throw Json.bad("EXPRESSION_TYPE",context+" has incompatible or nullable operand");}
    private static void expect(Type t,Kind wanted,String context){if(t.kind()!=wanted||t.nullable())throw Json.bad("EXPRESSION_TYPE",context+" requires non-null "+wanted);}
}
