package org.rmbase.standalone;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.*;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.util.*;

public class Desk extends Activity implements Link.Sink {
    private final Handler ui=new Handler(Looper.getMainLooper());
    private TextView status;
    private Button connect,unlock,stop;
    private final Button[] directions=new Button[7];
    private Link link;
    private int held;
    private boolean verified, armed, active;
    private int dp(int v){return Math.round(getResources().getDisplayMetrics().density*v);}
    private final Runnable pulse=new Runnable(){public void run(){if(link!=null)link.beat();if(active)ui.postDelayed(this,50);}};
    private TextView text(String s,int size){TextView v=new TextView(this);v.setText(s);v.setTextSize(size);v.setTextColor(Color.rgb(22,44,58));return v;}
    private Button button(String s){Button b=new Button(this);b.setText(s);b.setTextSize(17);b.setAllCaps(false);return b;}
    private LinearLayout row(LinearLayout root){LinearLayout r=new LinearLayout(this);r.setMotionEventSplittingEnabled(false);root.addView(r);return r;}
    private void cell(LinearLayout r, View v){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,dp(56),1);p.setMargins(dp(2),dp(2),dp(2),dp(2));r.addView(v,p);}
    @Override public void onCreate(Bundle b){super.onCreate(b);
        LinearLayout root=new LinearLayout(this);root.setOrientation(1);root.setPadding(dp(12),dp(4),dp(12),dp(4));root.setBackgroundColor(Color.rgb(245,249,250));setContentView(root);
        LinearLayout bar=row(root);bar.setGravity(Gravity.CENTER_VERTICAL);
        TextView title=text("RM 底盘 5.2",20);title.setTypeface(Typeface.DEFAULT,Typeface.BOLD);bar.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        stop=button("急停并锁定");stop.setTextColor(Color.WHITE);stop.setBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.rgb(164,46,50)));bar.addView(stop,new LinearLayout.LayoutParams(-2,dp(52)));stop.setOnClickListener(v->stopDriving());
        ScrollView scroll=new ScrollView(this);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout body=new LinearLayout(this);body.setOrientation(1);scroll.addView(body);
        status=text("未连接",16);status.setMinHeight(dp(52));status.setGravity(Gravity.CENTER_VERTICAL);body.addView(status);
        LinearLayout links=row(body);connect=button("连接蓝牙");cell(links,connect);unlock=button("解锁驾驶");cell(links,unlock);
        connect.setOnClickListener(v->{if(link==null)choose();else disconnect("已断开 · 车辆状态未确认");});
        unlock.setOnClickListener(v->{if(link!=null&&verified&&!armed&&!link.stopPending()&&held==0)link.unlock();});
        LinearLayout first=row(body);drive(first,5,"左转");drive(first,1,"前进");drive(first,6,"右转");
        LinearLayout second=row(body);drive(second,3,"左移");drive(second,2,"后退");drive(second,4,"右移");render();
    }
    private void drive(LinearLayout r,int n,String label){
        Button b=button(label);directions[n]=b;cell(r,b);
        b.setOnTouchListener((v,e)->{
            int action=e.getActionMasked();
            if(action==MotionEvent.ACTION_DOWN && link!=null && armed && held==0){held=n;b.setPressed(true);link.direction(n);v.getParent().requestDisallowInterceptTouchEvent(true);}
            if(action==MotionEvent.ACTION_MOVE && held==n && (e.getX()<0||e.getY()<0||e.getX()>v.getWidth()||e.getY()>v.getHeight()))release();
            if(action==MotionEvent.ACTION_POINTER_DOWN){stopDriving();}
            if((action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL)&&held==n)release();
            return true;
        });
    }
    private void release(){if(held>0)directions[held].setPressed(false);held=0;if(link!=null)link.direction(0);}
    private void stopDriving(){release();armed=false;if(link!=null){link.stop();status.setText("急停请求中 · 等待主控确认");}render();}
    private void render(){boolean canUse=link!=null&&verified&&!link.stopPending();connect.setText(link==null?"连接蓝牙":"断开连接");unlock.setEnabled(canUse&&!armed);stop.setEnabled(link!=null);
        for(int i=1;i<directions.length;i++)directions[i].setEnabled(canUse&&armed);}
    @Override public void onResume(){super.onResume();active=true;ui.removeCallbacks(pulse);ui.post(pulse);}
    @Override public void onPause(){active=false;ui.removeCallbacks(pulse);if(link!=null)disconnect("已暂停 · 手机已停发，车辆状态未确认");super.onPause();}
    @Override public void onWindowFocusChanged(boolean focus){super.onWindowFocusChanged(focus);if(!focus&&link!=null)stopDriving();}
    @Override public void onRequestPermissionsResult(int code,String[] names,int[] grants){super.onRequestPermissionsResult(code,names,grants);if(code==5 && grants.length>0){if(grants[0]==PackageManager.PERMISSION_GRANTED)ui.post(()->choose());else status.setText("需要附近设备权限才能列出已配对模块");}}
    private void choose(){
        if(link!=null||isFinishing())return;
        if(Build.VERSION.SDK_INT>=31 && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)!=PackageManager.PERMISSION_GRANTED){requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT},5);return;}
        try {
            BluetoothAdapter adapter=getSystemService(BluetoothManager.class).getAdapter();
            if(adapter==null||!adapter.isEnabled()){status.setText("请在手机设置中打开蓝牙");return;}
            ArrayList<BluetoothDevice> devices=new ArrayList<>(adapter.getBondedDevices());
            if(devices.isEmpty()){status.setText("请先在系统蓝牙设置中配对 JDY-31");return;}
            String[] names=new String[devices.size()];
            for(int i=0;i<names.length;i++){BluetoothDevice dev=devices.get(i);String addr=dev.getAddress();names[i]=(dev.getName()==null?"蓝牙设备":dev.getName())+" · "+addr.substring(Math.max(0,addr.length()-5));}
            new AlertDialog.Builder(this).setTitle("选择已配对的 JDY-31").setItems(names,(dlg,i)->open(devices.get(i))).setNegativeButton("取消",null).show();
        }catch(Exception e){status.setText("蓝牙设备列表不可用："+e.getMessage());}
    }
    private void open(BluetoothDevice dev){disconnect("准备连接");link=new Link(dev,this);Link current=link;current.beat();status.setText("正在连接所选模块…");render();new Thread(current,"base-spp").start();
        ui.postDelayed(()->{if(link==current&&!verified)disconnect("连接或身份核验超时");},12000);}
    private void disconnect(String reason){release();Link old=link;link=null;armed=false;verified=false;if(old!=null)old.close();status.setText(reason);render();}
    public void state(Link src,String msg,boolean ok,boolean a){
        final long revision;final boolean pending;
        synchronized(src){revision=src.stopRevision();pending=src.stopPending();}
        ui.post(()->{if(link!=src||revision!=src.stopRevision()||pending!=src.stopPending())return;
            verified=ok;armed=a&&!pending;if(!armed)release();status.setText(msg);render();});
    }
    public void ended(Link src,String reason){ui.post(()->{if(link==src)disconnect(reason);});}
}
