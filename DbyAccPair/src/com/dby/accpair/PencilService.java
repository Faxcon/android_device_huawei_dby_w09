/*
 * Copyright (C) 2026 Faxcon
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package com.dby.accpair;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothHidHost;
import android.bluetooth.BluetoothProfile;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Configuration;
import android.database.ContentObserver;
import android.net.LocalSocket;
import android.net.LocalSocketAddress;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.LocaleList;
import android.os.SystemClock;
import android.os.UserHandle;
import android.provider.Settings;
import android.util.Log;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.NumberFormat;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedList;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import java.util.UUID;

public class PencilService extends Service {
    private static final String TAG = "DbyPencilSvc";
    private static final String SOCKET_NAME = "dby_acc_pair";
    private static final String CHANNEL_ID = "dby_pencil";
    private static final int NOTIF_ID = 0x50454e;

    private static final UUID UUID_BATTERY_SVC =
            UUID.fromString("0000180f-0000-1000-8000-00805f9b34fb");
    private static final UUID UUID_BATTERY_CHAR =
            UUID.fromString("00002a19-0000-1000-8000-00805f9b34fb");
    private static final UUID UUID_HPP_SVC =
            UUID.fromString("0000fe40-cc7a-482a-984a-7f2ed5b3e512");
    private static final UUID UUID_HPP_WRITE_STD =
            UUID.fromString("0000fe41-cc7a-482a-984a-7f2ed5b3e512");
    private static final UUID UUID_HPP_NOTIFY_STD =
            UUID.fromString("0000fe42-cc7a-482a-984a-7f2ed5b3e512");
    private static final UUID UUID_HPP_WRITE_CD52 =
            UUID.fromString("0000fe41-8e22-4541-9d4c-21edae82edff");
    private static final UUID UUID_HPP_NOTIFY_CD52 =
            UUID.fromString("0000fe42-8e22-4541-9d4c-21edae82edff");
    private static final UUID UUID_CCCD =
            UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");

    private static final class TpEvent {
        final int eventClass;
        final int eventCode;
        final String extraInfo;

        TpEvent(int eventClass, int eventCode, String extraInfo) {
            this.eventClass = eventClass;
            this.eventCode = eventCode;
            this.extraInfo = extraInfo;
        }
    }

    /** How long after docking a level that arrives late may still open the popup. */
    private static final long POPUP_WAIT_MS = 10_000;

    /** The pen sends its level right after its notifications are enabled. If not, ask again. */
    private static final long BATTERY_WAIT_MS = 5_000;
    private static final int BATTERY_MAX_RETRIES = 3;

    /** A pairing that fails this soon after docking is tried again. */
    private static final long BOND_RETRY_WINDOW_MS = 30_000;
    private static final long BOND_RETRY_DELAY_MS = 1_500;
    private static final int BOND_MAX_RETRIES = 2;

    private enum OpType { WRITE_CHAR, WRITE_DESC }

    private static final class GattOp {
        final OpType type;
        final BluetoothGattCharacteristic ch;
        final BluetoothGattDescriptor desc;
        final byte[] value;

        GattOp(OpType type, BluetoothGattCharacteristic ch,
               BluetoothGattDescriptor desc, byte[] value) {
            this.type = type;
            this.ch = ch;
            this.desc = desc;
            this.value = value;
        }
    }

    private HandlerThread mThread;
    private Handler mHandler;
    private NotificationManager mNotifMgr;
    private volatile OutputStream mSocketOut;
    private volatile boolean mRunning = true;

    private final Object mLock = new Object();
    private final Set<String> mKnownPencilMacs = new HashSet<>();
    private final LinkedList<GattOp> mGattQueue = new LinkedList<>();
    private boolean mGattOpInFlight = false;
    private final Runnable mOpTimeoutRunnable = () -> {
        synchronized (mLock) {
            if (mGattOpInFlight) {
                Log.w(TAG, "GATT op timeout, advancing queue");
                mGattOpInFlight = false;
                runNextGattOpLocked();
            }
        }
    };

    private BluetoothGatt mGatt;
    private BluetoothDevice mPencilDevice;
    private BluetoothGattCharacteristic mHppWriteChar;
    private boolean mHppReady = false;
    private int mRetryCount = 0;
    private int mBatteryPct = -1;
    private boolean mCharging = false;
    private BluetoothGattDescriptor mBatteryCccd;
    private int mBatteryRetries = 0;
    private final Runnable mBatteryCheckRunnable = this::checkBattery;
    private BatteryPopup mPopup;
    private BluetoothPrompt mBtPrompt;
    private LocaleList mLocales;
    private String mPendingMac;
    private String mPendingModel;
    private KeyboardHelper mKeyboard;
    private MiracastHelper mMiracast;
    private WifiCountryHelper mWifiCountry;
    private HistenHelper mHisten;
    private long mPopupUntil = 0;
    private String mDockedModel = "";
    private long mBondRetryUntil = 0;
    private int mBondRetries = 0;

    private TpEvent mLastTpParam;
    private final Map<Integer, TpEvent> mLastFreq = new HashMap<>();
    private TpEvent mLastBright;

    @Override
    public void onCreate() {
        super.onCreate();
        Log.i(TAG, "PencilService created");
        mThread = new HandlerThread("DbyPencilThread");
        mThread.start();
        mHandler = new Handler(mThread.getLooper());

        mPopup = new BatteryPopup(this);
        mBtPrompt = new BluetoothPrompt(this);
        CoverSettingsProvider.updateVisibility(this);

        mLocales = getResources().getConfiguration().getLocales();
        mNotifMgr = getSystemService(NotificationManager.class);
        createNotificationChannel();

        IntentFilter filter = new IntentFilter();
        filter.addAction(BluetoothAdapter.ACTION_STATE_CHANGED);
        filter.addAction(BluetoothDevice.ACTION_ACL_CONNECTED);
        filter.addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED);
        filter.addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED);
        filter.addAction(BluetoothHidHost.ACTION_CONNECTION_STATE_CHANGED);
        registerReceiver(mBtReceiver, filter);

        mKeyboard = new KeyboardHelper(this, mHandler);
        mKeyboard.start();
        mMiracast = new MiracastHelper(this, mHandler);
        mMiracast.start();
        mWifiCountry = new WifiCountryHelper(this, mHandler);
        mWifiCountry.start();
        mHisten = new HistenHelper(this, mHandler);
        mHisten.start();

        getContentResolver().registerContentObserver(
                Settings.Secure.getUriFor(Settings.Secure.DOUBLE_TAP_TO_WAKE), false,
                mTapToWakeObserver, UserHandle.USER_ALL);

        Thread ipcThread = new Thread(this::ipcLoop, "DbyAccPairIpc");
        ipcThread.setDaemon(true);
        ipcThread.start();

        mHandler.postDelayed(this::scanBondedDevices, 2000);
    }

    private void createNotificationChannel() {
        if (mNotifMgr == null) return;
        NotificationChannel ch = new NotificationChannel(
                CHANNEL_ID, getString(R.string.pen_channel), NotificationManager.IMPORTANCE_LOW);
        ch.setShowBadge(false);
        ch.setSound(null, null);
        ch.enableVibration(false);
        mNotifMgr.createNotificationChannel(ch);
    }

    /** The language may have changed. */
    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (mLocales.equals(newConfig.getLocales())) return;
        mLocales = newConfig.getLocales();
        createNotificationChannel();
        synchronized (mLock) {
            notifyBatteryLocked();
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        return START_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {
        mRunning = false;
        try {
            unregisterReceiver(mBtReceiver);
        } catch (Throwable ignored) {}
        getContentResolver().unregisterContentObserver(mTapToWakeObserver);
        disconnectGatt("service destroy");
        mKeyboard.stop();
        mMiracast.stop();
        mWifiCountry.stop();
        mHisten.stop();
        mPopup.hide();
        mBtPrompt.reset();
        if (mThread != null) {
            mThread.quitSafely();
        }
        super.onDestroy();
    }

    private void ipcLoop() {
        while (mRunning) {
            LocalSocket sock = new LocalSocket();
            try {
                sock.connect(new LocalSocketAddress(SOCKET_NAME, LocalSocketAddress.Namespace.ABSTRACT));
                Log.i(TAG, "Connected to daemon socket " + SOCKET_NAME);
                mSocketOut = sock.getOutputStream();

                sendTapToWake();
                synchronized (mLock) {
                    if (mHppReady) {
                        sendDaemonCmd("STYLUS 2");
                    }
                }

                BufferedReader br = new BufferedReader(
                        new InputStreamReader(sock.getInputStream(), StandardCharsets.UTF_8));
                String line;
                while (mRunning && (line = br.readLine()) != null) {
                    handleDaemonLine(line.trim());
                }
            } catch (IOException e) {
                Log.w(TAG, "Daemon IPC error: " + e.getMessage());
            } finally {
                mSocketOut = null;
                try { sock.close(); } catch (IOException ignored) {}
            }
            if (mRunning) {
                try { Thread.sleep(2000); } catch (InterruptedException ignored) {}
            }
        }
    }

    private final ContentObserver mTapToWakeObserver = new ContentObserver(null) {
        @Override
        public void onChange(boolean selfChange) {
            sendTapToWake();
        }
    };

    /** The power HAL is a stock blob without tap to wake, so the daemon sets the touch driver. */
    private void sendTapToWake() {
        boolean on = Settings.Secure.getIntForUser(getContentResolver(),
                Settings.Secure.DOUBLE_TAP_TO_WAKE, 0, UserHandle.USER_CURRENT) != 0;
        sendDaemonCmd("DT2W " + (on ? 1 : 0));
    }

    private void sendDaemonCmd(String cmd) {
        final OutputStream out = mSocketOut;
        if (out == null) {
            Log.w(TAG, "sendDaemonCmd dropped (no socket): " + cmd);
            return;
        }
        mHandler.post(() -> {
            try {
                OutputStream os = mSocketOut;
                if (os != null) {
                    os.write((cmd + "\n").getBytes(StandardCharsets.UTF_8));
                    os.flush();
                    Log.i(TAG, "Sent daemon cmd: " + cmd);
                }
            } catch (IOException e) {
                Log.w(TAG, "Failed to send daemon cmd '" + cmd + "': " + e.getMessage());
            }
        });
    }

    private void handleDaemonLine(String line) {
        if (line.isEmpty()) return;
        Log.d(TAG, "Daemon line: " + line);
        String[] parts = line.split(" ");
        if ("PAIR".equals(parts[0]) && parts.length >= 2) {
            String mac = parts[1].toUpperCase(Locale.ROOT);
            String model = parts.length >= 3 ? parts[2] : "";
            String devno = parts.length >= 4 ? parts[3] : "";
            if ("1".equals(devno) || model.toLowerCase(Locale.ROOT).startsWith("1b01")) {
                synchronized (mLock) {
                    mKnownPencilMacs.add(mac);
                }
                onPencilDocked(mac);
                allowBondRetries(model);
            }
            BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
            if (adapter != null && !adapter.isEnabled()) {
                onDockedWithoutBluetooth(mac, model, devno);
            } else {
                initiateBond(mac, model);
            }
        } else if ("TP_EVENT".equals(parts[0]) && parts.length >= 4) {
            try {
                int evClass = Integer.parseInt(parts[1]);
                int evCode = Integer.parseInt(parts[2]);
                String extra = "-".equals(parts[3]) ? "" : parts[3];
                TpEvent ev = new TpEvent(evClass, evCode, extra);
                onTpEvent(ev);
            } catch (NumberFormatException e) {
                Log.w(TAG, "Invalid TP_EVENT: " + line);
            }
        }
    }

    private void onDockedWithoutBluetooth(String mac, String model, String devno) {
        boolean pen;
        synchronized (mLock) {
            pen = mKnownPencilMacs.contains(mac);
        }
        // Set while Bluetooth is still starting, for example during boot.
        if (Settings.Global.getInt(getContentResolver(), Settings.Global.BLUETOOTH_ON, 0) != 0
                && Settings.Global.getInt(getContentResolver(),
                        Settings.Global.AIRPLANE_MODE_ON, 0) == 0) {
            connectWhenBluetoothIsOn(mac, model);
        } else if (pen || "2".equals(devno)) {
            mBtPrompt.show(mac, pen, () -> {
                connectWhenBluetoothIsOn(mac, model);
                boolean ok = BluetoothAdapter.getDefaultAdapter().enable();
                Log.i(TAG, "Turning on Bluetooth -> " + ok);
            });
        } else {
            Log.w(TAG, "BT disabled; cannot pair " + mac);
        }
    }

    private void connectWhenBluetoothIsOn(String mac, String model) {
        synchronized (mLock) {
            mPendingMac = mac;
            mPendingModel = model;
        }
    }

    private void connectPending() {
        String mac;
        String model;
        boolean pen;
        synchronized (mLock) {
            mac = mPendingMac;
            model = mPendingModel;
            mPendingMac = null;
            pen = mKnownPencilMacs.contains(mac);
        }
        if (mac == null) return;
        if (pen) {
            onPencilDocked(mac);
            allowBondRetries(model);
        }
        initiateBond(mac, model);
    }

    private void allowBondRetries(String model) {
        synchronized (mLock) {
            mDockedModel = model;
            mBondRetries = 0;
            mBondRetryUntil = SystemClock.elapsedRealtime() + BOND_RETRY_WINDOW_MS;
        }
    }

    private void onPencilBondChanged(BluetoothDevice dev, int state, int previous, int reason) {
        if (state == BluetoothDevice.BOND_BONDED) {
            synchronized (mLock) {
                // Pairing may take longer than the popup waits for the level.
                if (SystemClock.elapsedRealtime() < mBondRetryUntil) {
                    mPopupUntil = SystemClock.elapsedRealtime() + POPUP_WAIT_MS;
                }
                mBondRetryUntil = 0;
            }
            scheduleConnectGatt(dev, 600);
        } else if (state == BluetoothDevice.BOND_NONE) {
            // Our connection would keep the unpaired pen connected and in the way of a new pairing.
            mHandler.removeCallbacksAndEqualMessages(dev.getAddress());
            disconnectGatt("not paired");
            synchronized (mLock) {
                if (previous != BluetoothDevice.BOND_BONDING
                        || reason == BluetoothDevice.UNBOND_REASON_REMOVED
                        || SystemClock.elapsedRealtime() >= mBondRetryUntil
                        || mBondRetries >= BOND_MAX_RETRIES) {
                    return;
                }
                mBondRetries++;
                Log.i(TAG, "Pairing failed, trying again (#" + mBondRetries + ")");
            }
            mHandler.postDelayed(() -> initiateBond(dev.getAddress(), mDockedModel),
                    BOND_RETRY_DELAY_MS);
        }
    }

    private void initiateBond(String mac, String model) {
        BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
        if (adapter == null || !adapter.isEnabled()) {
            Log.w(TAG, "BT disabled; cannot pair " + mac);
            return;
        }
        try {
            BluetoothDevice dev = adapter.getRemoteDevice(mac);
            int bond = dev.getBondState();
            if (bond == BluetoothDevice.BOND_NONE) {
                boolean ok = dev.createBond(BluetoothDevice.TRANSPORT_AUTO);
                Log.i(TAG, "createBond(" + mac + ", model=" + model + ") -> " + ok);
            } else {
                Log.i(TAG, "Device " + mac + " bondState=" + bond);
                if (isPencilDevice(dev) && bond == BluetoothDevice.BOND_BONDED) {
                    scheduleConnectGatt(dev, 500);
                }
            }
        } catch (Throwable t) {
            Log.e(TAG, "initiateBond failed for " + mac, t);
        }
    }

    private void onTpEvent(TpEvent ev) {
        synchronized (mLock) {
            if (ev.eventClass == 2) {
                mLastTpParam = ev;
            } else if (ev.eventClass == 1) {
                mLastFreq.put(ev.eventCode, ev);
            } else if (ev.eventClass == 3) {
                mLastBright = ev;
            }
            if (mHppReady && mHppWriteChar != null && mGatt != null) {
                enqueueTpEventLocked(ev);
            }
        }
    }

    private void enqueueTpEventLocked(TpEvent ev) {
        byte[] pkt = HppProtocol.encodeTpEvent(ev.eventClass, ev.eventCode, ev.extraInfo);
        if (pkt == null || mHppWriteChar == null) return;
        Log.i(TAG, "HPP TX class=" + ev.eventClass + " code=" + ev.eventCode
                + " extra='" + ev.extraInfo + "' bytes=[" + HppProtocol.toHex(pkt) + "]");
        enqueueOpLocked(new GattOp(OpType.WRITE_CHAR, mHppWriteChar, null, pkt));
    }

    private void enqueueHppLocked(String what, byte[] pkt) {
        Log.i(TAG, "HPP TX " + what + " bytes=[" + HppProtocol.toHex(pkt) + "]");
        enqueueOpLocked(new GattOp(OpType.WRITE_CHAR, mHppWriteChar, null, pkt));
    }

    private boolean isPencilDevice(BluetoothDevice dev) {
        if (dev == null) return false;
        String addr = dev.getAddress();
        if (addr != null) {
            synchronized (mLock) {
                if (mKnownPencilMacs.contains(addr.toUpperCase(Locale.ROOT))) {
                    return true;
                }
            }
        }
        String name = null;
        try { name = dev.getName(); } catch (Throwable ignored) {}
        return name != null && name.toLowerCase(Locale.ROOT).contains("pencil");
    }

    private void scanBondedDevices() {
        BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
        if (adapter == null || !adapter.isEnabled()) return;
        Set<BluetoothDevice> bonded = adapter.getBondedDevices();
        if (bonded == null) return;
        for (BluetoothDevice dev : bonded) {
            if (isPencilDevice(dev)) {
                Log.i(TAG, "Found bonded pencil " + dev.getAddress() + " connected=" + dev.isConnected());
                if (dev.isConnected()) {
                    scheduleConnectGatt(dev, 300);
                }
            }
        }
    }

    private void scheduleConnectGatt(BluetoothDevice dev, long delayMs) {
        mHandler.removeCallbacksAndEqualMessages(dev.getAddress());
        mHandler.postDelayed(() -> connectGatt(dev), dev.getAddress(), delayMs);
    }

    private void connectGatt(BluetoothDevice dev) {
        // During pairing this would disturb it. BOND_BONDED calls again.
        if (dev.getBondState() != BluetoothDevice.BOND_BONDED) {
            Log.i(TAG, "Not paired, no GATT connection to " + dev.getAddress());
            return;
        }
        synchronized (mLock) {
            if (mGatt != null && mPencilDevice != null &&
                    dev.getAddress().equals(mPencilDevice.getAddress()) && mHppReady) {
                return;
            }
            disconnectGattLocked("reconnecting");
            mPencilDevice = dev;
            Log.i(TAG, "Connecting GATT (TRANSPORT_LE) to " + dev.getAddress());
            mGatt = dev.connectGatt(this, false, mGattCallback, BluetoothDevice.TRANSPORT_LE);
        }
    }

    private void disconnectGatt(String reason) {
        synchronized (mLock) {
            disconnectGattLocked(reason);
        }
    }

    private void disconnectGattLocked(String reason) {
        mHandler.removeCallbacks(mOpTimeoutRunnable);
        mGattQueue.clear();
        mGattOpInFlight = false;
        boolean wasReady = mHppReady;
        mHppReady = false;
        mHppWriteChar = null;
        mBatteryPct = -1;
        mCharging = false;
        mHandler.removeCallbacks(mBatteryCheckRunnable);
        mBatteryCccd = null;
        mBatteryRetries = 0;
        if (mGatt != null) {
            Log.i(TAG, "Closing GATT (" + reason + ")");
            try { mGatt.disconnect(); } catch (Throwable ignored) {}
            try { mGatt.close(); } catch (Throwable ignored) {}
            mGatt = null;
        }
        if (wasReady) {
            sendDaemonCmd("STYLUS 0");
        }
        if (mNotifMgr != null) {
            mNotifMgr.cancel(NOTIF_ID);
        }
    }

    private void enqueueOpLocked(GattOp op) {
        mGattQueue.add(op);
        if (!mGattOpInFlight) {
            runNextGattOpLocked();
        }
    }

    private void runNextGattOpLocked() {
        mHandler.removeCallbacks(mOpTimeoutRunnable);
        if (mGatt == null || mGattQueue.isEmpty()) {
            mGattOpInFlight = false;
            return;
        }
        GattOp op = mGattQueue.poll();
        boolean ok = false;
        try {
            if (op.type == OpType.WRITE_CHAR) {
                op.ch.setValue(op.value);
                ok = mGatt.writeCharacteristic(op.ch);
            } else if (op.type == OpType.WRITE_DESC) {
                op.desc.setValue(op.value);
                ok = mGatt.writeDescriptor(op.desc);
            }
        } catch (Throwable t) {
            Log.w(TAG, "GATT op exception: " + op.type, t);
            ok = false;
        }
        if (ok) {
            mGattOpInFlight = true;
            mHandler.postDelayed(mOpTimeoutRunnable, 3000);
        } else {
            Log.w(TAG, "GATT op failed to start: " + op.type);
            mGattOpInFlight = false;
            runNextGattOpLocked();
        }
    }

    private void onOpCompleted() {
        synchronized (mLock) {
            mGattOpInFlight = false;
            runNextGattOpLocked();
        }
    }

    private void onBatteryLevel(BluetoothDevice dev, byte[] value) {
        if (value == null || value.length < 1) return;
        int pct = value[0] & 0xff;
        if (pct > 100) {
            Log.w(TAG, "Ignoring invalid battery level " + pct);
            return;
        }
        synchronized (mLock) {
            mBatteryPct = pct;
            publishBatteryLocked(dev);
        }
    }

    /** After the first pairing the request can get lost, and the level stays unknown until a reconnect. */
    private void checkBattery() {
        synchronized (mLock) {
            if (mGatt == null || mBatteryCccd == null || mBatteryPct >= 0) return;
            if (mBatteryRetries >= BATTERY_MAX_RETRIES) {
                Log.w(TAG, "No battery level from the pen");
                return;
            }
            mBatteryRetries++;
            Log.i(TAG, "No battery level yet, enabling notifications again (#" + mBatteryRetries + ")");
            enqueueOpLocked(new GattOp(OpType.WRITE_DESC, null, mBatteryCccd,
                    BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE));
            mHandler.postDelayed(mBatteryCheckRunnable, BATTERY_WAIT_MS);
        }
    }

    private void onChargingChanged(BluetoothDevice dev, boolean charging) {
        synchronized (mLock) {
            mCharging = charging;
            publishBatteryLocked(dev);
        }
    }

    /** The pen started wireless charging on the tablet's edge. */
    private void onPencilDocked(String mac) {
        synchronized (mLock) {
            boolean connected = mGatt != null && mac.equals(mGatt.getDevice().getAddress());
            if (connected && mBatteryPct >= 0) {
                mPopup.show(mBatteryPct, mCharging);
            } else {
                mPopupUntil = SystemClock.elapsedRealtime() + POPUP_WAIT_MS;
                if (connected) {
                    mBatteryRetries = 0;
                    mHandler.removeCallbacks(mBatteryCheckRunnable);
                    mHandler.post(mBatteryCheckRunnable);
                }
            }
        }
    }

    private void publishBatteryLocked(BluetoothDevice dev) {
        if (mBatteryPct < 0) return;
        if (SystemClock.elapsedRealtime() < mPopupUntil) {
            mPopupUntil = 0;
            mPopup.show(mBatteryPct, mCharging);
        } else {
            mPopup.update(mBatteryPct, mCharging);
        }
        Log.i(TAG, "M-Pencil battery: " + mBatteryPct + "% charging=" + mCharging);
        if (dev != null) {
            try {
                dev.setMetadata(BluetoothDevice.METADATA_MAIN_BATTERY,
                        String.valueOf(mBatteryPct).getBytes(StandardCharsets.UTF_8));
                dev.setMetadata(BluetoothDevice.METADATA_MAIN_CHARGING,
                        String.valueOf(mCharging).getBytes(StandardCharsets.UTF_8));
            } catch (Throwable t) {
                Log.w(TAG, "setMetadata(battery) failed", t);
            }
        }
        notifyBatteryLocked();
    }

    private void notifyBatteryLocked() {
        if (mNotifMgr == null || mBatteryPct < 0) return;
        String pct = NumberFormat.getPercentInstance().format(mBatteryPct / 100.0);
        Notification n = new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_menu_edit)
                .setContentTitle("M-Pencil")
                .setContentText(getString(mCharging
                        ? R.string.pen_battery_charging : R.string.pen_battery, pct))
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .build();
        mNotifMgr.notify(NOTIF_ID, n);
    }

    private final BluetoothGattCallback mGattCallback = new BluetoothGattCallback() {
        @Override
        public void onConnectionStateChange(BluetoothGatt gatt, int status, int newState) {
            Log.i(TAG, "GATT state change: status=" + status + " newState=" + newState);
            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                mRetryCount = 0;
                mHandler.postDelayed(() -> {
                    synchronized (mLock) {
                        if (mGatt == gatt) {
                            Log.i(TAG, "Starting discoverServices()");
                            gatt.discoverServices();
                        }
                    }
                }, 300);
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                BluetoothDevice dev = gatt.getDevice();
                disconnectGatt("disconnected status=" + status);
                if (dev != null && dev.isConnected() && mRetryCount < 3) {
                    mRetryCount++;
                    Log.i(TAG, "Retrying GATT connect (#" + mRetryCount + ")");
                    scheduleConnectGatt(dev, 2000);
                }
            }
        }

        @Override
        public void onServicesDiscovered(BluetoothGatt gatt, int status) {
            Log.i(TAG, "onServicesDiscovered: status=" + status);
            if (status != BluetoothGatt.GATT_SUCCESS) return;

            for (BluetoothGattService svc : gatt.getServices()) {
                Log.i(TAG, "  SVC " + svc.getUuid());
                for (BluetoothGattCharacteristic ch : svc.getCharacteristics()) {
                    Log.i(TAG, "    CHR " + ch.getUuid() + " props=0x"
                            + Integer.toHexString(ch.getProperties()));
                }
            }

            synchronized (mLock) {
                if (mGatt != gatt) return;

                // Same order as stock HwBluetoothPencilManager: HPP notifications, handshake
                // (time, device info, features, TP parameters), battery notifications last.
                BluetoothGattService hppSvc = gatt.getService(UUID_HPP_SVC);
                if (hppSvc != null) {
                    BluetoothGattCharacteristic writeCh = hppSvc.getCharacteristic(UUID_HPP_WRITE_STD);
                    if (writeCh == null) writeCh = hppSvc.getCharacteristic(UUID_HPP_WRITE_CD52);

                    BluetoothGattCharacteristic notifyCh = hppSvc.getCharacteristic(UUID_HPP_NOTIFY_STD);
                    if (notifyCh == null) notifyCh = hppSvc.getCharacteristic(UUID_HPP_NOTIFY_CD52);

                    if (notifyCh != null &&
                            (notifyCh.getProperties() & BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0) {
                        gatt.setCharacteristicNotification(notifyCh, true);
                        BluetoothGattDescriptor cccd = notifyCh.getDescriptor(UUID_CCCD);
                        if (cccd != null) {
                            enqueueOpLocked(new GattOp(OpType.WRITE_DESC, null, cccd,
                                    BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE));
                        }
                    }

                    if (writeCh != null) {
                        mHppWriteChar = writeCh;
                        mHppReady = true;
                        Log.i(TAG, "HPP ready! writeChar=" + writeCh.getUuid()
                                + " notifyChar=" + (notifyCh != null ? notifyCh.getUuid() : "none"));
                        sendDaemonCmd("STYLUS 2");

                        long now = System.currentTimeMillis();
                        enqueueHppLocked("timestamp", HppProtocol.encodeTimestamp(now,
                                TimeZone.getDefault().getOffset(now) / 60000));
                        enqueueHppLocked("device info", HppProtocol.encodeGetDeviceInfo());
                        enqueueHppLocked("features", HppProtocol.encodeSupportFeature(false));
                        if (mLastTpParam != null) {
                            enqueueTpEventLocked(mLastTpParam);
                        }
                        for (TpEvent ev : mLastFreq.values()) {
                            enqueueTpEventLocked(ev);
                        }
                        if (mLastBright != null) {
                            enqueueTpEventLocked(mLastBright);
                        }
                    } else {
                        Log.e(TAG, "HPP write characteristic not found!");
                    }
                } else {
                    Log.e(TAG, "HPP service fe40 not found!");
                }

                BluetoothGattService batSvc = gatt.getService(UUID_BATTERY_SVC);
                BluetoothGattCharacteristic batCh =
                        batSvc != null ? batSvc.getCharacteristic(UUID_BATTERY_CHAR) : null;
                if (batCh != null) {
                    BluetoothGattDescriptor cccd = batCh.getDescriptor(UUID_CCCD);
                    if ((batCh.getProperties() & BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0
                            && cccd != null) {
                        gatt.setCharacteristicNotification(batCh, true);
                        enqueueOpLocked(new GattOp(OpType.WRITE_DESC, null, cccd,
                                BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE));
                        mBatteryCccd = cccd;
                        mHandler.removeCallbacks(mBatteryCheckRunnable);
                        mHandler.postDelayed(mBatteryCheckRunnable, BATTERY_WAIT_MS);
                    }
                } else {
                    Log.w(TAG, "Battery service 180f not found");
                }
            }
        }

        @Override
        public void onCharacteristicWrite(BluetoothGatt gatt, BluetoothGattCharacteristic ch, int status) {
            Log.i(TAG, "onCharacteristicWrite " + ch.getUuid() + " status=" + status);
            onOpCompleted();
        }

        @Override
        public void onDescriptorWrite(BluetoothGatt gatt, BluetoothGattDescriptor desc, int status) {
            Log.i(TAG, "onDescriptorWrite " + desc.getCharacteristic().getUuid() + " status=" + status);
            onOpCompleted();
        }

        @Override
        public void onCharacteristicChanged(BluetoothGatt gatt, BluetoothGattCharacteristic ch) {
            Log.i(TAG, "onCharacteristicChanged " + ch.getUuid()
                    + " val=[" + HppProtocol.toHex(ch.getValue()) + "]");
            if (UUID_BATTERY_CHAR.equals(ch.getUuid())) {
                // Like stock, trust only notifications. A read of 2a19 stays at 80% even after the
                // pen has charged for 10 minutes.
                onBatteryLevel(gatt.getDevice(), ch.getValue());
            } else if (UUID_HPP_NOTIFY_STD.equals(ch.getUuid())) {
                Boolean charging = HppProtocol.parseChargingState(ch.getValue());
                if (charging != null) {
                    onChargingChanged(gatt.getDevice(), charging);
                }
            }
        }
    };

    private final BroadcastReceiver mBtReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if (BluetoothAdapter.ACTION_STATE_CHANGED.equals(action)) {
                int state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR);
                if (state == BluetoothAdapter.STATE_ON) {
                    mBtPrompt.reset();
                    mHandler.postDelayed(PencilService.this::scanBondedDevices, 1500);
                    mHandler.postDelayed(PencilService.this::connectPending, 1500);
                } else if (state == BluetoothAdapter.STATE_TURNING_OFF || state == BluetoothAdapter.STATE_OFF) {
                    disconnectGatt("bt off");
                }
                return;
            }

            BluetoothDevice dev = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
            if (!isPencilDevice(dev)) return;

            if (BluetoothDevice.ACTION_ACL_CONNECTED.equals(action)) {
                Log.i(TAG, "ACL connected: " + dev.getAddress());
                scheduleConnectGatt(dev, 400);
            } else if (BluetoothDevice.ACTION_ACL_DISCONNECTED.equals(action)) {
                Log.i(TAG, "ACL disconnected: " + dev.getAddress());
                disconnectGatt("ACL disconnected");
            } else if (BluetoothHidHost.ACTION_CONNECTION_STATE_CHANGED.equals(action)) {
                int st = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1);
                Log.i(TAG, "HID state changed: " + dev.getAddress() + " state=" + st);
                if (st == BluetoothProfile.STATE_CONNECTED) {
                    scheduleConnectGatt(dev, 400);
                } else if (st == BluetoothProfile.STATE_DISCONNECTED) {
                    disconnectGatt("HID disconnected");
                }
            } else if (BluetoothDevice.ACTION_BOND_STATE_CHANGED.equals(action)) {
                int bs = intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, -1);
                int previous = intent.getIntExtra(BluetoothDevice.EXTRA_PREVIOUS_BOND_STATE, -1);
                int reason = intent.getIntExtra(BluetoothDevice.EXTRA_UNBOND_REASON, -1);
                Log.i(TAG, "Bond state changed: " + dev.getAddress() + " " + previous + " -> " + bs
                        + " reason=" + reason);
                onPencilBondChanged(dev, bs, previous, reason);
            }
        }
    };
}
