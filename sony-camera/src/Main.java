package dev.camferry.camera;

import android.app.Activity;
import android.os.*;
import android.content.*;
import android.view.*;
import android.graphics.*;
import android.net.wifi.WifiManager;
import java.util.List;
import java.util.UUID;

public class Main extends Activity {
    private static final String DIRECT="com.sony.wifi.direct.";
    private Dashboard view;
    private Object manager, config;
    private WifiManager wifi;
    private CardServer server;
    private Pairing pairing;
    private String ssid, password, problem, label="α7S";
    private boolean running, dim, joined, details;
    private int generation, selected=-1;
    private final DisplayOutput output=new DisplayOutput();
    private boolean blank, connected;
    private String battery="--%";
    private long brightUntil, noticeUntil;
    private long touched, confirmUntil, started;

    private final class Dashboard extends View {
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Typeface font;
        private final int white=0xfff3f6fb, grey=0xffaab8ca, green=0xff64e4bb, gold=0xffffc56a;
        Dashboard(Context context) {
            super(context);
            font=Typeface.createFromAsset(getAssets(),"ui.ttf");
            paint.setTypeface(font);
        }
        private void text(Canvas c,String s,float x,float y,float size,float width,int color) {
            if (s==null || s.length()==0) return;
            paint.setColor(color);
            paint.setTextSize(size);
            float measured=paint.measureText(s);
            if (measured>width) paint.setTextSize(size*width/measured);
            c.drawText(s,x,y,paint);
        }
        private void box(Canvas c,float x,float y,float w,float h,int color) {
            paint.setColor(color);
            c.drawRoundRect(new RectF(x,y,x+w,y+h),9,9,paint);
        }
        protected void onDraw(Canvas c) {
            if (blank) { c.drawColor(Color.BLACK); return; }
            c.drawColor(0xff090f18);
            float scale=Math.min(getWidth()/640f,getHeight()/360f);
            c.translate((getWidth()-640*scale)/2,(getHeight()-360*scale)/2);
            c.scale(scale,scale);
            long now=System.nanoTime();
            CardServer s=server;
            String pin=pairing==null?null:pairing.pin();
            String phone=s==null?null:s.phone;
            int total=pairing==null?0:pairing.count();
            boolean busy=s!=null && s.downloading;
            text(c,"CamFerry",24,39,28,176,white);
            text(c,label,172,38,18,150,grey);
            text(c,battery,339,38,21,76,white);
            String status=problem!=null?"需要检查":connected && now<noticeUntil?"手机已连接":busy?"传输中":phone!=null?"影渡已连接":joined?"手机已连接":ssid==null?"正在启动":"等待手机连接";
            paint.setColor(problem==null?green:gold);
            c.drawCircle(434,30,6,paint);
            text(c,status,453,38,21,171,problem==null?green:gold);
            box(c,20,60,600,153,0xff152231);
            if (problem!=null || selected>=0) {
                text(c,problem!=null?"连接提示":(confirmUntil>now?"移除手机  ":"已配对手机  ")+pairing.label(selected)+"    "+(selected+1)+" / "+total,38,116,28,560,gold);
                text(c,problem!=null?problem:confirmUntil>now?"再按下键确认移除，中心键取消":"左右键切换，下键移除，中心键返回",38,171,24,555,white);
            } else if (busy && !details) {
                int percent=s.progressPercent();
                text(c,"正在发送原件",40,105,23,330,grey);
                text(c,percent+"%",441,120,48,150,green);
                box(c,40,146,558,12,0xff30465b);
                box(c,40,146,558*percent/100f,12,green);
                text(c,"传输时保持连接",40,194,19,509,grey);
            } else {
                text(c,"Wi-Fi",38,101,20,78,grey);
                text(c,ssid==null?"启动热点中…":ssid,126,103,27,471,white);
                boolean reveal=details || (!joined && pin!=null && !dim);
                text(c,"密码",38,153,20,74,grey);
                text(c,reveal && password!=null?password:"按中心键显示",126,155,25,224,reveal?white:grey);
                text(c,pin==null?"已配对":"访问码",372,153,19,78,grey);
                text(c,pin==null?total+" 部手机":dim?"••••••":pin,460,156,pin==null?23:33,141,green);
                text(c,pin!=null?"新手机在影渡中输入访问码，已配对手机可直接连接":phone!=null?"当前手机  "+phone+"     左右键管理手机":"已配对手机直接连接，左右键管理手机",38,194,18,562,grey);
            }
            String counts=s==null?"正在启动":s.state.startsWith("Card:")?"存储卡读取失败":
                s.state.startsWith("Reading")?"正在读取存储卡":"RAW  "+s.raw+"     JPG  "+s.jpg;
            text(c,counts,25,252,22,335,white);
            text(c,details?"192.168.122.1:8080":"已发送  "+(s==null?0:s.originals)+"  个文件",366,252,19,246,grey);
            int remaining=(int)Math.max(0,180-(now-lastAction())/1000000000L);
            text(c,busy?"传输期间不会自动退出":remaining<=60?"空闲 "+remaining+" 秒后关闭热点":"空闲 3 分钟自动关闭热点",25,291,18,420,remaining<=60?gold:grey);
            box(c,20,306,600,43,0xff152231);
            text(c,"中心键  "+(selected>=0?"返回":details?"收起":"网络详情"),35,335,18,211,white);
            text(c,selected>=0?"左右键  切换":pin!=null && total>0?"Fn  取消添加":"Fn  添加手机",258,335,18,178,white);
            text(c,"MENU  退出",486,335,18,125,white);
            if (dim) c.drawColor(0xa0000000);
        }
    }

    private long lastAction() { return Math.max(touched,server==null?0:server.lastUse); }
    private void brightness(boolean low) {
        if (dim==low) return;
        dim=low;
        WindowManager.LayoutParams attrs=getWindow().getAttributes();
        attrs.screenBrightness=low?0.03f:-1f;
        getWindow().setAttributes(attrs);
        if (low) details=false;
        view.invalidate();
    }
    private void setBlank(boolean off) {
        if (blank==off) return;
        blank=off;
        brightness(off);
        if (off) output.blank();
        else output.restore();
        view.invalidate();
    }
    private void wake() {
        setBlank(false);
        touched=System.nanoTime();
        brightness(false);
        view.invalidate();
    }
    private final Runnable timer=new Runnable() {
        public void run() {
            if (!running) return;
            long now=System.nanoTime();
            if (ssid==null && problem==null && now-started>30000000000L) problem="热点启动超时，请退出后重新打开";
            if (now-lastAction()>=180000000000L) { finish(); return; }
            boolean ready=problem==null && pairing!=null && pairing.pin()==null
                && (joined || (server!=null && server.phone!=null));
            if (connected!=ready) {
                connected=ready;
                wake();
                noticeUntil=brightUntil=touched+5000000000L;
            }
            if (connected && selected<0 && now>=brightUntil) setBlank(true);
            else if (!connected && now-touched>=30000000000L) brightness(true);
            if (!blank) view.invalidate();
            view.postDelayed(this,1000);
        }
    };
    private void fail(Exception e) {
        problem=e.getMessage()==null?e.getClass().getSimpleName():e.getMessage();
        view.invalidate();
    }
    private final BroadcastReceiver receiver=new BroadcastReceiver() {
        public void onReceive(Context context,Intent intent) {
            try {
                String action=intent.getAction();
                if (Intent.ACTION_BATTERY_CHANGED.equals(action)) {
                    int level=intent.getIntExtra("level",-1), scale=intent.getIntExtra("scale",0);
                    battery=level>=0 && level<=scale?100*level/scale+"%":"--%";
                    if (!blank) view.invalidate();
                } else if (action.equals(DIRECT+"DIRECT_STATE_CHANGED_ACTION") && intent.getIntExtra("direct_state",-1)==4 && config==null) {
                    List<?> configs=(List<?>)manager.getClass().getMethod("getConfigurations").invoke(manager);
                    if (configs.isEmpty()) throw new Exception("请先用相机的发送到智能手机功能建立热点");
                    config=configs.get(configs.size()-1);
                    Object id=config.getClass().getMethod("getNetworkId").invoke(config);
                    if (Boolean.FALSE.equals(manager.getClass().getMethod("startGo",int.class).invoke(manager,id)))
                        throw new Exception("热点启动失败，请重试");
                } else if (action.equals(DIRECT+"GROUP_CREATE_SUCCESS_ACTION")) {
                    Object c=intent.getParcelableExtra("direct_config");
                    if (c==null) c=config;
                    ssid=(String)c.getClass().getMethod("getSsid").invoke(c);
                    password=(String)c.getClass().getMethod("getPreSharedKey").invoke(c);
                    wake();
                } else if (action.equals(DIRECT+"GROUP_CREATE_FAILURE_ACTION")) throw new Exception("热点启动失败，请重试");
                else if (action.equals(DIRECT+"STA_CONNECTED_ACTION")) { if (!joined) { joined=true; details=false; wake(); } }
                else if (action.equals(DIRECT+"STA_DISCONNECTED_ACTION")) {
                    joined=connected=false;
                    wake();
                    if (server!=null) server.phone=null;
                    view.invalidate();
                }
            } catch (Exception e) { fail(e); }
        }
    };
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        view=new Dashboard(this);
        setContentView(view);
        manager=getApplicationContext().getSystemService("wifi-direct");
        wifi=(WifiManager)getApplicationContext().getSystemService(WIFI_SERVICE);
    }
    private void power(boolean normal) {
        sendBroadcast(new Intent("com.android.server.DAConnectionManagerService.apo")
            .putExtra("apo_info",normal?"APO/NORMAL":"APO/NO"));
    }
    protected void onResume() {
        super.onResume();
        running=true;
        final int current=++generation;
        config=null;
        problem=ssid=password=null;
        connected=joined=details=false;
        selected=-1;
        confirmUntil=0;
        brightUntil=0;
        started=System.nanoTime();
        wake();
        view.post(timer);
        IntentFilter filter=new IntentFilter();
        for(String key:new String[]{"DIRECT_STATE_CHANGED_ACTION","GROUP_CREATE_SUCCESS_ACTION","GROUP_CREATE_FAILURE_ACTION","STA_CONNECTED_ACTION","STA_DISCONNECTED_ACTION"})
            filter.addAction(DIRECT+key);
        filter.addAction(Intent.ACTION_BATTERY_CHANGED);
        registerReceiver(receiver,filter);
        try {
            if (manager==null) throw new Exception("此机身没有 Wi-Fi Direct");
            final SharedPreferences prefs=getSharedPreferences("receiver",MODE_PRIVATE);
            String id=prefs.getString("id",null);
            if (id==null) {
                id=UUID.randomUUID().toString();
                if (!prefs.edit().putString("id",id).commit()) throw new Exception("无法保存配对信息");
            }
            label="α7S  ·  "+id.substring(0,8).toUpperCase(java.util.Locale.US);
            pairing=new Pairing(id,prefs.getString("key",null),new Pairing.Store() {
                public boolean save(String key) {
                    return key==null?prefs.edit().remove("key").commit():prefs.edit().putString("key",key).commit();
                }
            });
            power(false);
            wifi.setWifiEnabled(true);
            manager.getClass().getMethod("setDirectEnabled",boolean.class).invoke(manager,true);
        } catch (Exception e) { fail(e); return; }
        final Pairing credentials=pairing;
        new Thread(new Runnable() {
            public void run() {
                try {
                    final CardServer opened=new CardServer(Environment.getExternalStorageDirectory(),credentials,8080,new Runnable() {
                        public void run() {
                            runOnUiThread(new Runnable() {
                                public void run() {
                                    if (!running || generation!=current) return;
                                    view.removeCallbacks(timer);
                                    timer.run();
                                }
                            });
                        }
                    });
                    opened.start();
                    runOnUiThread(new Runnable() {
                        public void run() {
                            if (!running || current!=generation) { opened.shutdown(); return; }
                            server=opened;
                            view.invalidate();
                        }
                    });
                    try { opened.scan(); }
                    catch (Exception e) { opened.state="Card: "+e.getMessage(); }
                } catch (final Exception e) {
                    runOnUiThread(new Runnable(){ public void run(){ if (running && current==generation) fail(e); } });
                }
            }
        }).start();
    }
    protected void onPause() {
        running=false;
        setBlank(false);
        view.removeCallbacks(timer);
        unregisterReceiver(receiver);
        if (server!=null) { server.shutdown(); server=null; }
        try {
            if(manager!=null) manager.getClass().getMethod("setDirectEnabled",boolean.class).invoke(manager,false);
        } catch (Exception ignored) {}
        if (wifi!=null) wifi.setWifiEnabled(false);
        power(true);
        brightness(false);
        super.onPause();
    }
    public boolean onKeyDown(int key,KeyEvent event) {
        int scan=event.getScanCode();
        if (event.getRepeatCount()!=0) return true;
        boolean asleep=blank || dim;
        wake();
        noticeUntil=0;
        brightUntil=touched+10000000000L;
        if (asleep) return true;
        if (scan==514 || scan==595 || key==KeyEvent.KEYCODE_MENU) { finish(); return true; }
        boolean center=scan==232 || key==KeyEvent.KEYCODE_DPAD_CENTER || key==KeyEvent.KEYCODE_ENTER;
        boolean left=scan==105 || key==KeyEvent.KEYCODE_DPAD_LEFT;
        boolean right=scan==106 || key==KeyEvent.KEYCODE_DPAD_RIGHT;
        boolean down=scan==108 || key==KeyEvent.KEYCODE_DPAD_DOWN;
        if (pairing==null) return true;
        int count=pairing.count();
        if (center) {
            if (selected>=0) selected=-1;
            else details=!details;
        } else if (server==null || !server.downloading) {
            if (scan==520 && selected<0) {
                if (count>0 && pairing.pin()!=null) pairing.cancel();
                else pairing.add();
                details=pairing.pin()!=null;
            } else if ((left || right) && count>0) {
                selected=selected<0?0:(selected+(left?-1:1)+count)%count;
            } else if (selected>=0 && down) {
                if (touched>=confirmUntil) {
                    confirmUntil=touched+6000000000L;
                    return true;
                }
                try {
                    String removed=pairing.label(selected);
                    pairing.forget(selected);
                    if (server!=null && removed.equals(server.phone)) server.phone=null;
                    selected=-1;
                } catch (Exception e) { fail(e); }
            }
        }
        confirmUntil=0;
        return true;
    }
}
