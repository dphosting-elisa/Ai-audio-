package com.sonicworks.studio.acr;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.function.*;

/** Synthetic application validation only; no modification of protected processing. */
final class ValidationRun {
    static final int FRAMES = 768137;
    static final long BYTES = 16L * FRAMES;
    static final String[] FILES = {"synth.f64","synth_py_I.f64","synth_py_K.f64"};
    static final String[] HASHES = {
        "07a17753fb77d88566fb34febb859dc30e29940f825b947a3b7abe487959e7c3",
        "7f3e1f5612bf76cf4755a2783c7359201b66b38cf0491600e77501bda457560b",
        "ff6ec97a61dd49c2472ab94ae78ad99acba9d7438f8d4a608c0044f77a54a174"};
    static final String[] METRICS = {"referenceLufs","valveGainDb","tapeGainDb","commonGainDb",
        "referencePeakDb","valveMatchedPeakDb","tapeMatchedPeakDb"};
    static final double[] EXPECTED = {-4.686941989494275,1.3049437145298306,2.651942120843059,
        -2.039015065231289,1.0290150652312888,-1.258811092732174,-1.7514296414532944};
    interface Asset { InputStream open(String name) throws IOException; }
    private static void require(boolean ok,String msg) throws IOException { if(!ok) throw new IOException(msg); }
    private static void check(BooleanSupplier cancelled) throws InterruptedIOException {
        if(cancelled.getAsBoolean() || Thread.currentThread().isInterrupted())
            throw new InterruptedIOException("Validation cancelled");
    }
    static void remove(Path root) throws IOException {
        if(!Files.exists(root,LinkOption.NOFOLLOW_LINKS)) return;
        try(var paths=Files.walk(root)) {
            for(Path p:paths.sorted(Comparator.reverseOrder()).toArray(Path[]::new)) Files.delete(p);
        }
    }
    static String validate(Path root,Asset asset,Consumer<String> progress,BooleanSupplier cancelled) throws Exception {
        require(!Files.exists(root,LinkOption.NOFOLLOW_LINKS),"Scratch directory must be new");
        require(root.getParent().toFile().getUsableSpace()>=5*BYTES+64L*1024*1024,"Insufficient scratch space (128 MB required)");
        Files.createDirectory(root);
        StringBuilder report=new StringBuilder("schema=acr-synthetic-app-v1\nframes="+FRAMES+"\nrate=48000\nchannels=2\n");
        String[] previous=null;
        try {
            progress.accept("Verifying the exact synthetic reference…");
            for(int i=0;i<FILES.length;i++){
                check(cancelled);
                Path dest=root.resolve(FILES[i]);
                try(InputStream in=asset.open(FILES[i]); OutputStream out=Files.newOutputStream(dest,StandardOpenOption.CREATE_NEW)) {
                    byte[] buffer=new byte[65536]; long total=0;
                    for(int n;(n=in.read(buffer))!=-1;){
                        check(cancelled);total+=n;
                        require(total<=BYTES,"Oversized fixture");
                        out.write(buffer,0,n);
                    }
                    require(total==BYTES,"Incomplete fixture");
                }
                AcrArtHarness.scan(dest,FRAMES,HASHES[i]);
                report.append(FILES[i]).append(".sha256=").append(HASHES[i]).append('\n');
            }
            Path source=root.resolve(FILES[0]);
            for(int run=1;run<=2;run++){
                check(cancelled);
                progress.accept("Rendering and checking both profiles ("+run+"/2)…");
                Path dest=root.resolve("run"+run);
                AcrArtHarness.render(source,dest,48000,2,FRAMES,HASHES[0],false);
                check(cancelled);
                Properties p=new Properties();
                try(InputStream in=Files.newInputStream(dest.resolve("COMPLETE.properties"))){p.load(in);}
                require(Integer.toString(FRAMES).equals(p.getProperty("frames")) && "48000".equals(p.getProperty("rate"))
                        && "2".equals(p.getProperty("channels")) && HASHES[0].equals(p.getProperty("sourceSha256")),"Receipt metadata mismatch");
                long used=Long.parseLong(p.getProperty("sampledUsedHeapBytes")), limit=Long.parseLong(p.getProperty("heapLimitBytes")),
                     elapsed=Long.parseLong(p.getProperty("elapsedMs"));
                require(used>0 && used<=limit && elapsed>0,"Invalid resource measurements");
                String prefix="run"+run+".";
                for(String key:new String[]{"vm","vmVersion","arch","elapsedMs","sampledUsedHeapBytes","heapLimitBytes"})
                    report.append(prefix).append(key).append('=').append(p.getProperty(key)).append('\n');
                for(int m=0;m<METRICS.length;m++){
                    double v=Double.parseDouble(p.getProperty(METRICS[m]));
                    require(Double.isFinite(v)&&Math.abs(v-EXPECTED[m])<=1e-9,"Metric mismatch: "+METRICS[m]);
                    report.append(prefix).append(METRICS[m]).append('=').append(v).append('\n');
                }
                String[] hashes=new String[2];
                for(int i=0;i<2;i++) {
                    check(cancelled);
                    String profile=i==0?"valve":"tape";
                    var e=AcrFloat64Check.compare(root.resolve(FILES[i+1]),dest.resolve(profile+".f64"),FRAMES,HASHES[i+1]);
                    require(e.passes(),"Float64 parity failure: "+profile+" "+e);
                    require(e.candidateSha256().equals(p.getProperty(profile+"Sha256")),"Capture SHA mismatch");
                    require(e.frames()==FRAMES,"Comparison frame count mismatch");
                    hashes[i]=e.candidateSha256();
                    String k=prefix+profile+".";
                    report.append(k).append("sha256=").append(hashes[i]).append('\n')
                        .append(k).append("maxAbs=").append(e.maxAbs()).append('\n')
                        .append(k).append("rms=").append(e.rms()).append('\n')
                        .append(k).append("boundaryMax=").append(e.boundaryMax()).append('\n')
                        .append(k).append("maxFrame=").append(e.maxFrame()).append('\n')
                        .append(k).append("maxChannel=").append(e.maxChannel()).append('\n')
                        .append(k).append("nonzero=").append(e.nonzero()).append('\n');
                }
                require(previous==null || Arrays.equals(previous,hashes),"Repeated outputs are not byte-identical");
                previous=hashes;
                remove(dest);
            }
            report.append("repeatByteIdentical=true\n");
            check(cancelled);
            progress.accept("Testing cancellation and scratch cleanup…");
            Path probe=root.resolve("cancel-probe");
            boolean interrupted=false;
            try { AcrArtHarness.render(source,probe,48000,2,FRAMES,HASHES[0],true); }
            catch(InterruptedIOException expected){
                Thread.interrupted();
                check(cancelled);
                interrupted=true;
            }
            require(interrupted&&!Files.exists(probe,LinkOption.NOFOLLOW_LINKS),"Cancellation probe failed");
            report.append("cancellationProbe=true\n");
            check(cancelled);
        } finally { remove(root); }
        check(cancelled);
        return report.append("scratchCleanup=true\nsyntheticNumericalParity=PASS\nproductionApproved=false\n").toString();
    }
}
