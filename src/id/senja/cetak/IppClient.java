package id.senja.cetak;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** Minimal IPP client for sending a PDF print job to a CUPS queue. */
public class IppClient {

    public static class Result {
        public boolean ok;
        public String message;
        Result(boolean ok, String message) { this.ok = ok; this.message = message; }
    }

    private final String host;
    private final String path;   // e.g. printers/Epson-L3210 or ipp/print
    private final int port;
    private final boolean tls;

    public IppClient(String host, String queue, int port, boolean tls) {
        this.host = host;
        String q = queue == null ? "" : queue.trim();
        while (q.startsWith("/")) q = q.substring(1);
        if (q.isEmpty()) q = "ipp/print";
        this.path = q.contains("/") ? q : "printers/" + q;
        this.port = port > 0 ? port : (tls ? 443 : 631);
        this.tls = tls;
    }

    private static void attr(ByteArrayOutputStream out, int tag, String name, String value) throws Exception {
        byte[] n = name.getBytes(StandardCharsets.UTF_8);
        byte[] v = value.getBytes(StandardCharsets.UTF_8);
        out.write(tag);
        out.write((n.length >> 8) & 0xff); out.write(n.length & 0xff);
        out.write(n);
        out.write((v.length >> 8) & 0xff); out.write(v.length & 0xff);
        out.write(v);
    }

    private static void attrInt(ByteArrayOutputStream out, int tag, String name, int value) throws Exception {
        byte[] n = name.getBytes(StandardCharsets.UTF_8);
        out.write(tag);
        out.write((n.length >> 8) & 0xff); out.write(n.length & 0xff);
        out.write(n);
        out.write(0); out.write(4);
        out.write((value >> 24) & 0xff); out.write((value >> 16) & 0xff);
        out.write((value >> 8) & 0xff); out.write(value & 0xff);
    }

    private byte[] header(int operation) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(2); out.write(0);                       // IPP 2.0
        out.write((operation >> 8) & 0xff); out.write(operation & 0xff);
        out.write(0); out.write(0); out.write(0); out.write(1); // request id
        out.write(0x01);                                   // operation attributes
        attr(out, 0x47, "attributes-charset", "utf-8");
        attr(out, 0x48, "attributes-natural-language", "id");
        attr(out, 0x45, "printer-uri", (tls ? "ipps://" : "ipp://") + host + ":" + port + "/" + path);
        attr(out, 0x42, "requesting-user-name", "Muhammad");
        return out.toByteArray();
    }

    private Result post(byte[] ippHeader, File document) {
        HttpURLConnection conn = null;
        try {
            URL url = new URL((tls ? "https://" : "http://") + host + ":" + port + "/" + path);
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(60000);
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/ipp");
            long total = ippHeader.length + (document != null ? document.length() : 0);
            conn.setFixedLengthStreamingMode(total);
            OutputStream os = conn.getOutputStream();
            os.write(ippHeader);
            if (document != null) {
                FileInputStream in = new FileInputStream(document);
                byte[] buf = new byte[65536];
                int r;
                while ((r = in.read(buf)) > 0) os.write(buf, 0, r);
                in.close();
            }
            os.flush();
            os.close();
            int http = conn.getResponseCode();
            InputStream is = http >= 400 ? conn.getErrorStream() : conn.getInputStream();
            ByteArrayOutputStream resp = new ByteArrayOutputStream();
            if (is != null) {
                byte[] buf = new byte[8192];
                int r;
                while ((r = is.read(buf)) > 0) resp.write(buf, 0, r);
                is.close();
            }
            byte[] body = resp.toByteArray();
            if (http != 200) return new Result(false, "Printer menolak (HTTP " + http + ")");
            if (body.length < 4) return new Result(false, "Respons printer kosong");
            int status = ((body[2] & 0xff) << 8) | (body[3] & 0xff);
            if (status <= 0x00ff) return new Result(true, "OK");
            return new Result(false, "IPP error 0x" + Integer.toHexString(status));
        } catch (Exception e) {
            String m = e.getMessage();
            return new Result(false, "Tidak bisa menghubungi printer di " + host + ":" + port
                    + ". Pastikan HP dan printer berada di jaringan yang sama dan printer menyala."
                    + (m != null ? " (" + m + ")" : ""));
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    /** Print-Job with a PDF document, A4, color. */
    public Result printPdf(File pdf, String jobName, int copies) {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            out.write(header(0x0002));
            attr(out, 0x42, "job-name", jobName != null ? jobName : "Cetak");
            attr(out, 0x49, "document-format", "application/pdf");
            out.write(0x02); // job attributes
            attr(out, 0x44, "media", "iso_a4_210x297mm");
            attr(out, 0x44, "print-color-mode", "color");
            attrInt(out, 0x21, "copies", Math.max(1, copies));
            out.write(0x03); // end of attributes
            return post(out.toByteArray(), pdf);
        } catch (Exception e) {
            return new Result(false, String.valueOf(e.getMessage()));
        }
    }

    /** Get-Printer-Attributes, used as a reachability/status check. */
    public Result checkPrinter() {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            out.write(header(0x000B));
            attr(out, 0x44, "requested-attributes", "printer-state");
            attr(out, 0x44, "", "printer-is-accepting-jobs");
            out.write(0x03);
            Result r = post(out.toByteArray(), null);
            if (r.ok) r.message = "Printer siap";
            return r;
        } catch (Exception e) {
            return new Result(false, String.valueOf(e.getMessage()));
        }
    }
}
