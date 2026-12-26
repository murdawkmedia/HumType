package com.murdawkmedia.humtype.recording;
import java.io.*;
import java.nio.file.*;
public final class WavCaptureTest {
 public static void main(String[] args) throws Exception {
  File f=Files.createTempFile("generated-pcm-", ".wav").toFile();
  try {
   try(WavCapture w=new WavCapture(f,8)) { w.append(new byte[]{0,1,2,3},4); if(w.bytes()!=4)throw new AssertionError("lost opening frames"); w.append(new byte[8],8); if(w.bytes()!=8)throw new AssertionError("ceiling exceeded"); }
   try(RandomAccessFile r=new RandomAccessFile(f,"r")) {if(r.length()!=52)throw new AssertionError("length");r.seek(40);if(Integer.reverseBytes(r.readInt())!=8)throw new AssertionError("header");}
   try(RandomAccessFile r=new RandomAccessFile(f,"rw")){r.seek(r.length());r.write(new byte[]{3,4,5});}
   WavCapture.recover(f); if(f.length()!=54)throw new AssertionError("partial sample not trimmed");
   try(RandomAccessFile r=new RandomAccessFile(f,"r")){r.seek(40);if(Integer.reverseBytes(r.readInt())!=10)throw new AssertionError("recovery truncated frames");}
   boolean rejected=false;try(WavCapture w=new WavCapture(f,8)){w.append(new byte[3],3);}catch(IOException e){rejected=true;}if(!rejected)throw new AssertionError("odd PCM accepted");
   System.out.println("WavCaptureTest: PASS (first frames, ceiling, finalized length, interrupted recovery, malformed sample)");
  } finally {f.delete();}
 }
}
