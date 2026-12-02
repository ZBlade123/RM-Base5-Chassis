package org.rmbase.linkcheck;

import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.*;
import android.content.pm.PackageManager;
import android.os.*;
import android.widget.*;
import java.io.*;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.UUID;

public final class CheckActivity extends Activity {
    private static final String PERMISSION="android.permission.BLUETOOTH_CONNECT";
    private static final UUID SPP=UUID.fromString("00001101-0000-1000-8000-00805f9b34fb");
    private static final String[] PHASE={"等待主控报到：尚未收到字节", "收到数据，未识别自检固件", "已收到主控报到，等待握手回包", "本次双向握手通过", "主控数据已中断"};
    private final Handler ui=new Handler(Looper.getMainLooper());
    private TextView status, details; private Button action; private Session current;

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        LinearLayout box=new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL);
        int pad=Math.round(20*getResources().getDisplayMetrics().density); box.setPadding(pad,pad,pad,pad);
        status=new TextView(this); status.setTextSize(21); box.addView(status);
        details=new TextView(this); details.setPadding(0,pad,0,pad); box.addView(details);
        action=new Button(this); box.addView(action); action.setOnClickListener(v->{if(current!=null) end(current,"已手动断开"); else select();});
        status.setText("未连接"); details.setText("PCB1103 · 蓝牙串口"); action.setText("选择已配对设备"); setContentView(box);
    }
    private void select() {
        if(Build.VERSION.SDK_INT>=31 && checkSelfPermission(PERMISSION)!=PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{PERMISSION},1); return;
        }
        try {
            BluetoothAdapter adapter=getSystemService(BluetoothManager.class).getAdapter();
            if(adapter==null || !adapter.isEnabled()) { status.setText("系统蓝牙未开启或不可用"); return; }
            ArrayList<BluetoothDevice> devices=new ArrayList<>(adapter.getBondedDevices());
            if(devices.isEmpty()) { status.setText("系统没有已配对的蓝牙设备"); return; }
            String[] labels=new String[devices.size()];
            for(int i=0;i<labels.length;i++) labels[i]=devices.get(i).getName()+"\n"+devices.get(i).getAddress();
            new AlertDialog.Builder(this).setTitle("已配对设备").setItems(labels,(d,i)->start(devices.get(i))).show();
        } catch(SecurityException e) { status.setText("没有访问蓝牙设备的权限"); }
    }
    @Override public void onRequestPermissionsResult(int n,String[] p,int[] r) {
        super.onRequestPermissionsResult(n,p,r);
        if(n==1 && r.length>0 && r[0]==PackageManager.PERMISSION_GRANTED) select();
        else status.setText("未获得附近设备权限");
    }
    private void start(BluetoothDevice device) {
        try {
            Session s=new Session(device); current=s; action.setText("断开连接"); refresh.run();
            new Thread(s,"linkcheck-spp").start();
        } catch(IOException | SecurityException e) { status.setText("无法打开蓝牙："+e.getMessage()); }
    }
    private final Runnable refresh=new Runnable(){ public void run(){
        Session s=current; if(s==null)return; long now=SystemClock.elapsedRealtime();
        if(!s.open && now-s.startTime>=12000){end(s,"蓝牙通道连接超时");return;}
        int phase=s.probe.phase(now);
        status.setText(s.open ? PHASE[phase] : "正在打开蓝牙通道");
        details.setText(s.counts()); ui.postDelayed(this,250);
    }};
    private void end(Session s,String why) {
        if(current!=s)return; current=null; ui.removeCallbacks(refresh);
        try{s.socket.close();}catch(IOException ignored){}
        status.setText(why); details.setText(s.counts()); action.setText("选择已配对设备");
    }
    @Override protected void onStop(){if(current!=null)end(current,"已离开自检界面，连接已关闭");super.onStop();}

    private final class Session implements Runnable {
        final BluetoothSocket socket; final String name; final long startTime=SystemClock.elapsedRealtime();
        final Probe probe=new Probe(new SecureRandom().nextInt()); volatile boolean open; volatile int sent;
        Session(BluetoothDevice device) throws IOException {
            name=device.getName(); socket=device.createRfcommSocketToServiceRecord(SPP);
        }
        String counts(){return name+"\n手机收到 "+probe.bytes()+" 字节  ·  已发握手 "+sent+" 次";}
        public void run(){
            String reason;
            try {
                socket.connect(); InputStream in=socket.getInputStream(); OutputStream out=socket.getOutputStream(); open=true;
                byte[] chunk=new byte[128]; int n;
                while((n=in.read(chunk))!=-1) {
                    long now=SystemClock.elapsedRealtime();
                    for(int i=0;i<n;i++) probe.feed(chunk[i]&255,now);
                    byte[] ask=probe.poll(now); if(ask!=null){out.write(ask);out.flush();sent++;}
                }
                reason="对端已关闭蓝牙通道";
            } catch(IOException | SecurityException e){reason=(open?"蓝牙通道已断开：":"蓝牙连接失败：")+e.getMessage();}
            final String message=reason; ui.post(()->end(this,message));
        }
    }
}
