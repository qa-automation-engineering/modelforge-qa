package io.modelforge.lab;

import io.modelforge.Json;
import java.io.IOException;
import java.nio.file.*;
import java.util.UUID;

/** A readiness marker becomes visible only after its complete document is closed. */
final class ReadyMarker {
 private ReadyMarker(){}
 static void publish(Path marker,Object value)throws IOException{
  Path target=marker.toAbsolutePath();Files.createDirectories(target.getParent());if(Files.exists(target,LinkOption.NOFOLLOW_LINKS))throw new IOException("Owned readiness marker already exists");Path staged=target.resolveSibling(".ready-"+UUID.randomUUID()+".json");
  try{Json.writeNew(staged,value);try{Files.move(staged,target,StandardCopyOption.ATOMIC_MOVE);}catch(AtomicMoveNotSupportedException ex){Files.move(staged,target);}}finally{Files.deleteIfExists(staged);}
 }
}
