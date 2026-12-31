package io.github.zhouwuqi.noitadroid;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Message;
import android.os.Messenger;
import android.os.RemoteException;
import android.system.ErrnoException;
import android.system.Os;
import android.util.Log;

import java.io.File;

/**
 * Keeps the player in a multiplayer room: Noita Entangled Worlds' proxy (libewproxy.so, tools/android/build_proxy.py),
 * in a process of its own (":net"), so the room outlives the game's process, which ends with every return to the
 * launcher. A foreground service while there's a room; its notification leaves the room too. The launcher talks to it
 * through Proxy.
 */
public class ProxyService extends Service {
    static final int STATUS = 1, LEAVE = 2, PREPARE = 3;  // answered with the same number and a string, "text"
    private static final String ACTION_LEAVE = "leave";
    private static final String CHANNEL = "room";
    private static final int NOTIFICATION = 2;

    private static native void nativeJoin(String name, String address, String game, String saves, String data,
                                          int gamePort, String language);

    private static native void nativeLeave();

    private static native String nativeStatus();

    private static native String nativePrepare();

    private HandlerThread thread;
    private Handler handler;  // everything native, one at a time
    private Messenger messenger;
    private String shown;
    private String host = "";
    private final Runnable watch = new Runnable() {  // the room may end by itself
        @Override
        public void run() {
            Proxy.Status s = new Proxy.Status(nativeStatus());
            if (s.idle()) {
                stopForeground(STOP_FOREGROUND_REMOVE);
                shown = null;
                stopSelf();
                return;
            }
            showNotification(s);
            handler.postDelayed(this, 1000);
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        try {  // else the port stays taken for a minute after the app was closed with the game connected
            Os.setenv("NP_ALLOW_REUSE_ADDR", "1", true);
        } catch (ErrnoException e) {
            Log.w("noitadroid", e);
        }
        System.loadLibrary("ewproxy");
        thread = new HandlerThread("proxy");
        thread.start();
        handler = new Handler(thread.getLooper(), this::handle);
        messenger = new Messenger(handler);
    }

    @Override
    public IBinder onBind(Intent intent) {
        return messenger.getBinder();
    }

    /** Joins the room of the intent (Proxy.join: this process may hold old preferences), or leaves (the notification's button). */
    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        Context t = Lang.wrap(this);
        getSystemService(NotificationManager.class).createNotificationChannel(new NotificationChannel(CHANNEL,
                t.getString(R.string.net_channel), NotificationManager.IMPORTANCE_LOW));
        if (intent != null && ACTION_LEAVE.equals(intent.getAction())) {
            handler.post(() -> {
                nativeLeave();
                handler.removeCallbacks(watch);
                watch.run();
            });
            return START_NOT_STICKY;
        }
        if (intent != null) host = intent.getStringExtra("host");
        Notification n = notification(t.getString(R.string.net_connecting, host));
        if (Build.VERSION.SDK_INT >= 34) startForeground(NOTIFICATION, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        else startForeground(NOTIFICATION, n);
        if (intent == null) return START_NOT_STICKY;
        Bundle b = intent.getExtras();
        handler.post(() -> {
            File home = GameCheck.home();
            nativeJoin(b.getString("name"), b.getString("address"), b.getString("game"),
                    new File(home, "save/AppData/LocalLow/Nolla_Games_Noita").getPath(), new File(home, "multiplayer").getPath(),
                    Online.GAME_PORT, Lang.ZH.equals(b.getString("lang")) ? "zh-CN" : "en-US");
            handler.removeCallbacks(watch);
            watch.run();
        });
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        handler.removeCallbacks(watch);
        handler.post(ProxyService::nativeLeave);
        thread.quitSafely();
        super.onDestroy();
    }

    private boolean handle(Message m) {
        String text;
        switch (m.what) {
            case STATUS: text = nativeStatus(); break;
            case PREPARE: text = nativePrepare(); break;
            case LEAVE:
                nativeLeave();
                text = nativeStatus();
                break;
            default: return false;
        }
        if (m.replyTo == null) return true;
        Message answer = Message.obtain(null, m.what);
        Bundle b = new Bundle();
        b.putString("text", text);
        answer.setData(b);
        try {
            m.replyTo.send(answer);
        } catch (RemoteException e) {  // the launcher is gone
            Log.i("noitadroid", "proxy: " + e);
        }
        return true;
    }

    private void showNotification(Proxy.Status s) {
        Context t = Lang.wrap(this);
        String text = s.inRoom() ? t.getString(R.string.net_in_room, host, s.players.size())
                : t.getString(R.string.net_connecting, host);
        if (text.equals(shown)) return;
        shown = text;
        getSystemService(NotificationManager.class).notify(NOTIFICATION, notification(text));
    }

    private Notification notification(String text) {
        Context t = Lang.wrap(this);
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, SetupActivity.class), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent leave = PendingIntent.getService(this, 1, new Intent(this, ProxyService.class).setAction(ACTION_LEAVE),
                PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.stat_notify_sync)
                .setContentTitle(t.getString(R.string.tab_net))
                .setContentText(text)
                .setContentIntent(open)
                .setOngoing(true)
                .addAction(new Notification.Action.Builder(null, t.getString(R.string.net_leave), leave).build())
                .build();
    }
}
