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
        byte[] body;
        Result(boolean ok, String message) { this.ok = ok; this.message = message; }
    }

    private final String host;
    private final String path;   // e.g. printers/Nama-Printer or ipp/print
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
        attr(out, 0x42, "requesting-user-name", "Cetak");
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
            if (status <= 0x00ff) {
                Result ok = new Result(true, "OK");
                ok.body = body;
                return ok;
            }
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

    /** Get-Printer-Attributes; reports the real printer state, not just reachability.
     *  A CUPS queue answers even when the physical printer is off, with
     *  printer-state=stopped and a state message like "Printer not found". */
    public Result checkPrinter() {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            out.write(header(0x000B));
            attr(out, 0x44, "requested-attributes", "printer-state");
            attr(out, 0x44, "", "printer-state-reasons");
            attr(out, 0x44, "", "printer-state-message");
            attr(out, 0x44, "", "printer-is-accepting-jobs");
            out.write(0x03);
            Result r = post(out.toByteArray(), null);
            if (!r.ok || r.body == null) return r;
            java.util.Map<String, String> attrs = parseAttributes(r.body);
            int state = -1;
            try { state = Integer.parseInt(attrs.getOrDefault("printer-state", "-1")); }
            catch (Exception ignored) {}
            String reasons = attrs.getOrDefault("printer-state-reasons", "");
            String msg = attrs.getOrDefault("printer-state-message", "").trim();
            boolean accepting = !"0".equals(attrs.getOrDefault("printer-is-accepting-jobs", "1"));
            if (state == 5 || reasons.contains("offline") || reasons.contains("paused")) {
                // Translate the server's raw state message into a friendly,
                // generic one (it often embeds the printer model name).
                String lower = (msg + " " + reasons).toLowerCase();
                String detail;
                if (lower.contains("not found") || lower.contains("offline")
                        || lower.contains("not responding") || lower.contains("unreachable"))
                    detail = "printer tidak ditemukan, mungkin mati atau belum tersambung";
                else if (lower.contains("paused"))
                    detail = "antrean dijeda";
                else if (lower.contains("paper"))
                    detail = "cek kertas printer";
                else if (lower.contains("cover") || lower.contains("door"))
                    detail = "penutup printer terbuka";
                else if (lower.contains("jam"))
                    detail = "kertas macet";
                else
                    detail = "cek printer dan antreannya";
                return new Result(false, "Printer offline/berhenti: " + detail);
            }
            if (!accepting) return new Result(false, "Printer tidak menerima job saat ini");
            if (state == 4) return new Result(true, "Printer sedang mencetak");
            return new Result(true, "Printer siap");
        } catch (Exception e) {
            return new Result(false, String.valueOf(e.getMessage()));
        }
    }

    private static java.util.Map<String, String> parseAttributes(byte[] body) {
        java.util.Map<String, String> map = new java.util.HashMap<>();
        int i = 8; // version(2) status(2) request-id(4)
        String currentName = null;
        while (i < body.length) {
            int tag = body[i++] & 0xff;
            if (tag == 0x03) break;                 // end of attributes
            if (tag <= 0x0f) continue;              // delimiter tag
            if (i + 2 > body.length) break;
            int nameLen = ((body[i] & 0xff) << 8) | (body[i + 1] & 0xff); i += 2;
            if (i + nameLen + 2 > body.length) break;
            if (nameLen > 0) currentName = new String(body, i, nameLen, StandardCharsets.UTF_8);
            i += nameLen;
            int valLen = ((body[i] & 0xff) << 8) | (body[i + 1] & 0xff); i += 2;
            if (i + valLen > body.length) break;
            String value;
            if ((tag == 0x21 || tag == 0x23) && valLen == 4) {       // integer / enum
                int v = ((body[i] & 0xff) << 24) | ((body[i + 1] & 0xff) << 16)
                        | ((body[i + 2] & 0xff) << 8) | (body[i + 3] & 0xff);
                value = String.valueOf(v);
            } else if (tag == 0x22 && valLen == 1) {                  // boolean
                value = String.valueOf(body[i] & 0xff);
            } else {
                value = new String(body, i, valLen, StandardCharsets.UTF_8);
            }
            i += valLen;
            if (currentName != null) {
                String prev = map.get(currentName);
                map.put(currentName, prev == null ? value : prev + "," + value);
            }
        }
        return map;
    }
}
