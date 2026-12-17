package com.sonicworks.studio;
import java.util.Locale;

/** Local report metadata, never a network request. */
final class ReportIdentity {
    static final String VERSION="1.3.0-astra-performance2-trial1";
    static String header(String name,String hash,AudioEngine.Audio a,AudioEngine.Edit e){
        String title=name==null?"Unknown":name.replace('\r',' ').replace('\n',' ');
        String key=hash==null||hash.isEmpty()?"unavailable":hash.substring(0,Math.min(12,hash.length()));
        String text=String.format(Locale.US,"SONICWORKS STUDIO %s\nRecording: %s\nSource ID: %s\nSource: %.2f s | %d Hz | %s",VERSION,title,key,a.seconds(),a.rate(),a.channels()==2?"stereo":"mono");
        if(e==null)return text+"\nSource analysis (not rendered)";
        return text+String.format(Locale.US,"\nSelected: %.2f–%.2f s | duration %.2f s\nMode: %s | strength %.0f%% | target %.1f LUFS | ceiling %.1f dBTP\nManual settings: gain %+.2f dB; shelves %+.2f/%+.2f dB; fades %.2f/%.2f s; bells %.0f Hz %+.2f dB Q%.2f / %.0f Hz %+.2f dB Q%.2f / %.0f Hz %+.2f dB Q%.2f",e.start()/(double)a.rate(),e.end()/(double)a.rate(),(e.end()-e.start())/(double)a.rate(),e.mode(),e.strength()*100,e.target(),e.ceiling(),e.gain(),e.bass(),e.treble(),e.fadeIn(),e.fadeOut(),e.bellHz(),e.bellDb(),e.bellQ(),e.bell2Hz(),e.bell2Db(),e.bell2Q(),e.bell3Hz(),e.bell3Db(),e.bell3Q());
    }
}
