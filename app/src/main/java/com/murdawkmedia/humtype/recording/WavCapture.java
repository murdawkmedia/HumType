package com.murdawkmedia.humtype.recording;
import java.io.*;
import java.nio.charset.StandardCharsets;
/** Bounded PCM16 mono/16k capture. Header is checkpointed for crash recovery. */
public final class WavCapture implements AutoCloseable {
  public static final long MAX_BYTES = 16000L * 2 * 600;
  private final RandomAccessFile file;
  private final long limit;
  private long bytes;
  public WavCapture(File path, long limit) throws IOException {
    if (limit < 2 || limit > MAX_BYTES || (limit & 1) != 0)
      throw new IOException("Invalid audio ceiling");
    this.limit = limit;
    file = new RandomAccessFile(path, "rw");
    file.setLength(0);
    header(file, 0);
  }
  public void append(byte[] pcm, int count) throws IOException {
    if (count < 0 || count > pcm.length || (count & 1) != 0)
      throw new IOException("Incomplete PCM sample");
    int n = (int) Math.min(count, limit - bytes);
    file.seek(44 + bytes);
    file.write(pcm, 0, n);
    bytes += n;
    header(file, bytes);
  }
  public long bytes() {
    return bytes;
  }
  public void close() throws IOException {
    try {
      header(file, bytes);
      file.getFD().sync();
    } finally {
      file.close();
    }
  }
  public static void recover(File path) throws IOException {
    try (RandomAccessFile f = new RandomAccessFile(path, "rw")) {
      if (f.length() < 44 || f.length() > 44 + MAX_BYTES)
        throw new IOException("Unsupported recording length");
      byte[] tag = new byte[4];
      f.readFully(tag);
      if (!new String(tag, StandardCharsets.US_ASCII).equals("RIFF"))
        throw new IOException("Invalid WAV");
      f.seek(8);
      f.readFully(tag);
      if (!new String(tag, StandardCharsets.US_ASCII).equals("WAVE"))
        throw new IOException("Invalid WAV");
      long n = (f.length() - 44) & ~1L;
      f.setLength(44 + n);
      header(f, n);
      f.getFD().sync();
    }
  }
  private static void header(RandomAccessFile f, long bytes) throws IOException {
    f.seek(0);
    f.writeBytes("RIFF");
    le32(f, 36 + bytes);
    f.writeBytes("WAVEfmt ");
    le32(f, 16);
    le16(f, 1);
    le16(f, 1);
    le32(f, 16000);
    le32(f, 32000);
    le16(f, 2);
    le16(f, 16);
    f.writeBytes("data");
    le32(f, bytes);
  }
  private static void le16(RandomAccessFile f, int n) throws IOException {
    f.writeShort(Short.reverseBytes((short) n));
  }
  private static void le32(RandomAccessFile f, long n) throws IOException {
    f.writeInt(Integer.reverseBytes((int) n));
  }
}
