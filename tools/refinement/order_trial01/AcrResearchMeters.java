package com.sonicworks.studio.acr;
import java.nio.file.*;
import java.util.Locale;
/** Read-only measurement adapter; no changes to protected code. */
public class AcrResearchMeters {
 public static void main(String[] args)throws Exception{
  for(String path:args){Path p=Path.of(path);int frames=(int)(Files.size(p)/16);
   try(var s=new AcrArtHarness.Disk(p,frames,false,false)){
    System.out.printf(Locale.ROOT,"%s\t%.12f\t%.12f%n",path,AcrReference.loudness(s),AcrReference.peak(s));
   }
  }
 }
}
