package org.rmbase.standalone;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Gamepad-style desk for the Base5 car.
 *
 * Two on-screen sticks (left = drive, right = gimbal) plus the launcher and the
 * safety switches. Everything is streamed as vehicle-layer frames: V/Z for the
 * analog chassis and Y/P for the absolute gimbal angle, so the phone drives the
 * car the same way a real RM infantry controller does.
 */
public class Desk extends Activity implements Link.Sink {
    private static final int REQ_BT = 41;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private TextView status, hud;
    private Button connectBtn, armBtn, stopBtn, fireBtn, burstBtn, homeBtn, followBtn, gearBtn;
    private Stick drive, gimbal;
    private Link link;
    private boolean verified, armed, followOn;
    private int gear = 1, yaw10 = 900, pitch10 = 900, echoYaw = 900, echoPitch = 900, echoShot = 0;
    private long lastTick;
    private final float[] speedMul = { 0.30f, 0.60f, 1.00f };
    private final String[] speedName = { "慢速 30%", "中速 60%", "全速 100%" };

    private int dp(float v) { return Math.round(getResources().getDisplayMetrics().density * v); }

    private final Runnable tick = new Runnable() {
        public void run() {
            long now = SystemClock.elapsedRealtime();
            float dt = lastTick == 0 ? 0.02f : Math.min(0.08f, (now - lastTick) / 1000f);
            lastTick = now;
            if (link != null) {
                link.beat();
                float x = drive.nx(), y = drive.ny();
                float mul = speedMul[gear] * 1000f;
                link.vector(Math.round(-y * mul), Math.round(-x * mul));
                float gx = gimbal.nx(), gy = gimbal.ny();
                if (gx != 0f || gy != 0f) {
                    yaw10 = clamp10(yaw10 + Math.round(-gx * 2500f * dt));
                    pitch10 = clamp10(pitch10 + Math.round(-gy * 1800f * dt));
                    link.aim(yaw10, pitch10);
                }
                char letter = link.letter();
                int value = link.value();
                if (letter == 'y' || letter == 'j') echoYaw = value;
                if (letter == 'p' || letter == 'k') echoPitch = value;
                if (letter == 'f' || letter == 'l') echoShot = value;
            }
            paintHud();
            ui.postDelayed(this, 40);
        }
    };

    private static int clamp10(int v) { return v < 0 ? 0 : (v > 1800 ? 1800 : v); }

    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.rgb(10, 18, 26));
        setContentView(root);

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.VERTICAL);
        top.setPadding(dp(14), dp(10), dp(14), dp(4));
        status = label("未连接　先看 docs：手机连 JDY-31 的“传出”串口", 15, Color.rgb(180, 214, 226));
        hud = label("行驶摇杆：上下前后　左右平移　|　云台摇杆：上下俯仰　左右偏航", 13, Color.rgb(120, 168, 186));
        top.addView(status);
        top.addView(hud);
        root.addView(top, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));

        /* left stick: drive */
        drive = new Stick(Color.rgb(64, 190, 160), "行驶");
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(250), dp(250), Gravity.BOTTOM | Gravity.LEFT);
        lp.setMargins(dp(24), 0, 0, dp(20));
        root.addView(drive, lp);

        /* right stick: gimbal */
        gimbal = new Stick(Color.rgb(240, 176, 72), "云台");
        FrameLayout.LayoutParams rp = new FrameLayout.LayoutParams(dp(210), dp(210), Gravity.BOTTOM | Gravity.RIGHT);
        rp.setMargins(0, 0, dp(24), dp(28));
        root.addView(gimbal, rp);

        /* centre column: launcher + gimbal helpers */
        LinearLayout mid = new LinearLayout(this);
        mid.setOrientation(LinearLayout.HORIZONTAL);
        mid.setGravity(Gravity.CENTER);
        fireBtn = small("单发", Color.rgb(232, 96, 96));
        burstBtn = small("三连", Color.rgb(232, 96, 96));
        homeBtn = small("回中", Color.rgb(120, 160, 220));
        followBtn = small("跟谁", Color.rgb(120, 160, 220));
        gearBtn = small("中速 60%", Color.rgb(140, 200, 140));
        mid.addView(fireBtn); mid.addView(burstBtn); mid.addView(homeBtn); mid.addView(followBtn); mid.addView(gearBtn);
        FrameLayout.LayoutParams mp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        mp.setMargins(0, 0, 0, dp(46));
        root.addView(mid, mp);

        /* top-right: connection + safety */
        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.VERTICAL);
        right.setGravity(Gravity.RIGHT);
        right.setPadding(dp(10), dp(8), dp(14), dp(8));
        connectBtn = small("连接蓝牙", Color.rgb(90, 170, 230));
        armBtn = small("解锁", Color.rgb(240, 210, 90));
        stopBtn = small("急停", Color.rgb(220, 70, 70));
        right.addView(connectBtn); right.addView(armBtn); right.addView(stopBtn);
        root.addView(right, new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.RIGHT));

        connectBtn.setOnClickListener(v -> { if (link == null) choose(); else disconnect("已断开"); });
        armBtn.setOnClickListener(v -> { if (link != null && verified && !armed) link.unlock(); });
        stopBtn.setOnClickListener(v -> stopDriving());
        fireBtn.setOnClickListener(v -> fire(1));
        burstBtn.setOnClickListener(v -> fire(2));
        homeBtn.setOnClickListener(v -> { yaw10 = 900; pitch10 = 900; if (link != null) link.aim(900, 900); send('X', 0); });
        followBtn.setOnClickListener(v -> {
            followOn = !followOn;
            followBtn.setText(followOn ? "跟随开" : "跟谁");
            send('G', followOn ? 1 : 0);
        });
        gearBtn.setOnClickListener(v -> {
            gear = (gear + 1) % 3;
            gearBtn.setText(speedName[gear]);
        });
        render();
        askPermissions();
    }

    private void fire(int rounds) {
        if (link == null || !armed) { note("先解锁再发射"); return; }
        send('F', rounds);
    }
    private void note(String s) { if (hud != null) hud.setText(s); }
    private void send(char op, int value) { if (link != null && verified) link.command(op, value); }
    private void stopDriving() {
        if (link != null) link.stop();
        armed = false;
        if (drive != null) drive.reset();
        if (gimbal != null) gimbal.reset();
        render();
    }

    private TextView label(String s, int size, int colour) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextSize(size); t.setTextColor(colour);
        return t;
    }
    private Button small(String s, int colour) {
        Button b = new Button(this);
        b.setText(s); b.setTextSize(15); b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(colour));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(78), dp(52));
        p.setMargins(dp(4), dp(4), dp(4), dp(4));
        b.setLayoutParams(p);
        return b;
    }
    private void paintHud() {
        if (hud == null) return;
        hud.setText("云台目标 Yaw " + (yaw10 / 10.0f) + "°　Pitch " + (pitch10 / 10.0f)
                + "°　回读 Yaw " + (echoYaw / 10.0f) + "°　Pitch " + (echoPitch / 10.0f)
                + "°　发射 " + echoShot + " 发");
    }
    private void render() {
        connectBtn.setText(link == null ? "连接蓝牙" : "断开连接");
        armBtn.setEnabled(verified && !armed);
        stopBtn.setEnabled(link != null);
        fireBtn.setEnabled(armed);
        burstBtn.setEnabled(armed);
        homeBtn.setEnabled(verified);
        followBtn.setEnabled(verified);
        armBtn.setText(armed ? "已解锁" : "解锁");
    }

    /* ---------------- bluetooth ---------------- */

    private void askPermissions() {
        if (Build.VERSION.SDK_INT < 23) return;
        List<String> want = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= 31) {
            if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED)
                want.add(Manifest.permission.BLUETOOTH_CONNECT);
            if (checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) != PackageManager.PERMISSION_GRANTED)
                want.add(Manifest.permission.BLUETOOTH_SCAN);
        } else if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            want.add(Manifest.permission.ACCESS_FINE_LOCATION);
        }
        if (!want.isEmpty()) requestPermissions(want.toArray(new String[0]), REQ_BT);
    }

    private void choose() {
        BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
        if (adapter == null) { note("这台手机没有经典蓝牙"); return; }
        if (!adapter.isEnabled()) { note("请先打开手机蓝牙，并在系统设置里和 JDY-31/HC-05 配对"); return; }
        Set<BluetoothDevice> paired = adapter.getBondedDevices();
        if (paired == null || paired.isEmpty()) { note("没有已配对的设备：先去系统蓝牙里配对 HC-05 / JDY-31（PIN 1234）"); return; }
        final List<BluetoothDevice> list = new ArrayList<>(paired);
        String[] names = new String[list.size()];
        for (int i = 0; i < list.size(); i++) names[i] = list.get(i).getName() + "\n" + list.get(i).getAddress();
        new AlertDialog.Builder(this).setTitle("选择蓝牙串口模块").setItems(names, (d, which) -> connect(list.get(which))).show();
    }

    private void connect(BluetoothDevice device) {
        disconnect(null);
        link = new Link(device, this);
        link.beat();
        render();
        new Thread(link, "base-spp").start();
        ui.post(tick);
        status.setText("正在连接 " + device.getName());
    }
    private void disconnect(String why) {
        ui.removeCallbacks(tick);
        Link old = link;
        link = null;
        if (old != null) old.close();
        verified = false; armed = false; lastTick = 0;
        render();
        if (why != null) status.setText(why);
    }

    /* ---------------- Link.Sink ---------------- */

    @Override public void state(Link source, String text, boolean ok, boolean unlocked) {
        ui.post(() -> {
            verified = ok; armed = unlocked;
            status.setText(text);
            render();
        });
    }
    @Override public void ended(Link source, String reason) {
        ui.post(() -> {
            link = null; verified = false; armed = false;
            ui.removeCallbacks(tick);
            status.setText("连接结束：" + reason);
            render();
        });
    }
    @Override public void note(Link source, String text) {
        ui.post(() -> hud.setText(text));
    }

    @Override protected void onPause() {
        super.onPause();
        if (link != null) link.stop();
        armed = false;
        ui.removeCallbacks(tick);
        render();
    }
    @Override protected void onResume() {
        super.onResume();
        if (link != null) ui.post(tick);
    }

    /** Round joystick: reports -1..1 on each axis, remembers its own finger. */
    static final class Stick extends View {
        private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint face = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint knob = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final String caption;
        private float nx, ny;
        private int pointer = -1;

        Stick(int colour, String caption) {
            super(null);
            this.caption = caption;
            ring.setStyle(Paint.Style.STROKE);
            ring.setStrokeWidth(6f);
            ring.setColor(colour);
            face.setColor(Color.argb(46, Color.red(colour), Color.green(colour), Color.blue(colour)));
            knob.setColor(colour);
            text.setColor(colour);
            text.setTextSize(34f);
            text.setFakeBoldText(true);
        }
        float nx() { return nx; }
        float ny() { return ny; }
        void reset() { nx = 0; ny = 0; pointer = -1; invalidate(); }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            float cx = w / 2f, cy = h / 2f;
            float r = Math.min(w, h) / 2f - 8f;
            c.drawCircle(cx, cy, r, face);
            c.drawCircle(cx, cy, r, ring);
            c.drawLine(cx - r * 0.5f, cy, cx + r * 0.5f, cy, ring);
            c.drawLine(cx, cy - r * 0.5f, cx, cy + r * 0.5f, ring);
            c.drawCircle(cx + nx * r * 0.6f, cy + ny * r * 0.6f, r * 0.30f, knob);
            c.drawText(caption, cx - text.measureText(caption) / 2f, cy + r + 26f, text);
        }
        @Override public boolean onTouchEvent(MotionEvent e) {
            float cx = getWidth() / 2f, cy = getHeight() / 2f;
            float r = Math.min(getWidth(), getHeight()) / 2f - 8f;
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                case MotionEvent.ACTION_POINTER_DOWN: {
                    int idx = e.getActionIndex();
                    if (pointer != -1) break;
                    float dx = e.getX(idx) - cx, dy = e.getY(idx) - cy;
                    if (Math.hypot(dx, dy) > r) break;
                    pointer = e.getPointerId(idx);
                    track(dx, dy, r);
                    break;
                }
                case MotionEvent.ACTION_MOVE: {
                    int idx = e.findPointerIndex(pointer);
                    if (idx < 0) break;
                    track(e.getX(idx) - cx, e.getY(idx) - cy, r);
                    break;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                case MotionEvent.ACTION_POINTER_UP: {
                    int idx = e.getActionIndex();
                    if (e.getPointerId(idx) != pointer) break;
                    reset();
                    break;
                }
            }
            return true;
        }
        private void track(float dx, float dy, float r) {
            float len = (float) Math.hypot(dx, dy);
            float k = len > r ? r / len : 1f;
            nx = dx * k / r;
            ny = dy * k / r;
            invalidate();
        }
    }
}