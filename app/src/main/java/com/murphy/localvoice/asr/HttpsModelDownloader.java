package com.murphy.localvoice.asr;

import javax.net.ssl.HttpsURLConnection;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URL;

/** HTTPS only, system certificate/hostname checks, bounded redirects and socket waits. */
final class HttpsModelDownloader implements ModelStore.Downloader {
    @Override public ModelStore.Source open(ModelManifest.Asset asset) throws IOException {
        URL url = new URL(asset.url);
        for (int redirects = 0; redirects <= 5; redirects++) {
            HttpsURLConnection connection = (HttpsURLConnection) url.openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(20000);
            connection.setReadTimeout(30000);
            connection.setRequestProperty("Accept-Encoding", "identity");
            connection.setRequestProperty("User-Agent", "LocalVoiceAndroid/1 model-setup");
            try {
                int status = connection.getResponseCode();
                if (status == 301 || status == 302 || status == 303 || status == 307 || status == 308) {
                    String location = connection.getHeaderField("Location");
                    URL next;
                    try { next = new URL(url, location); } catch (Exception e) { throw new IOException("Invalid model download redirect", e); }
                    if (!isAllowedRedirect(url.toString(), next.toString())) throw new IOException("Model download redirect must remain HTTPS");
                    connection.disconnect(); url = next; continue;
                }
                if (status != 200) throw new IOException("Model download returned HTTP " + status);
                String encoding = connection.getHeaderField("Content-Encoding");
                if (encoding != null && !encoding.equalsIgnoreCase("identity")) throw new IOException("Unexpected model download encoding");
                long length = connection.getContentLengthLong();
                if (length != -1 && length != asset.size) throw new IOException("Unexpected model download length");
                InputStream stream = connection.getInputStream();
                return new ModelStore.Source() {
                    @Override public long length() { return length; }
                    @Override public InputStream stream() { return stream; }
                    @Override public void close() throws IOException { try { stream.close(); } finally { connection.disconnect(); } }
                };
            } catch (IOException | RuntimeException failure) { connection.disconnect(); throw failure; }
        }
        throw new IOException("Too many model download redirects");
    }
    static boolean isAllowedRedirect(String from, String to) {
        try {
            URI source = URI.create(from); URI destination = URI.create(to);
            return "https".equals(source.getScheme()) && "https".equals(destination.getScheme())
                    && destination.getHost() != null && destination.getUserInfo() == null && destination.getFragment() == null;
        } catch (RuntimeException bad) { return false; }
    }
}
