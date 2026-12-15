package dev.camferry.camera;

import android.util.Log;

// Switch only the camera outputs. Android sleep would pause the Wi-Fi server.
final class DisplayOutput {
    private Object manager;
    private String previous;

    void blank() {
        if (manager!=null) return;
        try {
            Class<?> type=Class.forName("com.sony.scalar.hardware.avio.DisplayManager");
            manager=type.newInstance();
            String active=(String)type.getMethod("getActiveDevice").invoke(manager);
            if (active!=null && (active.equals(type.getField("DEVICE_ID_PANEL").get(null))
                    || active.equals(type.getField("DEVICE_ID_FINDER").get(null)))) {
                previous=active;
                type.getMethod("switchDisplayOutputTo",String.class)
                    .invoke(manager,type.getField("DEVICE_ID_NONE").get(null));
            } else restore();
        } catch (Exception e) {
            Log.w("CamFerry","Using black window",e);
            restore();
        }
    }

    void restore() {
        if (manager==null) return;
        try {
            if (previous!=null) manager.getClass().getMethod("switchDisplayOutputTo",String.class)
                .invoke(manager,previous);
        } catch (Exception e) {
            Log.w("CamFerry","Cannot restore display",e);
        } finally {
            try { manager.getClass().getMethod("finish").invoke(manager); }
            catch (Exception e) { Log.w("CamFerry","Display release failed",e); }
            manager=null;
            previous=null;
        }
    }
}
