package com.elixsr.portforwarder.forwarding;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.AlarmManager;
import android.app.Application;
import android.app.Service;
import android.content.ComponentName;
import android.content.Intent;
import android.os.PowerManager;
import android.os.SystemClock;

import com.elixsr.portforwarder.FwdApplication;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ServiceController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadows.ShadowAlarmManager;
import org.robolectric.shadows.ShadowPowerManager;

import java.util.List;
import java.util.stream.Collectors;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 29, application = FwdApplication.class)
@LooperMode(LooperMode.Mode.PAUSED)
public class ForwardingServiceTest {
    private Application app;
    private ServiceController<ForwardingService> controller;
    private ForwardingService service;
    private ShadowAlarmManager alarms;

    @Before
    public void setUp() {
        app = RuntimeEnvironment.getApplication();
        alarms = shadowOf(app.getSystemService(AlarmManager.class));
        controller = Robolectric.buildService(ForwardingService.class).create();
        service = controller.get();
    }

    @After
    public void tearDown() {
        ForwardingService.stopForwarding(app);
        if (controller != null) {
            controller.destroy();
        }
    }

    @Test
    public void startingForwardingPromotesServiceAndSchedulesHeartbeatAndBackup() {
        startForwarding();

        assertNotNull(shadowOf(service).getLastForegroundNotification());
        assertDelays(60_000, 180_000);
    }

    @Test
    public void removingTaskKeepsServiceInForegroundAndSchedulesRecovery() {
        startForwarding();
        service.onTaskRemoved(new Intent());

        assertTrue(shadowOf(service).isLastForegroundNotificationAttached());
        assertDelays(5_000, 15_000, 60_000, 180_000, 180_000);
    }

    @Test
    public void unexpectedDestructionSchedulesRecovery() {
        startForwarding();
        controller.destroy();
        controller = null;

        assertDelays(2_000, 15_000, 60_000, 180_000, 180_000);
    }

    @Test
    public void explicitStopCancelsRecoveryAndRejectsLateStart() {
        startForwarding();
        service.onTaskRemoved(new Intent());
        ForwardingService.stopForwarding(app);

        assertEquals(Service.START_NOT_STICKY, service.onStartCommand(null, 0, 2));
        controller.destroy();
        controller = null;
        assertDelays();
    }

    @Test
    public void notificationStopCancelsAlarmsAndReleasesWakeLock() {
        startForwarding();
        PowerManager.WakeLock wakeLock = ShadowPowerManager.getLatestWakeLock();
        assertTrue(wakeLock.isHeld());
        Intent stop = shadowOf(shadowOf(service).getLastForegroundNotification()
                .actions[0].actionIntent).getSavedIntent();

        assertEquals(Service.START_NOT_STICKY, service.onStartCommand(stop, 0, 2));
        controller.destroy();
        controller = null;

        assertFalse(wakeLock.isHeld());
        assertDelays();
    }

    private void startForwarding() {
        ForwardingService.startForwarding(app);
        assertEquals(Service.START_STICKY, service.onStartCommand(new Intent(), 0, 1));
    }

    private void assertDelays(long... expected) {
        long now = SystemClock.elapsedRealtime();
        ComponentName component = new ComponentName(app, ForwardingService.class);
        List<Long> delays = alarms.getScheduledAlarms().stream()
                .filter(alarm -> alarm.operation != null && component.equals(
                        shadowOf(alarm.operation).getSavedIntent().getComponent()))
                .map(alarm -> alarm.getTriggerAtMs() - now)
                .sorted()
                .collect(Collectors.toList());
        assertEquals(java.util.Arrays.stream(expected).boxed().collect(Collectors.toList()), delays);
    }
}
