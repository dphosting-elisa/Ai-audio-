package com.sonicworks.studio.acr;

import android.app.Application;
import android.app.Service;
import android.content.Intent;
import android.os.*;
import java.io.*;
import java.nio.file.*;
import java.util.Properties;

/** One job per disposable private process. PCM never crosses Binder. */
public final class CombinedWorker extends Service {
    static final int START=1,CANCEL=2;
    private volatile Thread job;
    private boolean started;
    private final Messenger messenger=new Messenger(new Handler(Looper.getMainLooper(),this::receive));
    @Override public IBinder onBind(Intent i){return messenger.getBinder();}
    private boolean receive(Message m){
        if(m.what==CANCEL){Thread t=job;if(t!=null)t.interrupt();return true;}
        if(m.what!=START||started)return true;
        started=true; Bundle args=new Bundle(m.getData());
        job=new Thread(()->execute(args),"acr-disposable-dsp");job.start();return true;
    }
    private void execute(Bundle b){
        // Never terminate the controller, or any process other than this dedicated worker.
        boolean worker=Application.getProcessName().equals(getPackageName()+":worker");
        if(!worker)return;
        Path dir=null;
        try{
            File base=new File(getCacheDir(),"acr-chain").getCanonicalFile();
            File input=new File(b.getString("input","")).getCanonicalFile(), out=new File(b.getString("output","")).getCanonicalFile();
            File session=out.getParentFile();
            if(session==null||!base.equals(session.getParentFile())||!session.getName().matches("session-[a-f0-9-]{36}")||
                    !input.toPath().startsWith(session.toPath())||!out.getName().matches("(master_(base|valve|tape)|acr_(pre|post)|audit_(M|I_M|K_M|M_I|M_K))"))
                throw new IOException("Invalid private stage location");
            dir=out.toPath();int frames=b.getInt("frames");String sha=b.getString("sha","");
            if((frames!=CombinedMatrix.HIST_FRAMES&&frames!=AcrCombinedValidation.FRAMES)||!sha.matches("[0-9a-f]{64}"))throw new IOException("Invalid stage fixture");
            if(frames==CombinedMatrix.HIST_FRAMES&&Runtime.getRuntime().maxMemory()<512L*1024*1024)
                throw new IOException("Full-song reference requires a worker heap of at least 512 MiB; actual "+Runtime.getRuntime().maxMemory());
            Properties p=CombinedMatrix.work(b.getString("operation",""),input.toPath(),dir,frames,sha);
            CombinedMatrix.check();CombinedMatrix.put(p,"pid",android.os.Process.myPid());CombinedMatrix.put(p,"workerProcess",true);
            AcrCombinedValidation.properties(dir.resolve("pending.properties"),p);
            Files.move(dir.resolve("pending.properties"),dir.resolve("COMPLETE.properties"),StandardCopyOption.ATOMIC_MOVE);
        }catch(Throwable failure){
            if(dir!=null)try{
                Thread.interrupted();CombinedMatrix.remove(dir);Files.createDirectories(dir);
                Properties e=new Properties();e.setProperty("failure",failure.getClass().getSimpleName()+": "+String.valueOf(failure.getMessage()));
                e.setProperty("heapLimitBytes",Long.toString(Runtime.getRuntime().maxMemory()));
                AcrCombinedValidation.properties(dir.resolve("FAILED.properties"),e);
            }catch(Throwable ignored){}
        }finally{
            android.os.Process.killProcess(android.os.Process.myPid());
        }
    }
    @Override public boolean onUnbind(Intent i){Thread t=job;if(t!=null)t.interrupt();return false;}
    @Override public void onDestroy(){Thread t=job;if(t!=null)t.interrupt();super.onDestroy();}
}
