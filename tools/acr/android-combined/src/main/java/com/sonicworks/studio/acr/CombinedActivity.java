package com.sonicworks.studio.acr;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.*;
import android.graphics.Color;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Isolated validation front end. No production integration, playback, export or dehiss. */
public final class CombinedActivity extends Activity {
    private final AtomicBoolean cancelled=new AtomicBoolean();
    private volatile boolean running;
    private boolean syntheticPassed;
    private Uri selected;
    private Button synth,select,full,cancel,copy;
    private TextView status,receipt,source;
    private String report="";
    private static final int PICK=17;
    private static final String SYNTH="Run synthetic validation",FULL="Run full-song validation",CANCEL="Cancel";
    private Path base(){return new File(getCacheDir(),"acr-chain").toPath();}
    @Override public void onCreate(Bundle state){
        super.onCreate(state);getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);LinearLayout col=new LinearLayout(this);col.setOrientation(LinearLayout.VERTICAL);col.setPadding(dp(18),dp(18),dp(18),dp(24));
        col.setBackgroundColor(Color.rgb(13,23,32));scroll.addView(col);setContentView(scroll);
        TextView title=label("ACR Chain Lab",28);title.setTextColor(Color.rgb(118,222,214));col.addView(title);
        col.addView(label("Experimental · Phase 2L",14));
        col.addView(label("Validate Master only, Valve → Master, Tape → Master, Master → Valve and Master → Tape. No order is selected. Dehiss and SonicWorks Studio are unchanged.",15));
        col.addView(label("1. Run the short synthetic check.",16));synth=button(col,SYNTH,()->begin(false));
        col.addView(label("2. Select the exact original One Step Closer.wav.",16));select=button(col,"Select original WAV",()->pick());
        source=label("No recording selected",14);col.addView(source);
        full=button(col,FULL,()->begin(true));
        col.addView(label("Full song requires ~1.8 GB scratch and a 512 MiB worker heap. Keep the app open. Captures are deleted after validation.",14));
        cancel=button(col,CANCEL,()->{cancelled.set(true);status.setText("Cancelling — waiting for worker to exit safely…");});
        status=label("Ready",17);status.setTextColor(Color.rgb(118,222,214));col.addView(status);
        copy=button(col,"Copy report",()->((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("ACR validation report",report)));
        receipt=label("",12);receipt.setTextIsSelectable(true);col.addView(receipt);controls();
    }
    private int dp(int v){return Math.round(v*getResources().getDisplayMetrics().density);}
    private TextView label(String value,int size){TextView t=new TextView(this);t.setText(value);t.setTextSize(size);t.setTextColor(Color.rgb(231,240,245));t.setPadding(0,dp(6),0,dp(8));return t;}
    private Button button(LinearLayout col,String value,Runnable action){Button b=new Button(this);b.setText(value);b.setAllCaps(false);b.setOnClickListener(v->action.run());col.addView(b,new LinearLayout.LayoutParams(-1,-2));return b;}
    private void controls(){synth.setEnabled(!running);select.setEnabled(!running&&syntheticPassed);full.setEnabled(!running&&syntheticPassed&&selected!=null);cancel.setEnabled(running);copy.setEnabled(!running&&!report.isEmpty());}
    private void pick(){
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.setType("*/*");i.addCategory(Intent.CATEGORY_OPENABLE);i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivityForResult(i,PICK);
    }
    @Override protected void onActivityResult(int request,int result,Intent data){super.onActivityResult(request,result,data);if(request==PICK&&result==RESULT_OK&&data!=null){selected=data.getData();source.setText("WAV selected; exact identity checked before processing");controls();}}
    private void progress(String value){runOnUiThread(()->{if(!cancelled.get())status.setText(value);});}
    private void checkCancel()throws IOException{CombinedInput.check(cancelled::get);}
    private void begin(boolean historical){
        if(running||historical&&(!syntheticPassed||selected==null))return;
        running=true;cancelled.set(false);report="";receipt.setText("");controls();
        status.setText("Preparing private reference…");Uri uri=selected;
        new Thread(()->runSession(historical,uri),"acr-chain-controller").start();
    }
    private void runSession(boolean historical,Uri uri){
        Path root=null;Properties p=new Properties();String outcome="FAILED";boolean clean=false;
        try{
            Files.createDirectories(base());root=base().resolve("session-"+UUID.randomUUID());Files.createDirectory(root);
            if(historical){
                // Actual controller heap is an early advisory guard. Every worker independently checks its own heap.
                CombinedMatrix.require(Runtime.getRuntime().maxMemory()>=512L*1024*1024,"Full-song validation requires at least 512 MiB heap; actual "+Runtime.getRuntime().maxMemory());
                InputStream in=getContentResolver().openInputStream(uri);if(in==null)throw new IOException("Cannot open selected file");
                try(in){CombinedInput.copy(in,root,cancelled::get);}
            }else AcrCombinedValidation.generate(root.resolve("source.f64"));
            checkCancel();
            var session=new CombinedMatrix.Session(root,historical,this::runWorker,name->progress("Running "+name+"…"));
            p=session.report;session.run();checkCancel();outcome="PASS";
        }catch(Throwable failure){
            outcome=cancelled.get()?"CANCELLED":"FAILED";
            p.setProperty("failure",failure.getClass().getSimpleName()+": "+String.valueOf(failure.getMessage()));
        }finally{
            // runWorker returns only after the bound job has terminated (or was never started).
            try{if(root!=null)CombinedMatrix.remove(root);clean=root==null||!Files.exists(root);}catch(Throwable cleanup){p.setProperty("cleanupFailure",String.valueOf(cleanup));}
        }
        if(!clean)outcome="FAILED";
        CombinedMatrix.put(p,"scratchCleanup",clean);CombinedMatrix.put(p,"outcome",outcome);
        CombinedMatrix.put(p,"productionApproved",false);CombinedMatrix.put(p,"manufacturer",Build.MANUFACTURER);
        CombinedMatrix.put(p,"model",Build.MODEL);CombinedMatrix.put(p,"android",Build.VERSION.RELEASE);
        CombinedMatrix.put(p,"sdk",Build.VERSION.SDK_INT);CombinedMatrix.put(p,"physicalDeviceAttested",false);
        CombinedMatrix.put(p,"controllerPid",android.os.Process.myPid());CombinedMatrix.put(p,"controllerHeapBytes",Runtime.getRuntime().maxMemory());
        StringBuilder text=new StringBuilder("SonicWorks ACR Chain Lab 0.1\n");
        for(String key:new TreeSet<>(p.stringPropertyNames()))text.append(key).append('=').append(p.getProperty(key).replace("\n","\\n")).append('\n');
        String result=outcome,body=text.toString();
        try{
            Path dst=getFilesDir().toPath().resolve("last-report.txt"),tmp=getFilesDir().toPath().resolve("last-report.tmp");
            Files.write(tmp,body.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            Files.move(tmp,dst,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);
        }catch(IOException e){result="FAILED";body+="reportSaveFailure="+e+"\n";}
        String done=result,visible=body;
        runOnUiThread(()->{
            if(!historical)syntheticPassed=done.equals("PASS");
            report=visible;running=false;receipt.setText(visible);status.setText(done.equals("PASS")?"Validation PASS — scratch deleted":done.equals("CANCELLED")?"Cancelled — scratch deleted":"Validation refused or failed — see report");controls();
        });
    }
    private Properties runWorker(String name,String op,Path input,Path out,int frames,String sha)throws Exception{
        checkCancel();
        CountDownLatch death=new CountDownLatch(1);AtomicBoolean sent=new AtomicBoolean(),abandoned=new AtomicBoolean(),cancelSent=new AtomicBoolean();
        final Messenger[] remote={null};final String[] connectionError={null};final Object lock=new Object();
        ServiceConnection connection=new ServiceConnection(){
            @Override public void onServiceConnected(ComponentName component,IBinder binder){
                synchronized(lock){
                    if(abandoned.get()||!sent.compareAndSet(false,true))return;
                    try{
                        binder.linkToDeath(death::countDown,0); remote[0]=new Messenger(binder);
                        Message m=Message.obtain(null,CombinedWorker.START);Bundle b=new Bundle();
                        b.putString("operation",op);b.putString("input",input.toString());b.putString("output",out.toString());b.putInt("frames",frames);b.putString("sha",sha);m.setData(b);
                        remote[0].send(m);
                    }catch(RemoteException e){connectionError[0]=e.toString();death.countDown();}
                }
            }
            @Override public void onServiceDisconnected(ComponentName c){/* binder death is the completion barrier */}
            @Override public void onBindingDied(ComponentName c){synchronized(lock){if(!sent.get()){connectionError[0]="Binding died before job";death.countDown();}}}
            @Override public void onNullBinding(ComponentName c){synchronized(lock){connectionError[0]="Null worker binding";death.countDown();}}
        };
        boolean bound=bindService(new Intent(this,CombinedWorker.class),connection,Context.BIND_AUTO_CREATE);
        if(!bound)throw new IOException("Cannot bind private worker");
        try{
            long deadline=SystemClock.elapsedRealtime()+30000;
            while(!death.await(200,TimeUnit.MILLISECONDS)){
                synchronized(lock){
                    if(!sent.get()&&SystemClock.elapsedRealtime()>deadline){abandoned.set(true);throw new IOException("Worker connection timed out before starting");}
                    if(cancelled.get()&&remote[0]!=null&&cancelSent.compareAndSet(false,true))
                        try{remote[0].send(Message.obtain(null,CombinedWorker.CANCEL));}catch(RemoteException ignored){}
                }
            }
            synchronized(lock){abandoned.set(true);}
        }finally{unbindService(connection);}
        checkCancel();
        if(connectionError[0]!=null)throw new IOException(connectionError[0]);
        Path fail=out.resolve("FAILED.properties");
        if(Files.exists(fail)){Properties e=CombinedMatrix.read(fail);throw new IOException(e.getProperty("failure")+" (worker heap "+e.getProperty("heapLimitBytes")+")");}
        Path complete=out.resolve("COMPLETE.properties");
        if(!Files.exists(complete))throw new IOException("Worker exited without a complete receipt: "+name);
        Properties p=CombinedMatrix.read(complete);
        CombinedMatrix.require(!Integer.toString(android.os.Process.myPid()).equals(p.getProperty("pid")),"Worker must not be controller");
        return p;
    }
    @Override protected void onDestroy(){cancelled.set(true);super.onDestroy();}
}
