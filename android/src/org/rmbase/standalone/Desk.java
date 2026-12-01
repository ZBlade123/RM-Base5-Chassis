package org.rmbase.standalone;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;

/**
 * 底盘版布局 + 车载层（云台 / 舵机 / 发射）。
 *
 * 沿用底盘版 5.2 的交互：按住方向键走、松手停，右上「急停并锁定」不滚动，
 * 急停后必须等主控确认锁定才允许再次解锁。右侧一栏是云台与发射，
 * 按住云台键连续微调，单发/三连要解锁后才能按。
 *
 * 只用标准控件，没有自绘 View，避免构造期 Context 相关的崩溃。
 */
public class Desk extends Activity implements Link.Sink {
    private static final int GIMBAL_STEP = 30;      /* 3.0° per tick */
    private static final int GIMBAL_TICK = 60;      /* ms */
    private static final int YAW_MIN = 100, YAW_MAX = 1700;
    private static final int PITCH_MIN = 200, PITCH_MAX = 1600;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private TextView status, gimbalText;
    private Button connect, unlock, stop, single, burst, home, follow;
    private final Button[] directions = new Button[7];
    private Link link;
    private int held;
    private boolean verified, armed, active, stopPending, followOn;
    private int yaw10 = 900, pitch10 = 900;
    private int nudge;                              /* -1 云台左, +1 云台右, -2 低头, +2 抬头 */
    private long lastGimbalSend;

    private int dp(int v) { return Math.round(getResources().getDisplayMetrics().density * v); }

    private final Runnable pulse = new Runnable() {
        public void run() {
            if (link != null) link.beat();
            if (active) ui.postDelayed(this, 50);
        }
    };
    private final Runnable nudgeRun = new Runnable() {
        public void run() {
            if (nudge == 0) return;
            long now = SystemClock.elapsedRealtime();
            if (now - lastGimbalSend >= GIMBAL_TICK) {
                lastGimbalSend = now;
                if (nudge == -1) yaw10 -= GIMBAL_STEP;
                if (nudge == 1) yaw10 += GIMBAL_STEP;
                if (nudge == -2) pitch10 -= GIMBAL_STEP;
                if (nudge == 2) pitch10 += GIMBAL_STEP;
                yaw10 = Math.max(YAW_MIN, Math.min(YAW_MAX, yaw10));
                pitch10 = Math.max(PITCH_MIN, Math.min(PITCH_MAX, pitch10));
                sendAim();
                paintGimbal();
            }
            ui.postDelayed(this, 20);
        }
    };

    private void sendAim() { if (link != null) link.aim(yaw10, pitch10); }
    private void paintGimbal() {
        if (gimbalText != null)
            gimbalText.setText("云台 Yaw " + (yaw10 / 10) + "." + Math.abs(yaw10 % 10) + "°　Pitch "
                    + (pitch10 / 10) + "." + Math.abs(pitch10 % 10) + "°");
    }

    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        try { buildUi(); }
        catch (Throwable t) {
            TextView crash = new TextView(this);
            crash.setText("启动失败：\n" + android.util.Log.getStackTraceString(t));
            crash.setTextColor(Color.WHITE);
            crash.setTextSize(12);
            crash.setBackgroundColor(Color.rgb(60, 0, 0));
            crash.setPadding(dp(12), dp(12), dp(12), dp(12));
            setContentView(crash);
        }
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(10), dp(6), dp(10), dp(6));
        root.setBackgroundColor(Color.rgb(245, 249, 250));
        setContentView(root);

        /* ---- 顶栏：标题 + 状态 + 急停（不随内容滚动） ---- */
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        root.addView(bar, new LinearLayout.LayoutParams(-1, dp(50)));
        TextView title = new TextView(this);
        title.setText("RM 底盘 V5");
        title.setTextSize(18);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        title.setTextColor(Color.rgb(22, 44, 58));
        bar.addView(title, new LinearLayout.LayoutParams(-2, -2));
        status = new TextView(this);
        status.setText("未连接");
        status.setTextSize(14);
        status.setTextColor(Color.rgb(30, 70, 90));
        status.setPadding(dp(12), 0, dp(8), 0);
        bar.addView(status, new LinearLayout.LayoutParams(0, -2, 1f));
        stop = button("急停并锁定", Color.rgb(164, 46, 50), Color.WHITE);
        bar.addView(stop, new LinearLayout.LayoutParams(dp(120), dp(44)));
        stop.setOnClickListener(v -> stopDriving());

        /* ---- 中间：左=行驶九宫格样按钮，右=云台与发射 ---- */
        LinearLayout main = new LinearLayout(this);
        main.setOrientation(LinearLayout.HORIZONTAL);
        root.addView(main, new LinearLayout.LayoutParams(-1, 0, 1f));

        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        main.addView(left, new LinearLayout.LayoutParams(0, -1, 3f));
        LinearLayout r1 = row(left);
        drive(r1, 5, "左转"); drive(r1, 1, "前进"); drive(r1, 6, "右转");
        LinearLayout r2 = row(left);
        drive(r2, 3, "左移"); drive(r2, 2, "后退"); drive(r2, 4, "右移");

        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.VERTICAL);
        main.addView(right, new LinearLayout.LayoutParams(0, -1, 2f));
        gimbalText = new TextView(this);
        gimbalText.setTextSize(13);
        gimbalText.setTextColor(Color.rgb(30, 70, 90));
        gimbalText.setGravity(Gravity.CENTER_VERTICAL);
        right.addView(gimbalText, new LinearLayout.LayoutParams(-1, dp(30)));
        gimbalText.setText("云台 Yaw 90.0°　Pitch 90.0°");

        LinearLayout g1 = row(right);
        nudgeButton(g1, -1, "云台左");
        nudgeButton(g1, 1, "云台右");
        LinearLayout g2 = row(right);
        nudgeButton(g2, 2, "抬头");
        nudgeButton(g2, -2, "低头");
        LinearLayout g3 = row(right);
        home = button("云台回中", Color.rgb(120, 160, 220), Color.WHITE);
        cell(g3, home);
        home.setOnClickListener(v -> {
            yaw10 = 900; pitch10 = 900;
            sendAim();
            if (link != null) link.command('X', 0);
            paintGimbal();
        });
        follow = button("跟随 关", Color.rgb(120, 160, 220), Color.WHITE);
        cell(g3, follow);
        follow.setOnClickListener(v -> {
            followOn = !followOn;
            follow.setText(followOn ? "跟随 开" : "跟随 关");
            if (link != null) link.command('G', followOn ? 1 : 0);
        });
        LinearLayout g4 = row(right);
        single = button("单发", Color.rgb(226, 92, 92), Color.WHITE);
        cell(g4, single);
        single.setOnClickListener(v -> fire(1));
        burst = button("三连", Color.rgb(226, 92, 92), Color.WHITE);
        cell(g4, burst);
        burst.setOnClickListener(v -> fire(2));

        /* ---- 底栏：连接 / 解锁 / 说明 ---- */
        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.HORIZONTAL);
        root.addView(bottom, new LinearLayout.LayoutParams(-1, dp(46)));
        connect = button("连接蓝牙", Color.rgb(88, 166, 230), Color.WHITE);
        cell(bottom, connect);
        connect.setOnClickListener(v -> { if (link == null) choose(); else disconnect("已断开 · 车辆状态未确认"); });
        unlock = button("解锁驾驶", Color.rgb(238, 200, 70), Color.rgb(40, 30, 0));
        cell(bottom, unlock);
        unlock.setOnClickListener(v -> {
            if (link != null && verified && !armed && !stopPending && held == 0) link.unlock();
        });
        Button help = button("说明", Color.rgb(150, 160, 170), Color.WHITE);
        cell(bottom, help);
        help.setOnClickListener(v -> showHelp());
        render();
    }

    private TextView text(String s, int size) {
        TextView v = new TextView(this);
        v.setText(s); v.setTextSize(size);
        v.setTextColor(Color.rgb(22, 44, 58));
        return v;
    }
    private Button button(String s, int bg, int fg) {
        Button b = new Button(this);
        b.setText(s);
        b.setTextSize(16);
        b.setAllCaps(false);
        b.setTextColor(fg);
        b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(bg));
        return b;
    }
    private LinearLayout row(LinearLayout parent) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setMotionEventSplittingEnabled(false);
        parent.addView(r, new LinearLayout.LayoutParams(-1, 0, 1f));
        return r;
    }
    private void cell(LinearLayout r, View v) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -1, 1f);
        p.setMargins(dp(2), dp(3), dp(2), dp(3));
        r.addView(v, p);
    }

    /** 按住走、松手停；手指滑出按钮也停。 */
    private void drive(LinearLayout r, int n, String label) {
        Button b = button(label, Color.rgb(120, 190, 170), Color.rgb(10, 40, 34));
        b.setTextSize(18);
        directions[n] = b;
        cell(r, b);
        b.setOnTouchListener((v, e) -> {
            int action = e.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                if (link != null && armed && held == 0) {
                    held = n;
                    b.setPressed(true);
                    link.direction(n);
                }
            } else if (action == MotionEvent.ACTION_MOVE && held == n
                    && (e.getX() < 0 || e.getY() < 0 || e.getX() > v.getWidth() || e.getY() > v.getHeight())) {
                release();
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                if (held == n) release();
            } else if (action == MotionEvent.ACTION_POINTER_DOWN) {
                stopDriving();
            }
            return true;
        });
    }

    /** 按住云台键 = 连续微调，松手立刻停。 */
    private void nudgeButton(LinearLayout r, int code, String label) {
        Button b = button(label, Color.rgb(242, 178, 74), Color.rgb(60, 34, 0));
        cell(r, b);
        b.setOnTouchListener((v, e) -> {
            int action = e.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                nudge = code;
                lastGimbalSend = 0;
                ui.removeCallbacks(nudgeRun);
                ui.post(nudgeRun);
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                nudge = 0;
                ui.removeCallbacks(nudgeRun);
            }
            return true;
        });
    }

    private void release() {
        if (held > 0 && directions[held] != null) directions[held].setPressed(false);
        held = 0;
        if (link != null) link.direction(0);
    }

    private void fire(int rounds) {
        if (link == null || !armed) { hint("先解锁再发射"); return; }
        link.command('F', rounds);
    }

    private void hint(String s) { if (status != null) status.setText(s); }

    private void stopDriving() {
        release();
        nudge = 0;
        ui.removeCallbacks(nudgeRun);
        armed = false;
        stopPending = true;
        if (link != null) {
            link.stop();
            status.setText("急停请求中 · 等待主控确认");
        }
        render();
    }

    private void render() {
        boolean canUse = link != null && verified && !stopPending;
        connect.setText(link == null ? "连接蓝牙" : "断开连接");
        unlock.setEnabled(canUse && !armed);
        stop.setEnabled(link != null);
        single.setEnabled(canUse && armed);
        burst.setEnabled(canUse && armed);
        home.setEnabled(canUse);
        follow.setEnabled(canUse);
        for (int i = 1; i < directions.length; i++)
            if (directions[i] != null) directions[i].setEnabled(canUse && armed);
        unlock.setText(armed ? "已解锁" : "解锁驾驶");
    }

    private void showHelp() {
        new AlertDialog.Builder(this)
                .setTitle("怎么用")
                .setMessage("1. 先在系统蓝牙里配对 JDY-31（PIN 1234）。\n"
                        + "2. 点「连接蓝牙」选设备，等状态出现「主控已确认 · 停车锁定」。\n"
                        + "3. 点「解锁驾驶」，方向键变亮后才能走；按住走、松手停。\n"
                        + "4. 云台：按住「云台左/右」「抬头/低头」连续微调，松手停在当前位置；「云台回中」回 90°。\n"
                        + "5. 「跟随」打开后，摇杆方向跟着云台转（云台系驱动）；关掉就是车体系。\n"
                        + "6. 「单发 / 三连」需要先解锁；三连是给 AEG 用的，单片单发容易卡半压缩位。\n"
                        + "7. 任何时候出问题先按右上「急停并锁定」，等主控确认后重新解锁。\n\n"
                        + "固件必须是 Base5-Car-*.hex（带云台与发射）；烧纯底盘版时云台/发射按钮会提示无应答。")
                .setPositiveButton("知道了", null)
                .show();
    }

    /* ---------------- 蓝牙 ---------------- */

    private void choose() {
        if (link != null || isFinishing()) return;
        if (Build.VERSION.SDK_INT >= 31
                && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[] { Manifest.permission.BLUETOOTH_CONNECT }, 5);
            return;
        }
        try {
            BluetoothAdapter adapter = getSystemService(BluetoothManager.class).getAdapter();
            if (adapter == null || !adapter.isEnabled()) { status.setText("请在手机设置中打开蓝牙"); return; }
            ArrayList<BluetoothDevice> devices = new ArrayList<>(adapter.getBondedDevices());
            if (devices.isEmpty()) { status.setText("请先在系统蓝牙设置中配对 JDY-31"); return; }
            String[] names = new String[devices.size()];
            for (int i = 0; i < names.length; i++) {
                BluetoothDevice dev = devices.get(i);
                String addr = dev.getAddress();
                names[i] = (dev.getName() == null ? "蓝牙设备" : dev.getName()) + " · " + addr.substring(Math.max(0, addr.length() - 5));
            }
            new AlertDialog.Builder(this).setTitle("选择已配对的 JDY-31")
                    .setItems(names, (dlg, i) -> open(devices.get(i)))
                    .setNegativeButton("取消", null).show();
        } catch (Exception e) {
            status.setText("蓝牙设备列表不可用：" + e.getMessage());
        }
    }

    @Override public void onRequestPermissionsResult(int code, String[] names, int[] grants) {
        super.onRequestPermissionsResult(code, names, grants);
        if (code == 5 && grants.length > 0) {
            if (grants[0] == PackageManager.PERMISSION_GRANTED) ui.post(this::choose);
            else status.setText("需要「附近的设备」权限才能列出已配对模块");
        }
    }

    private void open(BluetoothDevice dev) {
        disconnect("准备连接");
        final Link fresh = new Link(dev, this);
        link = fresh;
        stopPending = false;
        fresh.beat();
        status.setText("正在连接所选模块…");
        render();
        new Thread(fresh, "base-spp").start();
        ui.postDelayed(() -> { if (link == fresh && !verified) disconnect("连接或身份核验超时"); }, 12000);
    }

    private void disconnect(String reason) {
        release();
        nudge = 0;
        ui.removeCallbacks(nudgeRun);
        Link old = link;
        link = null;
        armed = false;
        verified = false;
        if (old != null) old.close();
        status.setText(reason);
        render();
    }

    @Override public void state(Link src, String msg, boolean ok, boolean a) {
        ui.post(() -> {
            if (link != src) return;
            verified = ok;
            armed = a;
            if (stopPending && !a) stopPending = false;    /* 主控回了锁定态，急停才算确认 */
            if (!armed) release();
            status.setText(msg.replace("\n", "　"));
            render();
        });
    }
    @Override public void ended(Link src, String reason) { ui.post(() -> { if (link == src) disconnect(reason); }); }
    @Override public void note(Link src, String msg) { ui.post(() -> { if (link == src) status.setText(msg.replace("\n", "　")); }); }

    @Override public void onResume() {
        super.onResume();
        active = true;
        ui.removeCallbacks(pulse);
        ui.post(pulse);
    }
    @Override public void onPause() {
        active = false;
        ui.removeCallbacks(pulse);
        if (link != null) disconnect("已暂停 · 手机已停发，车辆状态未确认");
        super.onPause();
    }
    @Override public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus);
        if (!focus && link != null) stopDriving();
    }
}