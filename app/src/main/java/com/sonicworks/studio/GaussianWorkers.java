package com.sonicworks.studio;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.ArrayList;
import java.util.Locale;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

/** Scoped, opt-in Gaussian row parallelism. No shared arithmetic reductions.
 * The owner performs one partition; at most two helpers perform disjoint rows.
 * Each pass is joined before the next pass. No work survives scope closure.
 */
final class GaussianWorkers implements AutoCloseable {
    @FunctionalInterface interface Range {void run(int from,int to)throws IOException;}
    private static final ThreadLocal<GaussianWorkers> ACTIVE=new ThreadLocal<>();
    private final Thread owner=Thread.currentThread();
    private final int lanes;
    private final ExecutorService pool;
    private final LongSupplier cpuClock;
    private final AtomicLong helperCpu=new AtomicLong();
    private final AtomicBoolean unavailable=new AtomicBoolean();
    private int parallelPasses;
    private boolean closed;
    private GaussianWorkers(int n,LongSupplier clock){
        lanes=n;cpuClock=clock;
        pool=n==1?null:Executors.newFixedThreadPool(n-1,r->{
            Thread t=new Thread(r,"astra-gaussian");t.setDaemon(true);return t;
        });
    }
    static GaussianWorkers open(int requested,LongSupplier clock){
        if(requested<1||requested>3||clock==null||ACTIVE.get()!=null)
            throw new IllegalArgumentException("Invalid or nested Gaussian worker scope");
        var w=new GaussianWorkers(requested,clock);ACTIVE.set(w);return w;
    }
    static int recommendedLanes(){return lanesForChoice(0,Runtime.getRuntime().availableProcessors());}
    static int lanesForChoice(int choice,int processors){
        int cap=switch(choice){case 1->2;case 2->1;default->3;};
        return Math.max(1,Math.min(cap,processors));
    }
    private static void interrupted()throws InterruptedIOException{
        if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Gaussian processing cancelled");
    }
    static void rows(int count,int cols,Range task)throws IOException{
        interrupted();
        GaussianWorkers w=ACTIVE.get();
        if(w==null||w.lanes==1||count<64||cols<512){task.run(0,count);return;}
        w.run(count,task);
    }
    private void run(int count,Range task)throws IOException{
        if(closed||Thread.currentThread()!=owner)throw new IllegalStateException("Invalid Gaussian owner");
        int n=lanes;ArrayList<Future<?>> futures=new ArrayList<>(n-1);
        boolean complete=false;parallelPasses++;
        try{
            for(int i=1;i<n;i++){
                int start=i*count/n,end=(i+1)*count/n;
                futures.add(pool.submit(()->{
                    long startCpu=cpuClock.getAsLong();
                    try{interrupted();task.run(start,end);return null;}
                    finally{
                        long endCpu=cpuClock.getAsLong();
                        if(startCpu<0||endCpu<startCpu)unavailable.set(true);
                        else helperCpu.addAndGet(endCpu-startCpu);
                    }
                }));
            }
            task.run(0,count/n);
            for(Future<?> f:futures)f.get();
            interrupted();complete=true;
        }catch(InterruptedException e){
            Thread.currentThread().interrupt();throw new InterruptedIOException("Gaussian processing cancelled");
        }catch(ExecutionException e){
            Throwable cause=e.getCause();
            if(cause instanceof IOException io)throw io;
            if(cause instanceof RuntimeException re)throw re;
            if(cause instanceof Error err)throw err;
            throw new IOException("Gaussian helper failed",cause);
        }finally{
            if(!complete){
                for(Future<?> f:futures)f.cancel(true);
                // A failed pass invalidates the scope. Join before returning failure,
                // so callers never see rows still being written.
                close();
            }
        }
    }
    String report(){
        return String.format(Locale.US,"Spectral worker lanes: %d; parallel passes: %d; additional helper CPU: %s. Owner CPU in other timings excludes helpers.",
                lanes,parallelPasses,unavailable.get()?"unavailable":String.format(Locale.US,"%.3f s",helperCpu.get()/1e9));
    }
    @Override public void close(){
        if(closed)return;
        if(Thread.currentThread()!=owner||ACTIVE.get()!=this)throw new IllegalStateException("Gaussian scope closed by wrong worker");
        closed=true;ACTIVE.remove();
        if(pool==null)return;
        pool.shutdownNow();
        boolean wasInterrupted=Thread.interrupted();
        try{
            while(!pool.isTerminated()){
                try{pool.awaitTermination(100,TimeUnit.MILLISECONDS);}
                catch(InterruptedException e){wasInterrupted=true;pool.shutdownNow();}
            }
        }finally{if(wasInterrupted)Thread.currentThread().interrupt();}
    }
}
