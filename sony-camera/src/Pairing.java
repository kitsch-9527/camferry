package dev.camferry.camera;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Locale;
import java.security.SecureRandom;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** Each receiver has an independent key. The long-lived secret is sent only on first pairing. */
final class Pairing {
    interface Store { boolean save(String key); }
    private final Store store;
    private final SecureRandom random = new SecureRandom();
    private final String id;
    private final ArrayList<String> keys=new ArrayList<String>();
    private final ArrayList<String> paths=new ArrayList<String>();
    private final ArrayList<String> labels=new ArrayList<String>();
    private final String nonce;
    private String pin;
    private int attempts;
    private long retryAfter;


    Pairing(String id,String saved,Store store) throws IOException {
        this.id=id;
        this.store=store;
        nonce=randomHex();
        // A legacy single key is already a valid one-element list.
        if (saved!=null) for (String key:saved.split(",")) {
            if (!key.matches("[0-9a-f]{48}")) throw new IOException("Invalid pairing record");
            remember(key);
        }
        if (keys.isEmpty()) add();
    }
    private String randomHex() {
        byte[] bytes=new byte[24];
        random.nextBytes(bytes);
        return hex(bytes);
    }
    static String hex(byte[] bytes) {
        StringBuilder s=new StringBuilder();
        for (byte b:bytes) s.append(Integer.toHexString(256+(b&255)).substring(1));
        return s.toString();
    }
    static String session(String secret,String nonce) throws IOException {
        try {
            Mac mac=Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes("US-ASCII"),"HmacSHA256"));
            return "/"+hex(mac.doFinal(nonce.getBytes("US-ASCII")))+"/";
        } catch (Exception e) { throw new IOException("Session unavailable"); }
    }
    private void remember(String key) throws IOException {
        String path=session(key,nonce);
        String label=session(key,"phone").substring(1,7).toUpperCase(Locale.US);
        keys.add(key);
        paths.add(path);
        labels.add(label);
    }
    private boolean save() {
        StringBuilder records=new StringBuilder();
        for (String key:keys) {
            if (records.length()>0) records.append(',');
            records.append(key);
        }
        return store.save(records.length()==0?null:records.toString());
    }
    synchronized void add() {
        pin=String.valueOf(100000+random.nextInt(900000));
        attempts=0;
        retryAfter=0;
    }
    synchronized void cancel() { if (!keys.isEmpty()) pin=null; }
    synchronized int count() { return keys.size(); }
    synchronized String label(int index) { return labels.get(index); }
    synchronized String receiver(String path) {
        int i=paths.indexOf(path);
        return i<0?null:labels.get(i);
    }
    synchronized String hello() {
        return "CF1 "+id+" "+nonce+" "+(pin!=null?"new":"paired");
    }
    synchronized String pin() { return pin; }
    synchronized String pair(String input) throws IOException {
        if (pin==null || System.nanoTime()<retryAfter) return null;
        if (!pin.equals(input)) {
            if (++attempts>=5) {
                retryAfter=System.nanoTime()+30000000000L;
                attempts=0;
            }
            return null;
        }
        String secret=randomHex();
        remember(secret);
        if (!save()) {
            int i=keys.size()-1;
            keys.remove(i); paths.remove(i); labels.remove(i);
            throw new IOException("Cannot save pairing");
        }
        pin=null;
        return secret;
    }
    synchronized void forget(int i) throws IOException {
        String key=keys.remove(i);
        if (!save()) {
            keys.add(i,key);
            throw new IOException("Cannot remove phone");
        }
        paths.remove(i);
        labels.remove(i);
        if (keys.isEmpty()) add();
    }
}
