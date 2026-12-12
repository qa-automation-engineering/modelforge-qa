package io.modelforge;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Validates the published model schema's explicit local keyword subset; never resolves network refs. */
public final class SchemaCheck {
    private static volatile Object modelSchema;
    private SchemaCheck(){}
    public record Error(String pointer,String keyword,String detail){public Object json(){return Json.obj("pointer",pointer,"keyword",keyword,"detail",detail);}}
    public static List<Error> model(Object value){
        Object schema=modelSchema;
        if(schema==null){synchronized(SchemaCheck.class){schema=modelSchema;if(schema==null){
            try(InputStream input=SchemaCheck.class.getResourceAsStream("/schemas/domain-model-v1.schema.json")){
                if(input==null)throw new IllegalStateException("Bundled model schema is unavailable");schema=Json.parse(new String(input.readNBytes(Json.MAX_BYTES),StandardCharsets.UTF_8));modelSchema=schema;
            }catch(IOException ex){throw new IllegalStateException("Bundled model schema cannot be read",ex);}
        }}}
        var errors=new ArrayList<Error>();new Validator(schema).check(schema,value,"",0,errors);return List.copyOf(errors);
    }
    public static List<Error> binding(Object value){
        try(InputStream input=SchemaCheck.class.getResourceAsStream("/schemas/bindings-v1.schema.json")){if(input==null)throw new IllegalStateException("Bundled binding schema unavailable");Object schema=Json.parse(new String(input.readNBytes(Json.MAX_BYTES),StandardCharsets.UTF_8));var errors=new ArrayList<Error>();new Validator(schema).check(schema,value,"",0,errors);return List.copyOf(errors);}catch(IOException ex){throw new IllegalStateException("Binding schema cannot be read",ex);}
    }
    private static final class Validator {
        final Object root;int work;
        Validator(Object root){this.root=root;}
        void error(List<Error> errors,String path,String keyword,String detail){if(errors.size()<32)errors.add(new Error(path,keyword,detail));}
        void check(Object raw,Object value,String path,int depth,List<Error> errors){
            if(++work>2000000||depth>128){error(errors,path,"budget","Schema validation work/depth budget exceeded");return;}
            var schema=Json.map(raw);
            if(schema.containsKey("$ref")){String ref=Json.str(schema.get("$ref"));if(!ref.startsWith("#/"))throw new IllegalStateException("Bundled schema has a nonlocal reference");Object target=Json.at(root,ref.substring(1));if(target==Json.MISSING)throw new IllegalStateException("Bundled schema reference missing");check(target,value,path,depth+1,errors);return;}
            if(schema.containsKey("oneOf")){int matches=0;for(Object alternative:Json.list(schema.get("oneOf"))){var branch=new ArrayList<Error>();check(alternative,value,path,depth+1,branch);if(branch.isEmpty())matches++;}if(matches!=1)error(errors,path,"oneOf","Expected exactly one structural alternative");return;}
            if(schema.containsKey("type")&&!type(Json.str(schema.get("type")),value)){error(errors,path,"type","Expected "+Json.str(schema.get("type")));return;}
            if(schema.containsKey("const")&&!Json.equal(schema.get("const"),value))error(errors,path,"const","Required constant differs");
            if(schema.containsKey("enum")&&Json.list(schema.get("enum")).stream().noneMatch(v->Json.equal(v,value)))error(errors,path,"enum","Value is outside the declared enum");
            if(value instanceof Number){
                if(schema.containsKey("minimum")&&Json.number(value).compareTo(Json.number(schema.get("minimum")))<0)error(errors,path,"minimum","Value below lower bound");
                if(schema.containsKey("maximum")&&Json.number(value).compareTo(Json.number(schema.get("maximum")))>0)error(errors,path,"maximum","Value above upper bound");
            }
            if(value instanceof String text){
                int length=text.codePointCount(0,text.length());if(schema.containsKey("minLength")&&length<Json.integer(schema.get("minLength")))error(errors,path,"minLength","String too short");if(schema.containsKey("maxLength")&&length>Json.integer(schema.get("maxLength")))error(errors,path,"maxLength","String too long");
                if(schema.containsKey("pattern")&&!java.util.regex.Pattern.compile(Json.str(schema.get("pattern"))).matcher(text).find())error(errors,path,"pattern","String does not match the declared pattern");
            }
            if(value instanceof Map<?,?>){
                var object=Json.map(value);var properties=Json.map(schema.getOrDefault("properties",Map.of()));
                for(Object key:Json.list(schema.getOrDefault("required",List.of())))if(!object.containsKey(Json.str(key)))error(errors,path+"/"+escape(Json.str(key)),"required","Required field missing");
                if(schema.containsKey("minProperties")&&object.size()<Json.integer(schema.get("minProperties")))error(errors,path,"minProperties","Too few fields");if(schema.containsKey("maxProperties")&&object.size()>Json.integer(schema.get("maxProperties")))error(errors,path,"maxProperties","Too many fields");
                for(var field:object.entrySet()){
                    String next=path+"/"+escape(field.getKey());if(schema.containsKey("propertyNames"))check(schema.get("propertyNames"),field.getKey(),next,depth+1,errors);
                    if(properties.containsKey(field.getKey()))check(properties.get(field.getKey()),field.getValue(),next,depth+1,errors);
                    else if(Boolean.FALSE.equals(schema.get("additionalProperties")))error(errors,next,"additionalProperties","Unknown field");
                    else if(schema.get("additionalProperties") instanceof Map<?,?>)check(schema.get("additionalProperties"),field.getValue(),next,depth+1,errors);
                }
            }
            if(value instanceof List<?> list){
                if(schema.containsKey("minItems")&&list.size()<Json.integer(schema.get("minItems")))error(errors,path,"minItems","Too few items");if(schema.containsKey("maxItems")&&list.size()>Json.integer(schema.get("maxItems")))error(errors,path,"maxItems","Too many items");
                if(Boolean.TRUE.equals(schema.get("uniqueItems"))){var unique=new HashSet<String>();for(Object item:list)if(!unique.add(Json.canonical(item)))error(errors,path,"uniqueItems","Duplicate items");}
                if(schema.containsKey("items"))for(int i=0;i<list.size();i++)check(schema.get("items"),list.get(i),path+"/"+i,depth+1,errors);
            }
        }
        private static boolean type(String expected,Object value){return switch(expected){case "object"->value instanceof Map<?,?>;case "array"->value instanceof List<?>;case "string"->value instanceof String;case "boolean"->value instanceof Boolean;case "number"->value instanceof Number;case "integer"->value instanceof Number&&Json.number(value).stripTrailingZeros().scale()<=0;case "null"->value==null;default->throw new IllegalStateException("Unsupported bundled schema type "+expected);};}
    }
    private static String escape(String text){return text.replace("~","~0").replace("/","~1");}
}
