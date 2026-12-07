package org.rmbase.standalone;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.*;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.*;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.util.ArrayList;

/** Landscape console. Motion is momentary; toggles only select operating state. */
public final class Desk extends Activity implements Link.Sink {
    private static final int BG=Color.rgb(10,20,34), PANEL=Color.rgb(17,31,48);
    private static final int FG=Color.rgb(225,239,246), MUTED=Color.rgb(147,171,191), ACCENT=Color.rgb(35,191,199);
    private final Handler ui=new Handler(Looper.getMainLooper());
    private TextView status,feedback,angles,speedLabel;
    private Button connect,stop,home,fire;
    private ToggleButton unlock,rotate,gimbalEnable,fireMode,readback;
    private SeekBar speed;
    private JoystickView stick;
    private GimbalPad gimbal;
    private Link link;
    private int yaw=900,pitch=900,speedPercent=30,queryIndex;
    private float stickX,stickY;
    private boolean verified,armed,active,stopPending,arming;
    private long lastQuery;
    private int dp(float n){return Math.round(getResources().getDisplayMetrics().density*n);}
    private TextView text(String s,int size,int color){TextView v=new TextView(this);v.setText(s);v.setTextSize(size);v.setTextColor(color);return v;}
    private LinearLayout row(){LinearLayout r=new LinearLayout(this);r.setOrientation(LinearLayout.HORIZONTAL);r.setGravity(Gravity.CENTER_VERTICAL);r.setMotionEventSplittingEnabled(true);return r;}
    private GradientDrawable background(int color){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(12));return d;}
    private void style(Button b,int color){
        b.setAllCaps(false);b.setTextSize(14);b.setTextColor(FG);b.setMinWidth(0);b.setMinimumWidth(0);b.setMinHeight(0);b.setMinimumHeight(0);
        b.setPadding(dp(8),0,dp(8),0);b.setBackgroundTintList(ColorStateList.valueOf(color));
    }
    private Button button(String label,int color){Button b=new Button(this);style(b,color);b.setText(label);return b;}
    private ToggleButton toggle(String off,String on,boolean checked){
        ToggleButton b=new ToggleButton(this);style(b,Color.rgb(33,63,83));b.setTextOff(off);b.setTextOn(on);b.setChecked(checked);return b;
    }
    private void fixed(LinearLayout parent,View v,int width,int height){
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(dp(width),dp(height));lp.setMargins(dp(3),dp(2),dp(3),dp(2));parent.addView(v,lp);
    }
    private void control(LinearLayout parent,View v,int height){
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,dp(height));lp.setMargins(0,dp(3),0,dp(3));parent.addView(v,lp);
    }
    private LinearLayout card(LinearLayout parent,float weight){
        LinearLayout c=new LinearLayout(this);c.setOrientation(LinearLayout.VERTICAL);c.setPadding(dp(8),dp(7),dp(8),dp(7));c.setBackground(background(PANEL));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-1,weight);lp.setMargins(dp(4),0,dp(4),0);parent.addView(c,lp);return c;
    }
    private final Runnable pulse=new Runnable(){public void run(){
        if(link!=null)link.beat();
        if(link!=null && link.vehicleReady() && !stopPending && readback!=null && readback.isChecked() && SystemClock.elapsedRealtime()-lastQuery>=1000){
            lastQuery=SystemClock.elapsedRealtime();link.command('Q',1+(queryIndex++%3));
        }
        if(active)ui.postDelayed(this,50);
    }};
    @Override public void onCreate(Bundle saved){
        super.onCreate(saved);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().setStatusBarColor(BG);getWindow().setNavigationBarColor(BG);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN);
        LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setBackgroundColor(BG);root.setPadding(dp(6),dp(4),dp(6),dp(4));setContentView(root);
        LinearLayout bar=row();root.addView(bar,new LinearLayout.LayoutParams(-1,dp(46)));
        TextView title=text("RM控制手机版  8.1",19,FG);title.setTypeface(Typeface.DEFAULT,Typeface.BOLD);title.setSingleLine();title.setEllipsize(TextUtils.TruncateAt.END);
        bar.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        connect=button("连接",Color.rgb(26,98,123));fixed(bar,connect,72,42);
        unlock=toggle("驾驶：锁定","驾驶：解锁",false);fixed(bar,unlock,108,42);
        stop=button("急停锁定",Color.rgb(174,47,58));fixed(bar,stop,94,42);
        connect.setOnClickListener(v->{if(link==null)choose();else disconnect("已断开 · 主控状态未确认");});
        unlock.setOnClickListener(v->{
            if(armed){stopDriving();return;}
            if(link!=null && stick.centered() && !arming){arming=true;link.unlock();status.setText("等待主控解锁确认");}
            render();
        });
        stop.setOnClickListener(v->stopDriving());
        status=text("未连接 · 选择小车蓝牙后核验主控",12,MUTED);status.setSingleLine();status.setEllipsize(TextUtils.TruncateAt.END);
        root.addView(status,new LinearLayout.LayoutParams(-1,dp(24)));

        LinearLayout main=row();main.setGravity(Gravity.TOP);root.addView(main,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout driveCard=card(main,1.25f);
        LinearLayout driveHead=row();driveCard.addView(driveHead,new LinearLayout.LayoutParams(-1,dp(34)));
        driveHead.addView(text("底盘摇杆",16,FG),new LinearLayout.LayoutParams(0,-2,1));
        rotate=toggle("平移","旋转",false);fixed(driveHead,rotate,68,32);
        rotate.setOnClickListener(v->{stick.center();feedback.setText(rotate.isChecked()?"旋转模式：左右转车身，上下前后":"平移模式：左右横移，上下前后");});
        stick=new JoystickView(this,(x,y)->{stickX=x;stickY=y;sendDrive();});
        driveCard.addView(stick,new LinearLayout.LayoutParams(-1,0,1));

        LinearLayout actions=card(main,.70f);
        ScrollView actionScroll=new ScrollView(this);actionScroll.setFillViewport(true);actionScroll.setVerticalScrollBarEnabled(false);
        actions.addView(actionScroll,new LinearLayout.LayoutParams(-1,-1));
        LinearLayout actionButtons=new LinearLayout(this);actionButtons.setOrientation(LinearLayout.VERTICAL);actionScroll.addView(actionButtons);
        TextView modeTitle=text("点击切换",14,MUTED);modeTitle.setGravity(Gravity.CENTER);actionButtons.addView(modeTitle);
        home=button("云台回中",Color.rgb(56,83,111));control(actionButtons,home,37);
        home.setOnClickListener(v->{gimbal.cancelGesture();if(link!=null){link.command('X',0);yaw=pitch=900;paintAngles();}});
        fireMode=toggle("模式：单次","模式：三连",false);control(actionButtons,fireMode,37);
        fireMode.setOnClickListener(v->feedback.setText(fireMode.isChecked()?"发射按钮：三连定时触发":"发射按钮：单次定时触发"));
        fire=button("发射",Color.rgb(168,64,47));control(actionButtons,fire,49);
        fire.setOnClickListener(v->{if(link!=null&&armed&&!stopPending)link.command('F',fireMode.isChecked()?2:1);});
        readback=toggle("回读：关","回读：开",false);control(actionButtons,readback,34);
        readback.setOnClickListener(v->lastQuery=0);

        LinearLayout gimbalCard=card(main,1.25f);
        LinearLayout gimbalHead=row();gimbalCard.addView(gimbalHead,new LinearLayout.LayoutParams(-1,dp(34)));
        gimbalHead.addView(text("云台滑动",16,FG),new LinearLayout.LayoutParams(0,-2,1));
        gimbalEnable=toggle("关闭","开启",true);fixed(gimbalHead,gimbalEnable,60,32);
        gimbalEnable.setOnClickListener(v->{gimbal.cancelGesture();render();});
        angles=text("",12,Color.rgb(255,196,105));gimbalCard.addView(angles,new LinearLayout.LayoutParams(-1,dp(22)));
        gimbal=new GimbalPad(this,(y,p)->{yaw=y;pitch=p;paintAngles();if(link!=null)link.aim(y,p);});
        gimbalCard.addView(gimbal,new LinearLayout.LayoutParams(-1,0,1));paintAngles();

        LinearLayout speedRow=row();root.addView(speedRow,new LinearLayout.LayoutParams(-1,dp(38)));
        speedLabel=text("轮速上限 30%",13,FG);fixed(speedRow,speedLabel,120,34);
        speed=new SeekBar(this);speed.setMax(100);speed.setProgress(30);speed.setProgressTintList(ColorStateList.valueOf(ACCENT));speed.setThumbTintList(ColorStateList.valueOf(ACCENT));
        speedRow.addView(speed,new LinearLayout.LayoutParams(0,dp(34),1));
        speedRow.addView(text("0–100%",12,MUTED));
        speed.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onStartTrackingTouch(SeekBar view){}
            public void onStopTrackingTouch(SeekBar view){}
            public void onProgressChanged(SeekBar view,int value,boolean user){
                speedPercent=value;speedLabel.setText("轮速上限 "+value+"%");sendDrive();
            }
        });
        feedback=text("轮速为电机输出比例 · 摇杆松手停车 · 云台松手保持目标",12,MUTED);feedback.setSingleLine();feedback.setEllipsize(TextUtils.TruncateAt.END);
        root.addView(feedback,new LinearLayout.LayoutParams(-1,dp(22)));
        render();
    }
    private void sendDrive(){
        if(link==null)return;
        int[] v=ControlMath.drive(stickX,stickY,rotate!=null&&rotate.isChecked(),speedPercent);
        link.vector(armed&&!stopPending?v[0]:0,armed&&!stopPending?v[1]:0,armed&&!stopPending?v[2]:0);
    }
    private void paintAngles(){
        if(angles!=null)angles.setText("Yaw "+yaw/10.0+"°  ·  Pitch "+pitch/10.0+"°");
        if(gimbal!=null)gimbal.targets(yaw,pitch);
    }
    private void stopDriving(){
        arming=false;if(stick!=null)stick.center();if(gimbal!=null)gimbal.cancelGesture();
        armed=false;stopPending=link!=null;if(link!=null){link.stop();status.setText("急停请求中 · 等待主控确认");}render();
    }
    private void render(){
        if(connect==null)return;
        boolean canUse=link!=null&&verified&&link.vehicleReady()&&!stopPending&&!link.stopPending();
        connect.setText(link==null?"连接":"断开");unlock.setChecked(armed);unlock.setEnabled(canUse&&!arming);stop.setEnabled(link!=null);
        stick.setEnabled(canUse&&armed);rotate.setEnabled(!stopPending);
        gimbalEnable.setEnabled(canUse);gimbal.setEnabled(canUse&&gimbalEnable.isChecked());
        home.setEnabled(canUse);fireMode.setEnabled(canUse);fire.setEnabled(canUse&&armed);readback.setEnabled(canUse);
    }
    private void choose(){
        if(link!=null||isFinishing())return;
        if(Build.VERSION.SDK_INT>=31&&checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)!=PackageManager.PERMISSION_GRANTED){
            requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT},5);return;
        }
        try{
            BluetoothAdapter adapter=getSystemService(BluetoothManager.class).getAdapter();
            if(adapter==null||!adapter.isEnabled()){status.setText("请先打开系统蓝牙");return;}
            ArrayList<BluetoothDevice> devices=new ArrayList<>(adapter.getBondedDevices());
            if(devices.isEmpty()){status.setText("先在系统设置里配对小车蓝牙模块");return;}
            String[] names=new String[devices.size()];
            for(int i=0;i<names.length;i++)names[i]=devices.get(i).getName()+" · "+devices.get(i).getAddress();
            new AlertDialog.Builder(this).setTitle("选择小车蓝牙模块").setItems(names,(dlg,i)->open(devices.get(i))).setNegativeButton("取消",null).show();
        }catch(Exception e){status.setText("蓝牙列表不可用："+e.getMessage());}
    }
    @Override public void onRequestPermissionsResult(int code,String[] names,int[] grants){
        super.onRequestPermissionsResult(code,names,grants);
        if(code==5&&grants.length>0){if(grants[0]==PackageManager.PERMISSION_GRANTED)ui.post(()->choose());else status.setText("需要附近设备权限");}
    }
    private void open(BluetoothDevice device){
        disconnect("准备连接");link=new Link(device,this);Link fresh=link;fresh.beat();render();
        status.setText("正在连接所选模块…");new Thread(fresh,"rm-control-spp").start();
        ui.postDelayed(()->{if(link==fresh&&fresh.initialCheckPending())disconnect("连接或车载功能核验超时");},12000);
    }
    private void disconnect(String reason){
        if(stick!=null)stick.center();if(gimbal!=null)gimbal.cancelGesture();
        Link old=link;link=null;armed=false;verified=false;stopPending=false;arming=false;
        if(old!=null)old.close();status.setText(reason);render();
    }
    @Override public void state(Link src,String message,boolean ok,boolean a){
        final long revision;final boolean pending;
        synchronized(src){revision=src.stopRevision();pending=src.stopPending();}
        ui.post(()->{
            if(link!=src||revision!=src.stopRevision()||pending!=src.stopPending())return;
            if(stopPending&&!pending){yaw=src.aimYaw();pitch=src.aimPitch();paintAngles();}
            verified=ok;armed=a&&!pending;stopPending=pending;
            if(armed||!ok)arming=false;
            if(!ok){stick.center();gimbal.cancelGesture();}
            if(ok&&!armed){yaw=src.aimYaw();pitch=src.aimPitch();paintAngles();}
            if(!armed)stick.center();
            status.setText(message.replace("\n","　"));render();
        });
    }
    @Override public void note(Link src,String message){ui.post(()->{if(link==src)feedback.setText(message);});}
    @Override public void ended(Link src,String reason){ui.post(()->{if(link==src)disconnect(reason);});}
    @Override public void onResume(){super.onResume();active=true;ui.removeCallbacks(pulse);ui.post(pulse);}
    @Override public void onPause(){active=false;ui.removeCallbacks(pulse);if(status!=null)disconnect("已暂停 · 手机已停发");super.onPause();}
    @Override public void onWindowFocusChanged(boolean focus){super.onWindowFocusChanged(focus);if(!focus&&link!=null)stopDriving();}
}
