package io.modelforge.lab;

import io.modelforge.Json;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** Resolve the actual owned child's listening socket; never release/reserve a guessed port. */
final class ListeningPort {
    private ListeningPort(){}
    static int of(Process child)throws Exception {
        if(!child.isAlive())throw new IllegalStateException("Owned backend exited before binding");
        var ports=new TreeSet<Integer>();
        if(System.getProperty("os.name").startsWith("Windows")){
            String query="(Get-NetTCPConnection -OwningProcess "+child.pid()+" -State Listen -ErrorAction SilentlyContinue | Select-Object -ExpandProperty LocalPort | Sort-Object -Unique) | ConvertTo-Json -Compress";
            Process probe=new ProcessBuilder("powershell.exe","-NoProfile","-NonInteractive","-Command",query).redirectError(ProcessBuilder.Redirect.DISCARD).start();
            if(!probe.waitFor(3,TimeUnit.SECONDS)){probe.destroyForcibly();probe.waitFor(1,TimeUnit.SECONDS);return 0;}
            byte[] bytes=probe.getInputStream().readNBytes(1025);if(bytes.length>1024)throw new IllegalStateException("Port discovery output budget");
            String value=new String(bytes,java.nio.charset.StandardCharsets.UTF_8).trim();
            if(!value.isEmpty()){Object data=Json.parse(value);for(Object raw:data instanceof List<?>?Json.list(data):List.of(data))ports.add(Math.toIntExact(Json.integer(raw)));}
        }else if(System.getProperty("os.name").equals("Linux")){
            var inodes=new HashSet<String>();Path proc=Path.of("/proc",Long.toString(child.pid()));
            try(var descriptors=Files.list(proc.resolve("fd"))){for(Path descriptor:descriptors.toList()){
                try{String link=Files.readSymbolicLink(descriptor).toString();if(link.startsWith("socket:[")&&link.endsWith("]"))inodes.add(link.substring(8,link.length()-1));}catch(java.io.IOException gone){/* Descriptor closed during the snapshot. */}
            }}
            for(String table:List.of("tcp","tcp6")){Path file=proc.resolve("net").resolve(table);if(!Files.exists(file))continue;
                for(String line:Files.readAllLines(file)){String[] fields=line.trim().split("\\s+");if(fields.length>9&&fields[3].equals("0A")&&inodes.contains(fields[9])){String address=fields[1];ports.add(Integer.parseInt(address.substring(address.lastIndexOf(':')+1),16));}}
            }
        }else throw new IllegalStateException("Owned banking port discovery supports Linux and Windows");
        if(ports.size()>1)throw new IllegalStateException("Ambiguous owned backend listening sockets");
        int port=ports.isEmpty()?0:ports.first();if(port<0||port>65535)throw new IllegalStateException("Invalid owned backend port");return port;
    }
}
