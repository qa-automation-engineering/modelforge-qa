package io.modelforge;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;

/** Strict, bounded JSON with exact decimal values and stable canonical serialization. */
public final class Json {
    private Json() {}
    public static final Object MISSING = new Object();
    public static final int MAX_BYTES = 4 * 1024 * 1024;
    public static Object read(Path file) throws IOException {
        byte[] bytes;
        try (var in=Files.newInputStream(file)) { bytes=in.readNBytes(MAX_BYTES+1); }
        if(bytes.length>MAX_BYTES) throw bad("INPUT_LIMIT", "JSON exceeds byte budget");
        try { return parse(StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()); }
        catch(CharacterCodingException ex) { throw bad("INVALID_UTF8", "Input is not UTF-8"); }
    }
    public static Object parse(String text) {
        if(text==null||text.length()>MAX_BYTES) throw bad("INPUT_LIMIT","JSON exceeds size budget");
        return new Parser(text).document();
    }
    public static IllegalArgumentException bad(String code,String detail) { return new IllegalArgumentException(code+": "+detail); }
    @SuppressWarnings("unchecked") public static Map<String,Object> map(Object value) {
        if(!(value instanceof Map<?,?> m)||m.keySet().stream().anyMatch(k->!(k instanceof String))) throw bad("TYPE","Expected object");
        return (Map<String,Object>)m;
    }
    @SuppressWarnings("unchecked") public static List<Object> list(Object value) {
        if(!(value instanceof List<?> l)) throw bad("TYPE","Expected array"); return (List<Object>)l;
    }
    public static String str(Object value) { if(!(value instanceof String s)) throw bad("TYPE","Expected string"); return s; }
    public static boolean bool(Object value) { if(!(value instanceof Boolean b))throw bad("TYPE","Expected boolean");return b; }
    public static BigDecimal number(Object value) {
        if(!(value instanceof Number n))throw bad("TYPE","Expected number");
        BigDecimal v=n instanceof BigDecimal d?d:new BigDecimal(n.toString());
        if(v.precision()>100||Math.abs((long)v.scale())>100)throw bad("NUMBER_LIMIT","Number precision or scale exceeds 100");return v;
    }
    public static long integer(Object value) { try{return number(value).longValueExact();}catch(ArithmeticException ex){throw bad("TYPE","Expected int64");} }
    public static Object need(Map<String,Object> m,String key) { if(!m.containsKey(key))throw bad("MISSING","Required field "+key);return m.get(key); }
    public static void keys(Map<String,Object> m,String... allowed) {
        Set<String> names=Set.of(allowed);for(String k:m.keySet())if(!names.contains(k))throw bad("UNKNOWN_FIELD",k);
    }
    public static String identifier(Object value) {
        String s=str(value);if(!s.matches("[A-Za-z0-9][A-Za-z0-9_-]{0,79}"))throw bad("IDENTIFIER","Invalid identifier: "+s);return s;
    }
    public static Map<String,Object> obj(Object... pairs) {
        if(pairs.length%2!=0)throw bad("PAIRS","Odd object arguments");var m=new TreeMap<String,Object>();
        for(int i=0;i<pairs.length;i+=2){String key=str(pairs[i]);if(m.containsKey(key))throw bad("DUPLICATE_KEY",key);m.put(key,pairs[i+1]);}return m;
    }
    public static Object copy(Object value) {
        if(value instanceof Map<?,?>){var result=new TreeMap<String,Object>();map(value).forEach((k,v)->result.put(k,copy(v)));return result;}
        if(value instanceof List<?> l)return new ArrayList<>(l.stream().map(Json::copy).toList());return value;
    }
    public static Object freeze(Object value) {
        if(value instanceof Map<?,?>){var result=new TreeMap<String,Object>();map(value).forEach((k,v)->result.put(k,freeze(v)));return Collections.unmodifiableMap(result);}
        if(value instanceof Collection<?> values){var result=new ArrayList<Object>();for(Object v:values)result.add(freeze(v));return Collections.unmodifiableList(result);}
        return value;
    }
    public static boolean equal(Object a,Object b) {
        if(a instanceof Number&&b instanceof Number)return number(a).compareTo(number(b))==0;
        if(a instanceof Map<?,?>&&b instanceof Map<?,?>){var x=map(a);var y=map(b);return x.keySet().equals(y.keySet())&&x.keySet().stream().allMatch(k->equal(x.get(k),y.get(k)));}
        if(a instanceof List<?> x&&b instanceof List<?> y){if(x.size()!=y.size())return false;for(int i=0;i<x.size();i++)if(!equal(x.get(i),y.get(i)))return false;return true;}
        return Objects.equals(a,b);
    }
    public static List<String> pointer(String path) {
        if(path.isEmpty())return List.of();if(!path.startsWith("/")||path.length()>2048)throw bad("POINTER","Invalid JSON pointer");
        var result=new ArrayList<String>();for(String part:path.substring(1).split("/",-1)){
            if(part.matches("(?s).*~(?:[^01]|$).*"))throw bad("POINTER","Invalid escape");result.add(part.replace("~1","/").replace("~0","~"));}return result;
    }
    public static Object at(Object value,String path) {
        for(String p:pointer(path)){
            if(value instanceof Map<?,?> m)value=m.containsKey(p)?m.get(p):MISSING;
            else if(value instanceof List<?> l&&p.matches("0|[1-9][0-9]{0,5}")){int i=Integer.parseInt(p);value=i<l.size()?l.get(i):MISSING;}
            else return MISSING;
        }return value;
    }
    public static void replace(Object root,String path,Object value) {
        var parts=pointer(path);if(parts.isEmpty())throw bad("EFFECT","Root replacement forbidden");Object parent=root;
        for(String p:parts.subList(0,parts.size()-1)){parent=at(parent,"/"+p.replace("~","~0").replace("/","~1"));if(parent==MISSING)throw bad("EFFECT","Unknown target "+path);}
        String key=parts.getLast();if(parent instanceof Map<?,?>&&map(parent).containsKey(key)){map(parent).put(key,copy(value));return;}
        if(parent instanceof List<?> && key.matches("0|[1-9][0-9]{0,5}")){int index=Integer.parseInt(key);if(index<list(parent).size()){list(parent).set(index,copy(value));return;}}
        throw bad("EFFECT","Unknown target "+path);
    }
    public static String canonical(Object value) { var b=new StringBuilder();write(value,b,0);return b.toString(); }
    public static String digest(Object value) { return sha(canonical(value).getBytes(StandardCharsets.UTF_8)); }
    public static String sha(byte[] bytes) { try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));}catch(NoSuchAlgorithmException ex){throw new IllegalStateException(ex);} }
    public static void writeNew(Path path,Object value)throws IOException {byte[] bytes=(canonical(value)+"\n").getBytes(StandardCharsets.UTF_8);if(bytes.length>MAX_BYTES)throw bad("OUTPUT_LIMIT","JSON exceeds the 4 MiB file budget");Files.createDirectories(path.toAbsolutePath().getParent());Files.write(path,bytes,StandardOpenOption.CREATE_NEW);}
    private static void write(Object v,StringBuilder b,int depth) {
        if(depth>64)throw bad("DEPTH","Serialization depth exceeded");
        if(v==null){b.append("null");return;}if(v instanceof Boolean){b.append(v);return;}
        if(v instanceof Number){BigDecimal n=number(v).stripTrailingZeros();b.append(n.signum()==0?"0":n.toPlainString());return;}
        if(v instanceof String s){b.append('"');for(int i=0;i<s.length();i++){char c=s.charAt(i);switch(c){
            case '"'->b.append("\\\"");case '\\'->b.append("\\\\");case '\n'->b.append("\\n");case '\r'->b.append("\\r");case '\t'->b.append("\\t");
            default->{if(c<32)b.append(String.format(Locale.ROOT,"\\u%04x",(int)c));else if(Character.isSurrogate(c)){if(!Character.isHighSurrogate(c)||i+1>=s.length()||!Character.isLowSurrogate(s.charAt(i+1)))throw bad("UNICODE","Unpaired surrogate");b.append(c).append(s.charAt(++i));}else b.append(c);}}
        }b.append('"');return;}
        if(v instanceof Map<?,?>){b.append('{');boolean first=true;for(var e:new TreeMap<>(map(v)).entrySet()){if(!first)b.append(',');first=false;write(e.getKey(),b,depth+1);b.append(':');write(e.getValue(),b,depth+1);}b.append('}');return;}
        if(v instanceof Collection<?> l){b.append('[');boolean first=true;for(Object item:l){if(!first)b.append(',');first=false;write(item,b,depth+1);}b.append(']');return;}
        throw bad("TYPE","Unsupported JSON value");
    }
    private static final class Parser {
        final String s;int pos,nodes;
        Parser(String s){this.s=s;}
        Object document(){Object v=value(0);space();if(pos!=s.length())fail("Trailing content");return v;}
        void space(){while(pos<s.length()&&" \t\r\n".indexOf(s.charAt(pos))>=0)pos++;}
        void fail(String msg){throw bad("JSON_SYNTAX",msg+" at offset "+pos);}
        boolean eat(char c){space();if(pos<s.length()&&s.charAt(pos)==c){pos++;return true;}return false;}
        Object value(int depth){space();if(depth>64||++nodes>200000)throw bad("INPUT_LIMIT","JSON complexity exceeded");if(pos>=s.length()){fail("Expected value");}
            char c=s.charAt(pos);if(c=='"')return string();if(c=='{'){pos++;var m=new TreeMap<String,Object>();if(eat('}'))return m;do{space();if(pos>=s.length()||s.charAt(pos)!='"')fail("Expected key");String k=string();if(!eat(':'))fail("Expected colon");if(m.containsKey(k))throw bad("DUPLICATE_KEY",k);m.put(k,value(depth+1));}while(eat(','));if(!eat('}'))fail("Expected object end");return m;}
            if(c=='['){pos++;var a=new ArrayList<Object>();if(eat(']'))return a;do{a.add(value(depth+1));}while(eat(','));if(!eat(']'))fail("Expected array end");return a;}
            for(String token:List.of("true","false","null"))if(s.startsWith(token,pos)){pos+=token.length();return switch(token){case "true"->true;case "false"->false;default->null;};}
            int start=pos;if(c=='-')pos++;if(pos>=s.length())fail("Expected digit");if(s.charAt(pos)=='0')pos++;else{if(s.charAt(pos)<'1'||s.charAt(pos)>'9')fail("Expected digit");while(pos<s.length()&&s.charAt(pos)>='0'&&s.charAt(pos)<='9')pos++;}
            if(pos<s.length()&&s.charAt(pos)=='.'){pos++;int before=pos;while(pos<s.length()&&s.charAt(pos)>='0'&&s.charAt(pos)<='9')pos++;if(before==pos)fail("Expected fraction");}
            if(pos<s.length()&&(s.charAt(pos)=='e'||s.charAt(pos)=='E')){pos++;if(pos<s.length()&&(s.charAt(pos)=='+'||s.charAt(pos)=='-'))pos++;int before=pos;while(pos<s.length()&&s.charAt(pos)>='0'&&s.charAt(pos)<='9')pos++;if(before==pos)fail("Expected exponent");}
            try{return number(new BigDecimal(s.substring(start,pos)));}catch(NumberFormatException ex){fail("Invalid number");return null;}
        }
        String string(){pos++;var b=new StringBuilder();boolean ended=false;while(pos<s.length()){char c=s.charAt(pos++);if(c=='"'){ended=true;break;}if(c<32)fail("Control character");if(c!='\\'){b.append(c);continue;}if(pos>=s.length())fail("Truncated escape");char e=s.charAt(pos++);switch(e){case '"','\\','/'->b.append(e);case 'b'->b.append('\b');case 'f'->b.append('\f');case 'n'->b.append('\n');case 'r'->b.append('\r');case 't'->b.append('\t');case 'u'->{if(pos+4>s.length())fail("Truncated Unicode");try{b.append((char)Integer.parseInt(s.substring(pos,pos+4),16));pos+=4;}catch(NumberFormatException ex){fail("Invalid Unicode");}}default->fail("Invalid escape");}}
            if(!ended)fail("Unterminated string");String result=b.toString();canonical(result);return result;}
    }
}
