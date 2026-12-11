package io.modelforge;

import java.io.IOException;
import java.lang.reflect.*;
import java.net.URLClassLoader;
import java.nio.file.*;
import java.util.*;

/** Only pinned upstream pure compilers/preflight, with no transport construction. */
public final class CausalProbe {
    private CausalProbe(){}
    public static Object compile(Path jar,Path scenario,Path policy,String profile)throws IOException{try(var session=new Session(jar)){return session.compile(scenario,policy,profile);}}
    public static void environments(Path jar,Path scenario,Path baseline,Path candidate)throws IOException{try(var session=new Session(jar)){session.environments(scenario,baseline,candidate);}}
    /** One classloader per preflight batch avoids repeatedly loading a complete upstream distribution. */
    public static final class Session implements AutoCloseable {
        private final URLClassLoader loader;
        private final Method parse,canonical,fixtureCompiler;
        private final Class<?> workflow,policy;
        public Session(Path jar)throws IOException{
            loader=new URLClassLoader(new java.net.URL[]{jar.toUri().toURL()},ClassLoader.getPlatformClassLoader());
            try{Class<?> json=loader.loadClass("io.causalqa.core.Json");parse=json.getMethod("parse",String.class);canonical=json.getMethod("canonical",Object.class);fixtureCompiler=loader.loadClass("io.causalqa.scenario.Compiler").getMethod("compile",Object.class);workflow=loader.loadClass("io.causalqa.application.HttpWorkflow");policy=loader.loadClass("io.causalqa.classification.Policy");}
            catch(ReflectiveOperationException|LinkageError ex){loader.close();throw new IOException("Pinned CausalQA compiler contract unavailable",ex);}
        }
        private Object document(Path file)throws IOException,ReflectiveOperationException{return parse.invoke(null,Json.canonical(Json.read(file)));}
        public Object compile(Path scenarioFile,Path policyFile,String profile)throws IOException{
            if(!Set.of("fixture-v1","workflow-v2").contains(profile))throw Json.bad("UNSUPPORTED_CAPABILITY",profile);
            String wire=Json.canonical(Json.read(scenarioFile));
            try{
                Object input=parse.invoke(null,wire),policyInput=document(policyFile),scenario;
                if(profile.equals("workflow-v2")){Object plan=workflow.getMethod("compile",Object.class).invoke(null,input);scenario=plan.getClass().getMethod("scenario").invoke(plan);}
                else scenario=fixtureCompiler.invoke(null,input);
                Object compiledPolicy=policy.getMethod("compile",scenario.getClass(),Object.class).invoke(null,scenario,policyInput);
                String normalizedScenario=(String)canonical.invoke(null,scenario.getClass().getMethod("source").invoke(scenario));String normalizedPolicy=(String)canonical.invoke(null,compiledPolicy.getClass().getMethod("source").invoke(compiledPolicy));
                return Json.obj("valid",true,"profile",profile,"scenarioDigest",scenario.getClass().getMethod("digest").invoke(scenario),"policyDigest",compiledPolicy.getClass().getMethod("digest").invoke(compiledPolicy),"scenarioSourceDigest",Json.digest(Json.parse(normalizedScenario)),"policySourceDigest",Json.digest(Json.parse(normalizedPolicy)),"wireDigest",Json.sha(wire.getBytes(java.nio.charset.StandardCharsets.UTF_8)),"steps",((List<?>)scenario.getClass().getMethod("steps").invoke(scenario)).size());
            }catch(InvocationTargetException ex){Throwable cause=ex.getCause();if(cause instanceof IllegalArgumentException bad){var problem=Json.bad("CAUSALQA_COMPILE",bad.getMessage());problem.initCause(cause);throw problem;}throw new IOException("Pinned CausalQA compiler failed",cause);}
            catch(ReflectiveOperationException|LinkageError ex){throw new IOException("Pinned CausalQA compiler contract differs",ex);}
        }
        public void environments(Path scenarioFile,Path baselineFile,Path candidateFile)throws IOException{
            try{
                Class<?> environment=loader.loadClass("io.causalqa.application.HttpWorkflow$Environment");Object plan=workflow.getMethod("compile",Object.class).invoke(null,document(scenarioFile));
                Object a=environment.getMethod("compile",Object.class).invoke(null,document(baselineFile)),b=environment.getMethod("compile",Object.class).invoke(null,document(candidateFile));
                workflow.getMethod("isolation",environment,environment).invoke(null,a,b);workflow.getMethod("preflight",plan.getClass(),environment).invoke(null,plan,a);workflow.getMethod("preflight",plan.getClass(),environment).invoke(null,plan,b);
            }catch(InvocationTargetException ex){throw Json.bad("ENVIRONMENT_PREFLIGHT","Pinned target rejected environment or capability; no execution admitted");}
            catch(ReflectiveOperationException|LinkageError ex){throw new IOException("Pinned CausalQA pure environment preflight unavailable",ex);}
        }
        public void close()throws IOException{loader.close();}
    }
}
