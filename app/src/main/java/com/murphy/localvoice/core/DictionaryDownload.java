package com.murphy.localvoice.core;

import java.io.*;
import java.net.*;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.util.Base64;
import javax.net.ssl.*;

/** Fetches a dictionary file over HTTPS. Errors never contain the link, which is private. */
public final class DictionaryDownload {
  static final int LIMIT = 256 * 1024;
  private static final class Refused extends IOException {
    Refused(String reason) {
      super(reason);
    }
  }
  private DictionaryDownload() {}

  public static boolean isValid(String link) {
    try {
      URI uri = new URI(link);
      return "https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null
          && uri.getUserInfo() == null && uri.getFragment() == null;
    } catch (URISyntaxException invalid) {
      return false;
    }
  }

  /** The file's text, after checking it is a dictionary. An empty password sends none. */
  public static String fetch(String link, String password) throws IOException {
    if (!isValid(link))
      throw new Refused("Not an https link");
    HttpsURLConnection connection = (HttpsURLConnection) new URL(link).openConnection();
    try {
      connection.setInstanceFollowRedirects(false);
      connection.setUseCaches(false);
      connection.setConnectTimeout(15_000);
      connection.setReadTimeout(15_000);
      connection.setRequestProperty("User-Agent", "LocalVoiceAndroid/1");
      if (!password.isEmpty())
        connection.setRequestProperty("Authorization", "Basic " + Base64.getEncoder().encodeToString(
            ("localvoice:" + password).getBytes(StandardCharsets.UTF_8)));
      int status = connection.getResponseCode();
      if (status == 401)
        throw new Refused(password.isEmpty() ? "It needs a password" : "Wrong password");
      if (status == 429)
        throw new Refused("Too many wrong passwords. Try again in 10 minutes");
      if (status != 200)
        throw new Refused("HTTP " + status);
      try (InputStream in = connection.getInputStream()) {
        return check(in.readNBytes(LIMIT + 1));
      }
    } catch (UnknownHostException | SocketTimeoutException | ConnectException offline) {
      throw new Refused("Cannot reach the computer");
    } catch (Refused refused) {
      throw refused;
    } catch (SSLException untrusted) {
      throw new Refused("Secure connection failed");
    } catch (IOException other) {
      throw new Refused("Connection failed"); // Its own message may quote the link.
    } finally {
      connection.disconnect();
    }
  }

  static String check(byte[] bytes) throws IOException {
    if (bytes.length > LIMIT)
      throw new Refused("File is too large");
    try {
      String text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
      PersonalDictionary.fromJson(text);
      return text;
    } catch (CharacterCodingException | IllegalArgumentException invalid) {
      throw new Refused("Not a dictionary file");
    }
  }
}
