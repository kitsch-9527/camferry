package dev.camferry.camera;

import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.util.*;

public class CardTest {
    private static void check(boolean ok) { if (!ok) throw new AssertionError(); }
    public static void main(String[] args) throws Exception {
        Path root=Files.createTempDirectory("card");
        Path folder=Files.createDirectories(root.resolve("DCIM/100MSDCF"));
        byte[] data=new byte[140000];
        new Random().nextBytes(data);
        for(String ext:new String[]{"ARW","JPG","TXT"}) Files.write(folder.resolve("DSC0001."+ext),data);
        String[] saved={null};
        Pairing.Store store=key->{ saved[0]=key; return true; };
        Pairing pair=new Pairing("body-A",null,store);
        var transfers=new java.util.concurrent.atomic.AtomicInteger();
        var started=new java.util.concurrent.CountDownLatch(1);
        var secondStarted=new java.util.concurrent.CountDownLatch(1);
        var release=new java.util.concurrent.CountDownLatch(1);
        CardServer app=new CardServer(root.toFile(),pair,18080,()->{
            int n=transfers.incrementAndGet();
            if (n<=2) {
                if (n==1) started.countDown(); else secondStarted.countDown();
                try { check(release.await(8,java.util.concurrent.TimeUnit.SECONDS)); }
                catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            }
        });
        app.start();
        try {
            app.scan();
            check(app.count()==2);
            String base="http://127.0.0.1:18080";
            String hello=new String(new URL(base+"/api/hello").openStream().readAllBytes());
            check(hello.endsWith(" new"));
            String code=pair.pin();
            check(pair.pair("000000")==null);
            HttpURLConnection request=(HttpURLConnection)new URL(base+"/api/pair").openConnection();
            request.setRequestProperty("X-CamFerry-Code",code);
            String key=new String(request.getInputStream().readAllBytes());
            check(key.equals(saved[0]) && pair.pair(code)==null);
            String url=base+Pairing.session(key,hello.split(" ")[2]);
            check(new URL(url+"api/files").openStream().readAllBytes().length>0);
            // Hold the original open until another request has returned preview bytes.
            var original=(HttpURLConnection)new URL(url+"files/DCIM/100MSDCF/DSC0001.ARW").openConnection();
            try (InputStream stream=original.getInputStream()) {
                check(started.await(2,java.util.concurrent.TimeUnit.SECONDS));
                var preview=(HttpURLConnection)new URL(url+"files/DCIM/100MSDCF/DSC0001.JPG").openConnection();
                preview.setReadTimeout(3000);
                preview.setRequestProperty("Range","bytes=1-128");
                check(Arrays.equals(Arrays.copyOfRange(data,1,129),preview.getInputStream().readAllBytes()));
                check(app.downloading && app.expected==data.length && app.transferred==0);
                var other=(HttpURLConnection)new URL(url+"files/DCIM/100MSDCF/DSC0001.JPG").openConnection();
                other.setReadTimeout(3000);
                try (InputStream otherStream=other.getInputStream()) {
                    check(secondStarted.await(2,java.util.concurrent.TimeUnit.SECONDS));
                    var status=(HttpURLConnection)new URL(url+"api/status").openConnection();
                    status.setReadTimeout(2000);
                    check(status.getResponseCode()==200);
                    status.getInputStream().close();
                    var excess=(HttpURLConnection)new URL(url+"files/DCIM/100MSDCF/DSC0001.JPG").openConnection();
                    excess.setReadTimeout(2000);
                    check(excess.getResponseCode()==503);
                    check(app.downloading && app.expected==2*data.length && app.progressPercent()==0);
                    release.countDown();
                    check(Arrays.equals(data,otherStream.readAllBytes()));
                    check(Arrays.equals(data,stream.readAllBytes()));
                }
            } finally { release.countDown(); }
            for(String ext:new String[]{"ARW","JPG"}) {
                URL u=new URL(url+"files/DCIM/100MSDCF/DSC0001."+ext);
                check(Arrays.equals(data,u.openStream().readAllBytes()));
                HttpURLConnection c=(HttpURLConnection)u.openConnection();
                c.setRequestProperty("Range","bytes=100-300");
                check(c.getResponseCode()==206 && Arrays.equals(Arrays.copyOfRange(data,100,301),c.getInputStream().readAllBytes()));
            }
            check(transfers.get()==4); // Range reads and catalog requests do not count.
            for(String path:new String[]{"../api/files","files/DCIM/100MSDCF/DSC0001.TXT","files/../private"})
                check(((HttpURLConnection)new URL(url+path).openConnection()).getResponseCode()==404);
            // Simulate cancelling a slow download before the entire file fits in TCP buffers.
            Path rawFile=folder.resolve("DSC0001.ARW");
            try (RandomAccessFile large=new RandomAccessFile(rawFile.toFile(),"rw")) {
                large.setLength(32L*1024*1024);
            }
            int completed=app.originals;
            try (Socket abort=new Socket()) {
                abort.setReceiveBufferSize(4096);
                abort.connect(new InetSocketAddress("127.0.0.1",18080));
                abort.setSoTimeout(3000);
                abort.setSoLinger(true,0);
                String path=new URL(url+"files/DCIM/100MSDCF/DSC0001.ARW").getPath();
                abort.getOutputStream().write(("GET "+path+" HTTP/1.1\r\nHost: localhost\r\n\r\n").getBytes("US-ASCII"));
                check(abort.getInputStream().readNBytes(4096).length==4096);
                check(app.downloading);
            }
            for(int i=0;i<200 && app.downloading;i++) Thread.sleep(10);
            check(!app.downloading && app.originals==completed);
            Files.write(rawFile,data);
            check(Arrays.equals(data,new URL(url+"files/DCIM/100MSDCF/DSC0001.ARW").openStream().readAllBytes()));
            Pairing legacy=new Pairing("body-A",key,store);
            check(legacy.count()==1 && legacy.pin()==null && legacy.label(0).equals(pair.label(0)));
            pair.add();
            String unused=pair.pin();
            pair.cancel();
            check(pair.pair(unused)==null && pair.count()==1);
            pair.add();
            check(new URL(url+"api/files").openStream().readAllBytes().length>0);
            HttpURLConnection second=(HttpURLConnection)new URL(base+"/api/pair").openConnection();
            second.setRequestProperty("X-CamFerry-Code",pair.pin());
            String otherKey=new String(second.getInputStream().readAllBytes());
            check(!otherKey.equals(key) && pair.count()==2 && pair.pin()==null);
            String url2=base+Pairing.session(otherKey,hello.split(" ")[2]);
            for (String target:new String[]{url,url2,url,url2}) {
                check(Arrays.equals(data,new URL(target+"files/DCIM/100MSDCF/DSC0001.ARW").openStream().readAllBytes()));
            }
            Pairing again=new Pairing("body-A",saved[0],store);
            String nonce=again.hello().split(" ")[2];
            check(again.count()==2 && again.pin()==null);
            check(again.receiver(Pairing.session(key,hello.split(" ")[2]))==null);
            check(again.label(0).equals(again.receiver(Pairing.session(key,nonce))));
            check(again.label(1).equals(again.receiver(Pairing.session(otherKey,nonce))));
            Pairing other=new Pairing("body-B",null,k->true);
            check(!other.pair(other.pin()).equals(key));
            check(other.receiver(Pairing.session(key,other.hello().split(" ")[2]))==null);
            pair.forget(0);
            check(saved[0].equals(otherKey));
            check(new URL(url2+"api/files").openStream().readAllBytes().length>0);
            check(((HttpURLConnection)new URL(url+"api/files").openConnection()).getResponseCode()==404);
            pair.forget(0);
            check(saved[0]==null && pair.pin()!=null);
            check(((HttpURLConnection)new URL(url+"api/files").openConnection()).getResponseCode()==404);
            try (Socket slow=new Socket("127.0.0.1",18080)) {
                slow.setSoTimeout(2000);
                slow.getOutputStream().write("GET /api/hello".getBytes("US-ASCII"));
                check(new URL(base+"/api/hello").openStream().readAllBytes().length>0);
                app.shutdown();
                app.join(2000);
                check(!app.isAlive());
                try { check(slow.getInputStream().read()==-1); } catch (SocketException reset) {}
            }
            System.out.println("Pairing, originals, parallel ranges, capacity, status, cancellation and shutdown passed");
        } finally {
            app.shutdown();
            try (var paths=Files.walk(root)) {
                for (Path p:paths.sorted(Comparator.reverseOrder()).toList()) Files.delete(p);
            }
        }
    }
}
