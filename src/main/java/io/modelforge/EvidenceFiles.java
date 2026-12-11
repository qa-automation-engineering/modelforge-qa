package io.modelforge;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;

/** Closed file inventories. Integrity is checked separately from semantic evidence verification. */
public final class EvidenceFiles {
    private EvidenceFiles(){}
    public static final long FILE_LIMIT=16L*1024*1024,TOTAL_LIMIT=256L*1024*1024;
    public static Path child(Path root,String relative){
        if(relative.isEmpty()||relative.startsWith("/")||relative.contains("\\")||relative.contains(":")||Arrays.stream(relative.split("/",-1)).anyMatch(s->s.isEmpty()||s.equals(".")||s.equals("..")))throw Json.bad("EVIDENCE_PATH","Unsafe relative path");
        Path result=root.toAbsolutePath().normalize().resolve(relative).normalize();if(!result.startsWith(root.toAbsolutePath().normalize()))throw Json.bad("EVIDENCE_PATH","Outside owned root");return result;
    }
    public static Map<String,Object> inventory(Path directory)throws IOException{
        Path root=directory.toAbsolutePath().normalize();if(Files.isSymbolicLink(root)||!Files.isDirectory(root,LinkOption.NOFOLLOW_LINKS))throw Json.bad("EVIDENCE_PATH","Expected real directory");
        var files=new TreeMap<String,Object>();long total=0;
        int visited=0;try(var stream=Files.walk(root)){var iterator=stream.iterator();while(iterator.hasNext()){Path p=iterator.next();if(++visited>25000)throw Json.bad("EVIDENCE_LIMIT","Directory traversal budget exceeded");
            if(Files.isSymbolicLink(p))throw Json.bad("EVIDENCE_SYMLINK","Symlink forbidden");if(Files.isDirectory(p,LinkOption.NOFOLLOW_LINKS))continue;
            if(!Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS))throw Json.bad("EVIDENCE_FILE","Only regular files supported");
            String name=root.relativize(p).toString().replace('\\','/');if(name.equals("manifest.json"))continue;child(root,name);
            long length=Files.size(p);total=Math.addExact(total,length);if(length>FILE_LIMIT||total>TOTAL_LIMIT||files.size()>=20000)throw Json.bad("EVIDENCE_LIMIT","File inventory budget exceeded");
            files.put(name,Json.obj("sha256",Json.sha(Files.readAllBytes(p)),"bytes",length));
        }}return files;
    }
    public static void seal(Path directory,String kind)throws IOException{Json.writeNew(directory.resolve("manifest.json"),Json.obj("schemaVersion",1,"kind",kind,"files",inventory(directory)));}
    public static String verify(Path root,String kind)throws IOException{
        var manifest=Json.map(Json.read(root.resolve("manifest.json")));Json.keys(manifest,"schemaVersion","kind","files");
        if(Json.integer(Json.need(manifest,"schemaVersion"))!=1||!kind.equals(manifest.get("kind"))||!Json.equal(manifest.get("files"),inventory(root)))throw Json.bad("EVIDENCE_INVENTORY","Closed inventory differs");return Json.digest(manifest);
    }
    public static void copyTree(Path source,Path dest)throws IOException{
        var inventory=inventory(source);Files.createDirectories(dest);for(String relative:inventory.keySet()){
            Path target=child(dest,relative);Files.createDirectories(target.getParent());Files.copy(child(source,relative),target);
        }if(Files.exists(source.resolve("manifest.json"),LinkOption.NOFOLLOW_LINKS))Files.copy(source.resolve("manifest.json"),dest.resolve("manifest.json"));
    }
    public static void deleteOwned(Path directory)throws IOException{if(Files.exists(directory,LinkOption.NOFOLLOW_LINKS)){try(var walk=Files.walk(directory)){for(Path path:walk.sorted(Comparator.reverseOrder()).toList())Files.delete(path);}}}
}
