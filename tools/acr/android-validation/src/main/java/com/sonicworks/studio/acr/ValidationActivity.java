package com.sonicworks.studio.acr;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.util.AtomicFile;
import android.view.View;
import android.view.WindowManager;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicBoolean;

public final class ValidationActivity extends Activity {
    private Button run,cancel,copy,share;
    private TextView state,report;
    private ProgressBar progress;
    private Thread worker;
    private AtomicBoolean cancelled;
    private String last="";
    private AtomicFile reportFile;
    private boolean destroyed;
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private TextView text(String value,int sp){
        TextView v=new TextView(this);v.setText(value);v.setTextSize(sp);v.setPadding(0,dp(4),0,dp(4));return v;
    }
    private Button button(LinearLayout root,String label,Runnable action){
        Button b=new Button(this);b.setText(label);b.setAllCaps(false);b.setOnClickListener(v->action.run());root.addView(b);return b;
    }
    @Override public void onCreate(Bundle saved){
        super.onCreate(saved);
        reportFile=new AtomicFile(new File(getFilesDir(),"validation-report.txt"));
        ScrollView scroll=new ScrollView(this);LinearLayout root=new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);root.setPadding(dp(20),dp(20),dp(20),dp(24));scroll.addView(root);setContentView(scroll);
        root.addView(text("ACR I / K • Validation",25));
        root.addView(text("Analogue Valve I and Hybrid Tape K",16));
        root.addView(text("Offline synthetic test only. No songs, playback, mastering or dehiss. Keep this screen open while the test runs.",14));
        state=text("Ready to run",17);root.addView(state);
        progress=new ProgressBar(this);progress.setIndeterminate(true);progress.setVisibility(View.GONE);root.addView(progress);
        run=button(root,"Run validation",this::begin);
        cancel=button(root,"Cancel",this::requestCancel);
        copy=button(root,"Copy report",()->{
            ((ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("ACR validation report",last));
            Toast.makeText(this,"Report copied",Toast.LENGTH_SHORT).show();
        });
        share=button(root,"Share report",()->{
            Intent intent=new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,last);
            startActivity(Intent.createChooser(intent,"Share ACR validation report"));
        });
        report=text("",12);report.setTextIsSelectable(true);root.addView(report);
        try{last=new String(reportFile.readFully(),StandardCharsets.UTF_8);state.setText("Previous report — run again for a fresh test");}
        catch(IOException ignored){}
        controls();
    }
    private void controls(){
        boolean busy=worker!=null;
        run.setEnabled(!busy);cancel.setEnabled(busy && !cancelled.get());
        copy.setEnabled(!busy&&!last.isEmpty());share.setEnabled(!busy&&!last.isEmpty());
        progress.setVisibility(busy?View.VISIBLE:View.GONE);report.setText(last);
        if(busy)getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }
    private void requestCancel(){
        if(worker!=null){cancelled.set(true);worker.interrupt();state.setText("Cancelling…");cancel.setEnabled(false);}
    }
    private String metadata(){
        String arch=System.getProperty("os.arch","unknown"),vm=System.getProperty("java.vm.name","unknown");
        boolean arm=Arrays.asList(Build.SUPPORTED_64_BIT_ABIS).contains("arm64-v8a")
                && ("aarch64".equalsIgnoreCase(arch)||"arm64".equalsIgnoreCase(arch));
        boolean s23=arm && vm.toLowerCase(java.util.Locale.ROOT).contains("dalvik")
                && "SM-S918B".equalsIgnoreCase(Build.MODEL)
                && "samsung".equalsIgnoreCase(Build.MANUFACTURER);
        return "SonicWorks ACR Validation 0.1\nmanufacturer="+Build.MANUFACTURER+"\nmodel="+Build.MODEL+"\nandroid="+Build.VERSION.RELEASE
                +"\nsdk="+Build.VERSION.SDK_INT+"\nabis="+Arrays.toString(Build.SUPPORTED_ABIS)
                +"\nvm="+vm+"\narch="+arch+"\ns23Arm64RuntimeClaim="+s23
                +"\nphysicalDeviceAttested=false\n";
    }
    private void begin(){
        if(worker!=null)return;
        cancelled=new AtomicBoolean(false);last="";reportFile.delete();
        state.setText("Starting…");
        final AtomicBoolean token=cancelled;
        worker=new Thread(()->{
            String data;
            try {
                Path scratch=new File(getCacheDir(),"synthetic-validation").toPath();
                ValidationRun.remove(scratch); // app-private stale data from interrupted process only
                String details=ValidationRun.validate(scratch,getAssets()::open,
                    msg->runOnUiThread(()->{if(!destroyed&&!token.get())state.setText(msg);}),token::get);
                data=metadata()+details;
            } catch(InterruptedIOException e){data=metadata()+"syntheticNumericalParity=CANCELLED\nproductionApproved=false\n";}
              catch(Exception|OutOfMemoryError e){data=metadata()+"syntheticNumericalParity=FAIL\nfailure="+e.getClass().getSimpleName()+": "+String.valueOf(e.getMessage())+"\nproductionApproved=false\n";}
            final String captured=data;
            runOnUiThread(()->{
                if(destroyed)return;
                last=token.get()?metadata()+"syntheticNumericalParity=CANCELLED\nproductionApproved=false\n":captured;
                worker=null;
                boolean passed=last.contains("syntheticNumericalParity=PASS\n");
                state.setText(passed?"Synthetic parity: PASS — share this report":last.contains("=CANCELLED\n")?"Cancelled":"Validation failed — share this report");
                FileOutputStream out=null;
                try{out=reportFile.startWrite();out.write(last.getBytes(StandardCharsets.UTF_8));reportFile.finishWrite(out);}
                catch(IOException e){if(out!=null)reportFile.failWrite(out);state.setText("Report not saved. Copy or share it now.");}
                controls();
            });
        },"acr-synthetic-validation");
        controls();worker.start();
    }
    @Override protected void onStop(){requestCancel();super.onStop();}
    @Override protected void onDestroy(){destroyed=true;requestCancel();super.onDestroy();}
}
