package dev.camferry.camera;

import java.io.*;
import java.net.*;
import java.util.*;
import java.util.regex.*;
import java.util.concurrent.*;

/** A session only serves records in its DCIM snapshot. No request path reaches the filesystem. */
final class CardServer extends Thread {
    private final ServerSocket server;
    private final Runnable onTransfer;
    private final Map<String,File> files = new LinkedHashMap<String,File>();
    final Pairing pairing;
    volatile long lastUse=System.nanoTime();
    volatile long transferred, expected;
    volatile boolean downloading;
    volatile String phone;
    volatile int originals;
    volatile int jpg, raw;
    private volatile byte[] index;
    volatile String state = "Reading card";
    private final File root;
    // Leave a worker for pairing and status even while two files are being read.
    private final ThreadPoolExecutor workers = new ThreadPoolExecutor(
        3,3,0L,TimeUnit.MILLISECONDS,new ArrayBlockingQueue<Runnable>(4));
    private final Semaphore reads = new Semaphore(2);
    private final Set<Socket> clients = new HashSet<Socket>();
    private int fullReads;
    private static final Pattern RANGE = Pattern.compile("bytes=([0-9]+)-([0-9]*)");
    private static final Pattern PHOTO = Pattern.compile("(?i)[A-Z0-9_-]{1,64}\\.(ARW|JPE?G)");

    CardServer(File root, Pairing pairing, int port, Runnable onTransfer) throws IOException {
        this.onTransfer=onTransfer;
        this.pairing=pairing;
        this.root = root;
        server = new ServerSocket();
        server.setReuseAddress(true);
        server.bind(new InetSocketAddress(InetAddress.getByName("0.0.0.0"),port),8);
    }
    void scan() throws IOException {
        StringBuilder json = new StringBuilder("{\"files\":[");
        File dcim = new File(root,"DCIM").getCanonicalFile();
        if (!root.getCanonicalFile().equals(dcim.getParentFile())) throw new IOException("Invalid DCIM");
        File[] folders = dcim.listFiles();
        if (folders == null) throw new IOException("Cannot read DCIM");
        for (File dir : folders) {
            if (!dir.getName().matches("[0-9]{3}[A-Za-z0-9_]{5}") || !dir.equals(dir.getCanonicalFile())) continue;
            if (server.isClosed()) return;
            state = "Reading "+dir.getName();
            File[] entries = dir.listFiles();
            if (entries == null) continue;
            for (File f : entries) {
                if (server.isClosed()) return;
                String name = f.getName();
                if (!PHOTO.matcher(name).matches() || !f.isFile() || !f.equals(f.getCanonicalFile()) || f.length()==0) continue;
                String path = "DCIM/"+dir.getName()+"/"+name;
                if (!files.isEmpty()) json.append(',');
                files.put("files/"+path,f);
                if (name.toUpperCase(Locale.US).endsWith(".ARW")) raw++; else jpg++;
                json.append("{\"path\":\"").append(path).append("\",\"size\":").append(f.length())
                    .append(",\"modified\":").append(f.lastModified()).append('}');
            }
        }
        index = json.append("]}").toString().getBytes("UTF-8");
        state = files.size()+" photos";
    }
    int count() { return files.size(); }
    void shutdown() {
        try { server.close(); } catch (IOException ignored) {}
        synchronized (clients) {
            for (Socket socket:clients) close(socket);
            clients.clear();
        }
        workers.shutdownNow();
    }
    private static void close(Socket socket) {
        try { socket.close(); } catch (IOException ignored) {}
    }
    private void release(Socket socket) {
        synchronized (clients) { clients.remove(socket); }
        close(socket);
    }
    public void run() {
        while (!server.isClosed()) {
            try {
                final Socket socket=server.accept();
                synchronized (clients) {
                    if (server.isClosed()) { close(socket); break; }
                    clients.add(socket);
                }
                try {
                    workers.execute(new Runnable() {
                        public void run() {
                            try {
                                socket.setSoTimeout(4000);
                                serve(socket);
                            } catch (IOException ignored) {
                            } finally { release(socket); }
                        }
                    });
                } catch (RejectedExecutionException busy) { release(socket); }
            } catch (IOException ignored) {}
        }
    }

    // Range requests are previews. They must never reset the original progress.
    private synchronized void beginOriginal(String receiver,long size) {
        if (fullReads++==0) {
            expected=0;
            transferred=0;
        }
        expected+=size;
        phone=receiver;
        downloading=true;
    }
    private synchronized void advance(int bytes) { transferred+=bytes; }
    private synchronized void finishOriginal(long size,long sent) {
        if (sent==size) originals++;
        if (--fullReads==0) downloading=false;
        else {
            expected-=size;
            transferred-=sent;
        }
        lastUse=System.nanoTime();
    }
    synchronized int progressPercent() {
        return (int)(100*transferred/Math.max(1,expected));
    }
    private static String line(InputStream in) throws IOException {
        StringBuilder s = new StringBuilder();
        while (s.length()<2048) {
            int c=in.read();
            if (c<0) throw new EOFException();
            if (c=='\n') return s.toString().trim();
            s.append((char)c);
        }
        throw new IOException("Header too long");
    }
    private static void headers(OutputStream out,String status,String type,long size,String extra) throws IOException {
        out.write(("HTTP/1.1 "+status+"\r\nConnection: close\r\nCache-Control: no-store\r\nContent-Type: "+
            type+"\r\nContent-Length: "+size+"\r\n"+extra+"\r\n").getBytes("US-ASCII"));
    }
    private void serve(Socket socket) throws IOException {
        InputStream in=new BufferedInputStream(socket.getInputStream());
        OutputStream out=socket.getOutputStream();
        String[] req=line(in).split(" ");
        if (req.length!=3 || !req[0].equals("GET")) return;
        String range=null, pin=null;
        for (int i=0;i<64;i++) {
            String h=line(in);
            if (h.length()==0) break;
            if (h.regionMatches(true,0,"X-CamFerry-Code:",0,16)) pin=h.substring(16).trim();
            if (h.regionMatches(true,0,"Range:",0,6)) range=h.substring(6).trim();
        }
        if (req[1].equals("/api/hello") || req[1].equals("/api/pair")) {
            boolean register=req[1].equals("/api/pair");
            String reply=register?pairing.pair(pin):pairing.hello();
            if (reply==null) { headers(out,"403 Forbidden","text/plain",0,""); return; }
            if (register) lastUse=System.nanoTime();
            byte[] bytes=reply.getBytes("US-ASCII");
            headers(out,"200 OK","text/plain",bytes.length,"X-CamFerry-Multi: 1\r\n");
            out.write(bytes);
            return;
        }
        String prefix=req[1].length()>=66?req[1].substring(0,66):"";
        String receiver=pairing.receiver(prefix);
        if (receiver==null) {
            headers(out,"404 Not Found","text/plain",0,"");
            return;
        }
        synchronized (this) { if (!downloading) phone=receiver; }
        lastUse=System.nanoTime();
        if (req[1].equals(prefix+"api/status") || index==null) {
            byte[] body=(state).getBytes("UTF-8");
            headers(out,index==null?"503 Busy":"200 OK","text/plain",body.length,"");
            out.write(body);
            return;
        }
        if (req[1].equals(prefix+"api/files")) {
            headers(out,"200 OK","application/json",index.length,"");
            out.write(index);
            return;
        }
        File f=files.get(req[1].substring(prefix.length()));
        if (f==null || !f.equals(f.getCanonicalFile())) {
            headers(out,"404 Not Found","text/plain",0,"");
            return;
        }
        if (!reads.tryAcquire()) {
            headers(out,"503 Busy","text/plain",0,"Retry-After: 1\r\n");
            return;
        }
        try { sendFile(out,f,range,receiver); }
        finally { reads.release(); }
    }
    private void sendFile(OutputStream out,File f,String range,String receiver) throws IOException {
        RandomAccessFile file=new RandomAccessFile(f,"r");
        long trackedSize=-1, sent=0;
        try {
            long size=file.length(), start=0, end=size-1;
            String extra="Accept-Ranges: bytes\r\n";
            if (range!=null) {
                Matcher m=RANGE.matcher(range);
                try {
                    if (!m.matches()) throw new NumberFormatException();
                    start=Long.parseLong(m.group(1));
                    if (m.group(2).length()>0) end=Math.min(end,Long.parseLong(m.group(2)));
                    if (start>end) throw new NumberFormatException();
                } catch (NumberFormatException e) {
                    headers(out,"416 Range Not Satisfiable","text/plain",0,"Content-Range: bytes */"+size+"\r\n");
                    return;
                }
                extra+="Content-Range: bytes "+start+"-"+end+"/"+size+"\r\n";
            }
            long left=end-start+1;
            headers(out,range==null?"200 OK":"206 Partial Content","application/octet-stream",left,extra);
            if (range==null) {
                trackedSize=left;
                beginOriginal(receiver,left);
                onTransfer.run();
            }
            file.seek(start);
            byte[] buf=new byte[65536];
            while (left>0) {
                int n=file.read(buf,0,(int)Math.min(left,buf.length));
                if (n<0) throw new EOFException();
                out.write(buf,0,n);
                left-=n;
                if (range==null) { sent+=n; advance(n); }
                lastUse=System.nanoTime();
            }
        } finally {
            if (trackedSize>=0) finishOriginal(trackedSize,sent);
            file.close();
        }
    }
}
