package io.modelforge;

import java.io.IOException;
import java.lang.reflect.*;
import java.net.URLClassLoader;
import java.nio.file.*;
import java.util.*;

/** Runs only the pinned upstream pure compilers, without constructing environments or transports. */
public final class CausalProbe {
    private CausalProbe(){}
    public static void environments(Path jar,Path scenarioFile,Path baselineFile,Path candidateFile)throws IOException{
        try(var loader=new URLClassLoader(new java.net.URL[]{jar.toUri().toURL()},ClassLoader.getPlatformClassLoader())){
            Method parse=loader.loadClass("io.causalqa.core.Json").getMethod("parse",String.class);
            Class<?> workflow=loader.loadClass("io.causalqa.application.HttpWorkflow"),environment=loader.loadClass("io.causalqa.application.HttpWorkflow$Environment");
            Object plan=workflow.getMethod("compile",Object.class).invoke(null,parse.invoke(null,Json.canonical(Json.read(scenarioFile))));
            Object a=environment.getMethod("compile",Object.class).invoke(null,parse.invoke(null,Json.canonical(Json.read(baselineFile))));
            Object b=environment.getMethod("compile",Object.class).invoke(null,parse.invoke(null,Json.canonical(Json.read(candidateFile))));
            workflow.getMethod("isolation",environment,environment).invoke(null,a,b);
            workflow.getMethod("preflight",plan.getClass(),environment).invoke(null,plan,a);workflow.getMethod("preflight",plan.getClass(),environment).invoke(null,plan,b);
        }catch(InvocationTargetException ex){throw Json.bad("ENVIRONMENT_PREFLIGHT","Pinned target rejected environment or capability; no execution admitted");}
        catch(ReflectiveOperationException|LinkageError ex){throw new IOException("Pinned CausalQA does not implement pure environment preflight",ex);}
    }
    public static Object compile(Path jar,Path scenarioFile,Path policyFile,String profile)throws IOException {
        String scenarioText=Json.canonical(Json.read(scenarioFile)),policyText=Json.canonical(Json.read(policyFile));
        try(var loader=new URLClassLoader(new java.net.URL[]{jar.toUri().toURL()},ClassLoader.getPlatformClassLoader())){
            Class<?> json=loader.loadClass("io.causalqa.core.Json");Method parse=json.getMethod("parse",String.class);
            Object input=parse.invoke(null,scenarioText),policyInput=parse.invoke(null,policyText),scenario;
            if(profile.equals("workflow-v2")){
                Object plan=loader.loadClass("io.causalqa.application.HttpWorkflow").getMethod("compile",Object.class).invoke(null,input);
                scenario=plan.getClass().getMethod("scenario").invoke(plan);
            }else scenario=loader.loadClass("io.causalqa.scenario.Compiler").getMethod("compile",Object.class).invoke(null,input);
            Object policy=loader.loadClass("io.causalqa.classification.Policy").getMethod("compile",scenario.getClass(),Object.class).invoke(null,scenario,policyInput);
            Method canonical=json.getMethod("canonical",Object.class);
            String normalizedScenario=(String)canonical.invoke(null,scenario.getClass().getMethod("source").invoke(scenario));
            String normalizedPolicy=(String)canonical.invoke(null,policy.getClass().getMethod("source").invoke(policy));
            return Json.obj("valid",true,"profile",profile,"scenarioDigest",scenario.getClass().getMethod("digest").invoke(scenario),"policyDigest",policy.getClass().getMethod("digest").invoke(policy),"scenarioSourceDigest",Json.digest(Json.parse(normalizedScenario)),"policySourceDigest",Json.digest(Json.parse(normalizedPolicy)),"wireDigest",Json.sha(scenarioText.getBytes(java.nio.charset.StandardCharsets.UTF_8)),"steps",((List<?>)scenario.getClass().getMethod("steps").invoke(scenario)).size());
        }catch(InvocationTargetException ex){Throwable cause=ex.getCause();if(cause instanceof IllegalArgumentException bad)throw Json.bad("CAUSALQA_COMPILE",bad.getMessage());throw new IOException("Pinned CausalQA compiler failed",cause);}
        catch(ReflectiveOperationException|LinkageError ex){throw new IOException("Pinned CausalQA does not implement the declared compiler contract",ex);}
    }
}
