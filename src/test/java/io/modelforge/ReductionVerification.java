package io.modelforge;
import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
public final class ReductionVerification {
 private ReductionVerification(){}
 public static void main(String[] args)throws Exception{
  var http=HttpClient.newHttpClient();URI factory=URI.create(args[6]);
  Object reduced=CausalReducer.minimize(Path.of(args[0]),args[1],args[2],Path.of(args[3]),args[4],Path.of(args[5]),(evidence,remaining)->{
   var response=http.send(HttpRequest.newBuilder(factory).POST(HttpRequest.BodyPublishers.noBody()).timeout(Duration.ofSeconds(5)).build(),HttpResponse.BodyHandlers.ofString());if(response.statusCode()!=200)throw new IllegalStateException("Fixture allocation failed");Object env=Json.parse(response.body());String id=Json.str(Json.at(env,"/id"));
   return new CausalReducer.Environments(Json.at(env,"/baseline"),Json.at(env,"/candidate"),()->{var done=http.send(HttpRequest.newBuilder(URI.create(factory+"/"+id)).DELETE().build(),HttpResponse.BodyHandlers.ofString());if(done.statusCode()!=200)throw new IllegalStateException("Fixture cleanup failed");});
  });
  if(!Boolean.TRUE.equals(Json.at(reduced,"/verifiedSignature"))||Json.integer(Json.at(reduced,"/upstream/reducedSteps"))>=Json.integer(Json.at(reduced,"/upstream/originalSteps")))throw new IllegalStateException("Real confirmed reduction was not established");System.out.println("UPSTREAM_REDUCTION_AND_FRESH_REPLAY_VERIFIED");
 }
}
