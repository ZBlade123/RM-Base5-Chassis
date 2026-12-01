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
    private TextView status,detail;
    private Button connect,unlock,stop,centre,single,burst,readYaw,readShot;
    private final Button[] directions=new Button[7];
    private Button yawLeft,yawRight,pitchUp,pitchDown;
    private Link link;
    private int held;
    private int yaw10=900,pitch10=900;
    private boolean verified, armed, active;
    private int dp(int v){return Math.round(getResources().getDisplayMetrics().density*v);}
    private final Runnable pulse=new Runnable(){public void run(){if(link!=null)link.beat();if(active)ui.postDelayed(this,50);}};
    private TextView text(String s,int size){TextView v=new TextView(this);v.setText(s);v.setTextSize(size);v.setTextColor(Color.rgb(22,44,58));return v;}
    private Button button(String s){Button b=new Button(this);b.setText(s);b.setTextSize(17);b.setAllCaps(false);return b;}
    private LinearLayout row(LinearLayout root){LinearLayout r=new LinearLayout(this);r.setMotionEventSplittingEnabled(false);root.addView(r);return r;}
    private void cell(LinearLayout r, View v){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,dp(56),1);p.setMargins(dp(2),dp(2),dp(2),dp(2));r.addView(v,p);}
    @Override public void onCreate(Bundle b){super.onCreate(b);
        ScrollView scroll=new ScrollView(this);LinearLayout root=new LinearLayout(this);root.setOrientation(1);root.setPadding(dp(16),dp(16),dp(16),dp(16));root.setBackgroundColor(Color.rgb(245,249,250));scroll.addView(root);setContentView(scroll);
        TextView title=text("RM 底盘",30);title.setTypeface(Typeface.DEFAULT,Typeface.BOLD);root.addView(title);
        status=text("未连接",17);status.setMinHeight(dp(70));status.setGravity(Gravity.CENTER_VERTICAL);root.addView(status);
        LinearLayout links=row(root);connect=button("连接蓝牙");cell(links,connect);unlock=button("解锁驾驶");cell(links,unlock);
        connect.setOnClickListener(v->{if(link==null)choose();else disconnect("已断开");});
        unlock.setOnClickListener(v->{if(link!=null&&verified&&!armed&&held==0)link.unlock();});
        root.addView(text("行驶 · 按住方向，松手停车",17));
        LinearLayout first=row(root);drive(first,5,"左转");drive(first,1,"前进");drive(first,6,"右转");
        LinearLayout second=row(root);drive(second,3,"左移");drive(second,2,"后退");drive(second,4,"右移");
        stop=button("急停并锁定");stop.setTextColor(Color.WHITE);stop.setBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.rgb(164,46,50)));root.addView(stop,new LinearLayout.LayoutParams(-1,dp(64)));stop.setOnClickListener(v->stopDriving());

        root.addView(text("云台 · 每按一次 15°（Yaw "+yaw10/10+"°，Pitch "+pitch10/10+"°）",17));
        LinearLayout yawRow=row(root);
        yawLeft=button("云台左");yawRight=button("云台右");
        cell(yawRow,yawLeft);cell(yawRow,yawRight);
        yawLeft.setOnClickListener(v->nudge(true,-150));
        yawRight.setOnClickListener(v->nudge(true,150));
        LinearLayout pitchRow=row(root);
        pitchDown=button("低头");pitchUp=button("抬头");
        cell(pitchRow,pitchDown);cell(pitchRow,pitchUp);
        pitchDown.setOnClickListener(v->nudge(false,-150));
        pitchUp.setOnClickListener(v->nudge(false,150));
        LinearLayout aimRow=row(root);
        centre=button("云台回中");single=button("单发");burst=button("三连发");
        cell(aimRow,centre);cell(aimRow,single);cell(aimRow,burst);
        centre.setOnClickListener(v->{yaw10=900;pitch10=900;send('X',0);});
        single.setOnClickListener(v->send('F',1));
        burst.setOnClickListener(v->send('F',2));
        LinearLayout readRow=row(root);
        readYaw=button("读云台");readShot=button("读发射");
        cell(readRow,readYaw);cell(readRow,readShot);
        readYaw.setOnClickListener(v->send('Q',1));
        readShot.setOnClickListener(v->send('Q',3));

        detail=text("云台与发射需要车载版固件（Base5-Car-*.hex）",15);
        detail.setMinHeight(dp(48));root.addView(detail);
        render();
    }
    private void nudge(boolean yaw,int delta){
        if(yaw){yaw10=Math.max(0,Math.min(1800,yaw10+delta));send('Y',yaw10);}
        else{pitch10=Math.max(0,Math.min(1800,pitch10+delta));send('P',pitch10);}
        detail.setText("云台目标 Yaw "+(yaw10/10f)+"°　Pitch "+(pitch10/10f)+"°");
    }
    private void send(char op,int value){if(link!=null&&verified)link.command(op,value);}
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
    private void stopDriving(){release();armed=false;if(link!=null)link.stop();render();}
    private void render(){connect.setText(link==null?"连接蓝牙":"断开连接");unlock.setEnabled(verified&&!armed);stop.setEnabled(link!=null);
        for(int i=1;i<directions.length;i++)directions[i].setEnabled(verified&&armed);
        centre.setEnabled(verified);yawLeft.setEnabled(verified);yawRight.setEnabled(verified);
        pitchUp.setEnabled(verified);pitchDown.setEnabled(verified);
        readYaw.setEnabled(verified);readShot.setEnabled(verified);
        single.setEnabled(verified&&armed);burst.setEnabled(verified&&armed);}
    @Override public void onResume(){super.onResume();active=true;ui.removeCallbacks(pulse);ui.post(pulse);}
    @Override public void onPause(){active=false;ui.removeCallbacks(pulse);disconnect("已暂停，底盘已锁定");super.onPause();}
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
    public void state(Link src,String msg,boolean ok,boolean a){ui.post(()->{if(link!=src)return;verified=ok;armed=a;if(!a)release();status.setText(msg);render();});}
    public void ended(Link src,String reason){ui.post(()->{if(link==src)disconnect(reason);});}
    public void note(Link src,String msg){ui.post(()->{if(link==src)detail.setText(msg);});}
}