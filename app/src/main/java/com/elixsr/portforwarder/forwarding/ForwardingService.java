/*
 * Fwd: the port forwarding app
 * Copyright (C) 2016  Elixsr Ltd
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package com.elixsr.portforwarder.forwarding;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;

import androidx.core.app.NotificationCompat;
import androidx.core.app.TaskStackBuilder;
import androidx.core.content.ContextCompat;
import androidx.localbroadcastmanager.content.LocalBroadcastManager;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.concurrent.CompletionService;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import com.elixsr.portforwarder.FwdApplication;
import com.elixsr.portforwarder.ui.MainActivity;
import com.elixsr.portforwarder.R;
import com.elixsr.portforwarder.dao.RuleDao;
import com.elixsr.portforwarder.db.RuleDbHelper;
import com.elixsr.portforwarder.exceptions.ObjectNotFoundException;
import com.elixsr.portforwarder.models.RuleModel;
import com.google.android.gms.analytics.HitBuilders;
import com.google.android.gms.analytics.Tracker;

/**
 * The {@link ForwardingService} class manages forwarding independently of the activity.
 * <p>
 * The class is responsible for starting forwarding for all rules found within the SQLite database.
 * <p>
 * Each configured protocol runs on its own worker thread.
 */
public class ForwardingService extends Service {

    // Defines a custom Intent action
    public static final String BROADCAST_ACTION =
            "com.elixsr.portforwarder.forwarding.ForwardingService.BROADCAST";

    // Defines the key for the status "extra" in an Intent
    public static final String EXTENDED_DATA_STATUS =
            "com.elixsr.portforwarder.forwarding.ForwardingService.STATUS";

    public static final String PORT_FORWARD_SERVICE_STATE =
            "com.elixsr.portforwarder.forwarding.ForwardingService.PORT_FORWARD_STATE";

    public static final String PORT_FORWARD_SERVICE_ERROR_MESSAGE =
            "com.elixsr.portforwarder.forwarding.ForwardingService.PORT_FORWARD_ERROR_MESSAGE";

    private static final String PORT_FORWARD_SERVICE_WAKE_LOCK_TAG = "PortForwardApp:Forwarding";

    private static final String TAG = "ForwardingService";

    private static final String CATEGORY_FORWARDING = "Forwarding";

    private static final int NOTIFICATION_ID = 1;
    private static final String NOTIFICATION_CHANNEL_ID = "forwarding";
    private static final String ACTION_CHECK = "com.elixsr.portforwarder.action.CHECK_FORWARDING";
    private static final String ACTION_STOP = "com.elixsr.portforwarder.action.STOP_FORWARDING";
    private static final String PREFS_NAME = "forwarding_service";
    private static final String PREF_REQUESTED = "requested";
    private static final int HEARTBEAT_REQUEST_CODE = 0;
    private static final int BACKUP_REQUEST_CODE = 1;
    private static final int FIRST_RETRY_REQUEST_CODE = 2;
    private static final long CHECK_INTERVAL_MS = TimeUnit.MINUTES.toMillis(1);
    private static final int[] RECOVERY_DELAYS_SECONDS = {15, 60, 180};
    private static final String ACTION_START_FORWARDING = "Start - Java NIO";
    private static final String ACTION_STOP_FORWARDING = "Stop - Java NIO";

    // Run the previous session's cleanup before the next session tries to bind.
    private static final ExecutorService FORWARDING_COORDINATOR = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private Future<?> forwardingTask;
    private PowerManager.WakeLock wakeLock;
    private Tracker tracker;

    public static void startForwarding(Context context) {
        forwardingPreferences(context).edit().putBoolean(PREF_REQUESTED, true).apply();
        try {
            ContextCompat.startForegroundService(context, new Intent(context, ForwardingService.class));
        } catch (RuntimeException e) {
            clearForwardingRequest(context);
            throw e;
        }
    }

    public static void stopForwarding(Context context) {
        clearForwardingRequest(context);
        context.stopService(new Intent(context, ForwardingService.class));
    }

    private static SharedPreferences forwardingPreferences(Context context) {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    private boolean isForwardingRequested() {
        return forwardingPreferences(this).getBoolean(PREF_REQUESTED, false);
    }

    private static PendingIntent watchdogIntent(Context context, int requestCode, int flags) {
        Intent intent = new Intent(context, ForwardingService.class).setAction(ACTION_CHECK);
        return PendingIntent.getForegroundService(context, requestCode, intent,
                flags | PendingIntent.FLAG_IMMUTABLE);
    }

    private static void clearForwardingRequest(Context context) {
        forwardingPreferences(context).edit().putBoolean(PREF_REQUESTED, false).apply();
        cancelWatchdog(context, HEARTBEAT_REQUEST_CODE);
        cancelWatchdog(context, BACKUP_REQUEST_CODE);
        cancelRecoveryChecks(context);
    }

    private static void cancelRecoveryChecks(Context context) {
        for (int i = 0; i < RECOVERY_DELAYS_SECONDS.length; i++) {
            cancelWatchdog(context, FIRST_RETRY_REQUEST_CODE + i);
        }
    }

    private static void cancelWatchdog(Context context, int requestCode) {
        PendingIntent pending = watchdogIntent(context, requestCode, PendingIntent.FLAG_NO_CREATE);
        if (pending != null) {
            context.getSystemService(AlarmManager.class).cancel(pending);
            pending.cancel();
        }
    }

    private void scheduleWatchdog(int requestCode, long delayMillis, boolean exact) {
        PendingIntent pending = watchdogIntent(this, requestCode, PendingIntent.FLAG_UPDATE_CURRENT);
        AlarmManager alarms = getSystemService(AlarmManager.class);
        long triggerAt = SystemClock.elapsedRealtime() + delayMillis;
        if (exact) {
            try {
                alarms.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pending);
                return;
            } catch (SecurityException e) {
                Log.d(TAG, "Exact alarms unavailable. Using an inexact recovery alarm.");
            }
        }
        try {
            alarms.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pending);
        } catch (SecurityException e) {
            Log.w(TAG, "System blocked the forwarding recovery alarm.", e);
        }
    }

    private void scheduleRecoveryChecks(long firstDelaySeconds) {
        if (isForwardingRequested()) {
            scheduleWatchdog(HEARTBEAT_REQUEST_CODE, TimeUnit.SECONDS.toMillis(firstDelaySeconds), true);
            for (int i = 0; i < RECOVERY_DELAYS_SECONDS.length; i++) {
                scheduleWatchdog(FIRST_RETRY_REQUEST_CODE + i,
                        TimeUnit.SECONDS.toMillis(RECOVERY_DELAYS_SECONDS[i]), false);
            }
        }
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();

        tracker = ((FwdApplication) getApplication()).getDefaultTracker();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            clearForwardingRequest(this);
            stopSelf();
            return START_NOT_STICKY;
        }
        if (forwardingTask == null) {
            startForeground(NOTIFICATION_ID, buildForwardingNotification());
        }
        // The user may have stopped forwarding while an alarm was already being delivered.
        if (!isForwardingRequested()) {
            stopSelf();
            return START_NOT_STICKY;
        }

        cancelRecoveryChecks(this);
        scheduleWatchdog(HEARTBEAT_REQUEST_CODE, CHECK_INTERVAL_MS, true);
        scheduleWatchdog(BACKUP_REQUEST_CODE, CHECK_INTERVAL_MS * 3, true);
        if (forwardingTask != null) {
            return START_STICKY;
        }

        PowerManager powerManager = getSystemService(PowerManager.class);
        wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,
                PORT_FORWARD_SERVICE_WAKE_LOCK_TAG);
        wakeLock.setReferenceCounted(false);
        wakeLock.acquire();

        ForwardingManager.getInstance().enableForwarding();
        broadcastForwardingState();
        forwardingTask = FORWARDING_COORDINATOR.submit(new Runnable() {
            @Override
            public void run() {
                try {
                    runForwarding();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } catch (RuntimeException e) {
                    Log.e(TAG, "Could not run port forwarding.", e);
                    broadcastForwardingError(e.getMessage());
                } finally {
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            if (forwardingTask != null) {
                                // A finished worker session (including an invalid rule) needs a new start from the user.
                                clearForwardingRequest(ForwardingService.this);
                                stopSelf();
                            }
                        }
                    });
                }
            }
        });
        return START_STICKY;
    }

    private void runForwarding() throws InterruptedException {
        RuleDbHelper dbHelper = new RuleDbHelper(this);
        List<RuleModel> ruleModels;
        try {
            ruleModels = new RuleDao(dbHelper).getAllEnabledRuleModels();
        } finally {
            dbHelper.close();
        }
        List<Forwarder> ruleModelForwarders = new ArrayList<>();

        for (RuleModel ruleModel : ruleModels) {
            if (Thread.currentThread().isInterrupted()) {
                return;
            }

            try {
                InetSocketAddress from = generateFromIpUsingInterface(
                        ruleModel.getFromInterfaceName(), ruleModel.getFromPort());

                if (ruleModel.isTcp()) {
                    ruleModelForwarders.add(new TcpForwarder(from, ruleModel.getTarget(), ruleModel.getName()));
                }
                if (ruleModel.isUdp()) {
                    ruleModelForwarders.add(new UdpForwarder(from, ruleModel.getTarget(), ruleModel.getName()));
                }
            } catch (SocketException | ObjectNotFoundException e) {
                Log.e(TAG, "Error generating IP Address for FROM interface with rule '" + ruleModel.getName() + "'", e);
                broadcastForwardingError(getString(R.string.start_rule_error_message) + " '" + ruleModel.getName() + "'");
            }
        }

        if (ruleModelForwarders.isEmpty() || Thread.currentThread().isInterrupted()) {
            return;
        }

        ExecutorService workers = Executors.newFixedThreadPool(ruleModelForwarders.size());
        try {
            CompletionService<Void> completionService = new ExecutorCompletionService<>(workers);
            for (Forwarder ruleForwarder : ruleModelForwarders) {
                if (Thread.interrupted()) {
                    throw new InterruptedException();
                }
                completionService.submit(ruleForwarder);
            }

            tracker.send(new HitBuilders.EventBuilder()
                    .setCategory(CATEGORY_FORWARDING)
                    .setAction(ACTION_START_FORWARDING)
                    .setLabel(ruleModels.size() + " rules")
                    .build());

            for (int remaining = ruleModelForwarders.size(); remaining > 0; remaining--) {
                completionService.take().get();
            }
        } catch (ExecutionException e) {
            Log.e(TAG, "Error when forwarding port.", e);
            broadcastForwardingError(e.getCause().getMessage());
        } finally {
            workers.shutdownNow();
            if (!workers.awaitTermination(10, TimeUnit.SECONDS)) {
                Log.e(TAG, "Forwarding workers did not terminate");
            }
        }
    }

    private InetSocketAddress generateFromIpUsingInterface(String interfaceName, int port) throws SocketException, ObjectNotFoundException {

        String address = null;
        InetSocketAddress inetSocketAddress;

        for (Enumeration<NetworkInterface> en = NetworkInterface.getNetworkInterfaces(); en.hasMoreElements(); ) {
            NetworkInterface intf = en.nextElement();

            Log.d(TAG, intf.getDisplayName() + " vs " + interfaceName);
            if (intf.getDisplayName().equals(interfaceName)) {

                Log.i(TAG, "Found the relevant Interface. Will attempt to fetch IP Address");

                for (Enumeration<InetAddress> enumIpAddr = intf.getInetAddresses(); enumIpAddr.hasMoreElements(); ) {

                    InetAddress inetAddress = enumIpAddr.nextElement();

                    address = new String(inetAddress.getHostAddress().toString());

                    if (address != null & address.length() > 0 && inetAddress instanceof Inet4Address) {

                        inetSocketAddress = new InetSocketAddress(address, port);
                        return inetSocketAddress;
                    }
                }
            }
        }

        //Failed to find the relevant interface
        //TODO: complete
//        Toast.makeText(this, "Could not find relevant network interface.",
//                Toast.LENGTH_LONG).show();
        throw new ObjectNotFoundException("Could not find IP Address for Interface " + interfaceName);
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        scheduleRecoveryChecks(5);
        super.onTaskRemoved(rootIntent);
    }

    @Override
    public void onDestroy() {
        if (forwardingTask != null) {
            forwardingTask.cancel(true);
            forwardingTask = null;
        }
        ForwardingManager.getInstance().disableForwarding();
        broadcastForwardingState();

        if (wakeLock != null && wakeLock.isHeld()) {
            wakeLock.release();
        }
        stopForeground(true);
        scheduleRecoveryChecks(2);

        tracker.send(new HitBuilders.EventBuilder()
                .setCategory(CATEGORY_FORWARDING)
                .setAction(ACTION_STOP_FORWARDING)
                .setLabel("Ended")
                .build());
        super.onDestroy();
    }

    private void broadcastForwardingState() {
        Intent intent = new Intent(BROADCAST_ACTION)
                .putExtra(PORT_FORWARD_SERVICE_STATE, ForwardingManager.getInstance().isEnabled());
        LocalBroadcastManager.getInstance(this).sendBroadcast(intent);
    }

    private void broadcastForwardingError(String message) {
        Intent intent = new Intent(BROADCAST_ACTION)
                .putExtra(PORT_FORWARD_SERVICE_ERROR_MESSAGE, message);
        LocalBroadcastManager.getInstance(this).sendBroadcast(intent);
    }

    private Notification buildForwardingNotification() {
        NotificationManager notificationManager = getSystemService(NotificationManager.class);
        notificationManager.createNotificationChannel(new NotificationChannel(
                NOTIFICATION_CHANNEL_ID, getString(R.string.notification_forwarding_channel),
                NotificationManager.IMPORTANCE_LOW));

        PendingIntent openApp = TaskStackBuilder.create(this)
                .addNextIntentWithParentStack(new Intent(this, MainActivity.class))
                .getPendingIntent(0, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, 0,
                new Intent(this, ForwardingService.class).setAction(ACTION_STOP),
                PendingIntent.FLAG_IMMUTABLE);

        return new NotificationCompat.Builder(this, NOTIFICATION_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_fwd_24dp)
                .setContentTitle(getString(R.string.notification_forwarding_active_title))
                .setContentText(getString(R.string.notification_forwarding_touch_disable_text))
                .setContentIntent(openApp)
                .addAction(android.R.drawable.ic_menu_close_clear_cancel,
                        getString(R.string.action_stop_forwarding), stop)
                .setColor(ContextCompat.getColor(this, R.color.colorPrimaryDark))
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setOngoing(true)
                .build();
    }
}
