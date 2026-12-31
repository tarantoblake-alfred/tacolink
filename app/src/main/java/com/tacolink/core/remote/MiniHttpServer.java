package com.tacolink.core.remote;

import java.io.BufferedInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.Charset;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * A very small HTTP/1.1 server for the "Edit from your computer" page. Plain Java so it can be tested off the truck.
 *
 * Built to survive what real browsers do:
 *  - browsers open spare connections that send nothing; each gets a short wait and its own thread, so they can't
 *    hold up the real request
 *  - browsers that try https:// first send a TLS handshake; that's answered by closing at once, so they fall back
 *    to http:// straight away instead of hanging
 *  - "GET /ping" answers "tacolink-ok" (used by the head unit's own self-test)
 */
public final class MiniHttpServer {
    private static final Charset UTF8 = Charset.forName("UTF-8");
    public static final int MAX_BODY = 64 * 1024;

    public interface Handler {
        Response handle(Request r) throws Exception;
    }

    public static final class Request {
        public final String method, path, client;
        public final Map<String, String> headers;
        public final byte[] body;
        Request(String method, String path, Map<String, String> headers, byte[] body, String client) {
            this.method = method; this.path = path; this.headers = headers; this.body = body; this.client = client;
        }
        public String header(String lowerName) { String v = headers.get(lowerName); return v == null ? "" : v; }
        public String bodyText() { return new String(body, UTF8); }
    }

    public static final class Response {
        public final int code;
        public final String type;
        public final byte[] body;
        public Response(int code, String type, String body) { this(code, type, body.getBytes(UTF8)); }
        public Response(int code, String type, byte[] body) { this.code = code; this.type = type; this.body = body; }
    }

    private final Handler handler;
    private volatile ServerSocket server;
    private volatile int port = -1;
    private volatile String error = "";
    private ThreadPoolExecutor pool;
    // what the Settings screen shows, so you can tell whether your computer reached the head unit at all
    private volatile long lastVisitAt;
    private volatile String lastVisitFrom = "";
    private volatile int visits;

    public MiniHttpServer(Handler handler) { this.handler = handler; }

    public boolean running() { ServerSocket s = server; return s != null && !s.isClosed(); }
    public int port() { return running() ? port : -1; }
    public String error() { return error; }
    public long lastVisitAt() { return lastVisitAt; }
    public String lastVisitFrom() { return lastVisitFrom; }
    public int visits() { return visits; }

    /** Listens on every network on the first free port of those given. Returns the port, or -1 (see error()). */
    public synchronized int start(int... ports) {
        if (running()) return port;
        error = "";
        for (int p : ports) {
            ServerSocket ss = null;
            try {
                ss = new ServerSocket();
                ss.setReuseAddress(true);
                ss.bind(new InetSocketAddress(p), 50);   // all addresses (0.0.0.0 / ::)
                server = ss;
                port = ss.getLocalPort();
                pool = new ThreadPoolExecutor(0, 96, 30, TimeUnit.SECONDS, new SynchronousQueue<Runnable>());
                final ServerSocket fss = ss;
                final ThreadPoolExecutor fpool = pool;
                Thread t = new Thread(new Runnable() { public void run() { acceptLoop(fss, fpool); } }, "remote-edit-" + port);
                t.setDaemon(true);
                t.start();
                return port;
            } catch (Exception e) {
                error = "port " + p + ": " + e.getMessage();
                try { if (ss != null) ss.close(); } catch (Exception e2) { }
            }
        }
        server = null;
        port = -1;
        return -1;
    }

    public synchronized void stop() {
        try { if (server != null) server.close(); } catch (Exception e) { }
        server = null;
        port = -1;
        if (pool != null) pool.shutdown();
        pool = null;
    }

    private void acceptLoop(ServerSocket ss, ThreadPoolExecutor p) {
        while (!ss.isClosed()) {
            final Socket s;
            try {
                s = ss.accept();
            } catch (Exception e) {
                if (ss.isClosed()) break;
                try { Thread.sleep(50); } catch (InterruptedException ie) { break; }
                continue;
            }
            try {
                p.execute(new Runnable() { public void run() { handle(s); } });
            } catch (RejectedExecutionException e) {
                close(s);   // far too many at once
            }
        }
    }

    private void handle(Socket s) {
        try {
            s.setTcpNoDelay(true);
            s.setSoTimeout(6000);   // spare connections that never send anything give up after this
            InputStream in = new BufferedInputStream(s.getInputStream());
            OutputStream out = s.getOutputStream();
            in.mark(1);
            int first = in.read();
            if (first < 0) return;
            if (first == 0x16) return;   // TLS handshake (https://): close so the browser falls back to http://
            in.reset();
            String head = readHead(in);
            if (head == null) return;
            String[] lines = head.split("\r\n");
            String[] req = lines[0].split(" ");
            if (req.length < 2) { write(out, new Response(400, "text/plain", "Bad request"), false); return; }
            String method = req[0].toUpperCase(Locale.US), path = req[1];
            int q = path.indexOf('?');
            if (q >= 0) path = path.substring(0, q);
            if (path.startsWith("http://") || path.startsWith("https://")) {   // absolute form
                int sl = path.indexOf('/', path.indexOf("//") + 2);
                path = sl < 0 ? "/" : path.substring(sl);
            }
            Map<String, String> headers = new HashMap<String, String>();
            for (int i = 1; i < lines.length; i++) {
                int c = lines[i].indexOf(':');
                if (c > 0) headers.put(lines[i].substring(0, c).trim().toLowerCase(Locale.US), lines[i].substring(c + 1).trim());
            }
            int len = 0;
            try { len = Integer.parseInt(headers.containsKey("content-length") ? headers.get("content-length") : "0"); } catch (NumberFormatException e) { }
            if (len < 0 || len > MAX_BODY) { write(out, new Response(413, "text/plain", "Too large"), false); return; }
            if ("100-continue".equalsIgnoreCase(headers.get("expect"))) { out.write("HTTP/1.1 100 Continue\r\n\r\n".getBytes(UTF8)); out.flush(); }
            byte[] body = new byte[len];
            int got = 0;
            while (got < len) { int n = in.read(body, got, len - got); if (n < 0) break; got += n; }
            if (got < len) return;

            String client = s.getInetAddress() == null ? "" : s.getInetAddress().getHostAddress();
            boolean headOnly = method.equals("HEAD");
            Response r;
            if (path.equals("/ping")) {
                r = new Response(200, "text/plain", "tacolink-ok");
            } else if (path.equals("/favicon.ico")) {
                r = new Response(204, "image/x-icon", new byte[0]);
            } else {
                if (!s.getInetAddress().isLoopbackAddress()) { lastVisitAt = System.currentTimeMillis(); lastVisitFrom = client; visits++; }
                try {
                    r = handler.handle(new Request(headOnly ? "GET" : method, path, headers, body, client));
                } catch (Exception e) {
                    r = new Response(500, "application/json", "{\"error\":\"Something went wrong on the head unit.\"}");
                }
                if (r == null) r = new Response(404, "text/plain", "Not found");
            }
            write(out, r, headOnly);
        } catch (SocketTimeoutException e) {
            // idle spare connection
        } catch (Exception e) {
            // client went away
        } finally {
            close(s);
        }
    }

    private static String readHead(InputStream in) throws Exception {
        StringBuilder b = new StringBuilder();
        int c;
        while ((c = in.read()) >= 0) {
            if (c == '\r') continue;          // accept \r\n and bare \n line endings alike
            b.append((char) c);               // request lines and headers are ASCII
            if (b.length() > 16384) return null;
            int n = b.length();
            if (c == '\n' && n >= 2 && b.charAt(n - 2) == '\n') return b.toString().trim().replace("\n", "\r\n");
            if (c == '\n' && n == 1) b.setLength(0);   // stray blank line before the request
        }
        return null;
    }

    private static String reason(int code) {
        switch (code) {
            case 200: return "OK";
            case 204: return "No Content";
            case 400: return "Bad Request";
            case 403: return "Forbidden";
            case 404: return "Not Found";
            case 413: return "Payload Too Large";
            default: return "Error";
        }
    }

    private static void write(OutputStream out, Response r, boolean headOnly) throws Exception {
        StringBuilder h = new StringBuilder();
        h.append("HTTP/1.1 ").append(r.code).append(' ').append(reason(r.code)).append("\r\n");
        h.append("Content-Type: ").append(r.type).append("\r\n");
        h.append("Content-Length: ").append(r.body.length).append("\r\n");
        h.append("Cache-Control: no-store\r\nX-Content-Type-Options: nosniff\r\nX-Frame-Options: DENY\r\n");
        h.append("Referrer-Policy: no-referrer\r\nConnection: close\r\n\r\n");
        out.write(h.toString().getBytes(UTF8));
        if (!headOnly) out.write(r.body);
        out.flush();
    }

    private static void close(Socket s) {
        try { s.close(); } catch (Exception e) { }
    }
}
