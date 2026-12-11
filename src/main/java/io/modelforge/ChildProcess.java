package io.modelforge;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/** One owned process, bounded logs, cancellation, deadline and descendant cleanup. */
final class ChildProcess {
    record Reply(int exit,Object document){}
    private ChildProcess(){}
    static Reply invoke(Path jar,List<String> args,Path work,String label,Duration timeout,AtomicBoolean cancelled)throws IOException{
        Files.createDirectories(work);Path stdout=work.resolve(label+".stdout.txt"),stderr=work.resolve(label+".stderr.txt");
        var command=new ArrayList<String>();command.add(Path.of(System.getProperty("java.home"),"bin",System.getProperty("os.name").startsWith("Windows")?"java.exe":"java").toString());command.addAll(List.of("-Xmx512m","-jar",jar.toAbsolutePath().toString()));command.addAll(args);
        Process process=new ProcessBuilder(command).directory(work.toFile()).start();var failure=new AtomicReference<IOException>();
        Thread out=pump(process.getInputStream(),stdout,failure,process),err=pump(process.getErrorStream(),stderr,failure,process);
        long deadline=System.nanoTime()+timeout.toNanos();boolean finished=false;
        try{
            while(!(finished=process.waitFor(50,TimeUnit.MILLISECONDS))){if(cancelled.get()||Thread.currentThread().isInterrupted())throw new IOException("Owned child cancelled");if(System.nanoTime()>=deadline)throw new IOException("Owned child exceeded deadline");if(failure.get()!=null)throw failure.get();}
        }catch(InterruptedException ex){Thread.currentThread().interrupt();throw new IOException("Owned child interrupted",ex);}
        finally{
            if(!finished)terminate(process);
            try{out.join(1000);err.join(1000);}catch(InterruptedException ex){Thread.currentThread().interrupt();}
        }
        if(out.isAlive()||err.isAlive())throw new IOException("Owned child log cleanup did not finish");if(failure.get()!=null)throw failure.get();
        var documents=new ArrayList<Object>();for(String line:Files.readAllLines(stdout,StandardCharsets.UTF_8))if(line.startsWith("{")&&line.endsWith("}"))documents.add(Json.parse(line));
        if(documents.size()!=1)throw new IOException("Owned CausalQA child did not return one structured result; inspect retained logs");return new Reply(process.exitValue(),documents.getFirst());
    }
    private static Thread pump(InputStream input,Path output,AtomicReference<IOException> failure,Process process){
        Thread worker=Thread.ofPlatform().daemon().unstarted(()->{try(input;OutputStream out=Files.newOutputStream(output,StandardOpenOption.CREATE_NEW)){
            byte[] buffer=new byte[8192];long length=0;int n;while((n=input.read(buffer))!=-1){length+=n;if(length>Json.MAX_BYTES)throw new IOException("Owned child log budget exceeded");out.write(buffer,0,n);}
        }catch(IOException ex){failure.compareAndSet(null,ex);terminate(process);}});worker.start();return worker;
    }
    static void terminate(Process process){process.descendants().forEach(ProcessHandle::destroyForcibly);process.destroyForcibly();}
}
