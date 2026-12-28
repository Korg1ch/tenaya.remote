// SPDX-License-Identifier: GPL-3.0-or-later
package tenaya.korg1ch.remote;

import android.annotation.TargetApi;
import android.app.PendingIntent;
import android.content.Intent;
import android.os.Build;
import android.service.controls.Control;
import android.service.controls.ControlsProviderService;
import android.service.controls.DeviceTypes;
import android.service.controls.actions.BooleanAction;
import android.service.controls.actions.CommandAction;
import android.service.controls.actions.ControlAction;
import android.service.controls.actions.FloatAction;
import android.service.controls.templates.ControlButton;
import android.service.controls.templates.RangeTemplate;
import android.service.controls.templates.StatelessTemplate;
import android.service.controls.templates.ToggleRangeTemplate;
import android.service.controls.templates.ToggleTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Flow;
import java.util.function.Consumer;

import tenaya.korg1ch.remote.protocol.DiscoveryManager;
import tenaya.korg1ch.remote.protocol.RemoteActionDispatcher;

/**
 * Android Device Controls provider (API 30+) exposing saved TVs natively in Android's
 * Quick Settings Device Controls panel and Lock Screen:
 *  - Power / Wake toggle (sends Power or Wake-on-LAN)
 *  - Play / Pause one-tap button
 *  - Volume range slider + tap-to-mute toggle
 */
@TargetApi(30)
public final class TvControlsService extends ControlsProviderService {
    private static final String PREFIX_POWER = "power|";
    private static final String PREFIX_PLAY = "play|";
    private static final String PREFIX_VOL = "vol|";

    @Override
    public Flow.Publisher<Control> createPublisherForAllAvailable() {
        return subscriber -> {
            List<Control> items = buildAvailableControls();
            subscriber.onSubscribe(new SimpleSubscription(subscriber, items));
        };
    }

    @Override
    public Flow.Publisher<Control> createPublisherFor(List<String> controlIds) {
        final List<String> ids = controlIds != null ? new ArrayList<>(controlIds) : new ArrayList<>();
        return subscriber -> subscriber.onSubscribe(new LiveControlsSubscription(subscriber, ids));
    }

    @Override
    public void performControlAction(String controlId, ControlAction action, Consumer<Integer> consumer) {
        if (controlId == null || action == null) {
            consumer.accept(ControlAction.RESPONSE_FAIL);
            return;
        }
        RemoteActionDispatcher dispatcher = RemoteActionDispatcher.get(this);

        if (controlId.startsWith(PREFIX_POWER)) {
            String devId = controlId.substring(PREFIX_POWER.length());
            boolean wantOn = (action instanceof BooleanAction) && ((BooleanAction) action).getNewState();
            dispatcher.executeCommand(devId, wantOn ? "wake" : "power", null, -1);
            consumer.accept(ControlAction.RESPONSE_OK);
            return;
        }

        if (controlId.startsWith(PREFIX_PLAY)) {
            String devId = controlId.substring(PREFIX_PLAY.length());
            if (action instanceof CommandAction || action instanceof BooleanAction) {
                dispatcher.executeCommand(devId, "play_pause", null, -1);
                consumer.accept(ControlAction.RESPONSE_OK);
                return;
            }
        }

        if (controlId.startsWith(PREFIX_VOL)) {
            String devId = controlId.substring(PREFIX_VOL.length());
            if (action instanceof FloatAction) {
                int targetVol = Math.round(((FloatAction) action).getNewValue());
                dispatcher.adjustVolumeTo(devId, targetVol);
                consumer.accept(ControlAction.RESPONSE_OK);
                return;
            }
            if (action instanceof BooleanAction) {
                dispatcher.executeCommand(devId, "mute", null, -1);
                consumer.accept(ControlAction.RESPONSE_OK);
                return;
            }
        }

        consumer.accept(ControlAction.RESPONSE_FAIL);
    }

    private List<Control> buildAvailableControls() {
        List<Control> out = new ArrayList<>();
        DiscoveryManager dm = new DiscoveryManager(this, null);
        List<DiscoveryManager.Device> devices = dm.getDevices();
        PendingIntent openPi = makeOpenRemoteIntent();

        for (DiscoveryManager.Device d : devices) {
            String tvName = d.name != null ? d.name : d.host;
            out.add(new Control.StatelessBuilder(PREFIX_POWER + d.id, openPi)
                    .setTitle(tvName)
                    .setSubtitle(getString(R.string.ctrl_power_sub))
                    .setStructure(getString(R.string.app_name))
                    .setDeviceType(DeviceTypes.TYPE_TV)
                    .build());

            out.add(new Control.StatelessBuilder(PREFIX_PLAY + d.id, openPi)
                    .setTitle(tvName + " · " + getString(R.string.ctrl_play_title))
                    .setSubtitle(getString(R.string.ctrl_play_sub))
                    .setStructure(getString(R.string.app_name))
                    .setDeviceType(DeviceTypes.TYPE_REMOTE_CONTROL)
                    .build());

            out.add(new Control.StatelessBuilder(PREFIX_VOL + d.id, openPi)
                    .setTitle(tvName + " · " + getString(R.string.ctrl_vol_title))
                    .setSubtitle(getString(R.string.ctrl_vol_sub))
                    .setStructure(getString(R.string.app_name))
                    .setDeviceType(DeviceTypes.TYPE_TV)
                    .build());
        }
        return out;
    }

    private Control buildStatefulControl(String controlId, DiscoveryManager dm,
                                         RemoteActionDispatcher disp, PendingIntent openPi) {
        if (controlId == null) return null;

        if (controlId.startsWith(PREFIX_POWER)) {
            String devId = controlId.substring(PREFIX_POWER.length());
            DiscoveryManager.Device d = dm.findById(devId);
            String title = d != null ? d.name : getString(R.string.app_name);
            boolean awake = disp.isLastAwake();
            return new Control.StatefulBuilder(controlId, openPi)
                    .setTitle(title)
                    .setSubtitle(getString(R.string.ctrl_power_sub))
                    .setStructure(getString(R.string.app_name))
                    .setDeviceType(DeviceTypes.TYPE_TV)
                    .setStatus(Control.STATUS_OK)
                    .setStatusText(awake ? getString(R.string.ctrl_status_ready) : getString(R.string.ctrl_status_standby))
                    .setControlTemplate(new ToggleTemplate(controlId, new ControlButton(awake, getString(R.string.ctrl_power_sub))))
                    .build();
        }

        if (controlId.startsWith(PREFIX_PLAY)) {
            String devId = controlId.substring(PREFIX_PLAY.length());
            DiscoveryManager.Device d = dm.findById(devId);
            String title = (d != null ? d.name : getString(R.string.app_name)) + " · " + getString(R.string.ctrl_play_title);
            return new Control.StatefulBuilder(controlId, openPi)
                    .setTitle(title)
                    .setSubtitle(getString(R.string.ctrl_play_sub))
                    .setStructure(getString(R.string.app_name))
                    .setDeviceType(DeviceTypes.TYPE_REMOTE_CONTROL)
                    .setStatus(Control.STATUS_OK)
                    .setStatusText(getString(R.string.ctrl_play_sub))
                    .setControlTemplate(new StatelessTemplate(controlId))
                    .build();
        }

        if (controlId.startsWith(PREFIX_VOL)) {
            String devId = controlId.substring(PREFIX_VOL.length());
            DiscoveryManager.Device d = dm.findById(devId);
            String title = (d != null ? d.name : getString(R.string.app_name)) + " · " + getString(R.string.ctrl_vol_title);
            int max = disp.getLastMaxVolume();
            int cur = Math.max(0, Math.min(max, disp.getLastVolume()));
            boolean unmuted = !disp.isLastMuted();
            RangeTemplate range = new RangeTemplate(controlId + ":r", 0f, (float) max, (float) cur, 1f, "%.0f");
            ToggleRangeTemplate tmpl = new ToggleRangeTemplate(
                    controlId,
                    new ControlButton(unmuted, getString(R.string.ctrl_vol_sub)),
                    range);
            return new Control.StatefulBuilder(controlId, openPi)
                    .setTitle(title)
                    .setSubtitle(getString(R.string.ctrl_vol_sub))
                    .setStructure(getString(R.string.app_name))
                    .setDeviceType(DeviceTypes.TYPE_TV)
                    .setStatus(Control.STATUS_OK)
                    .setStatusText(unmuted ? (cur + " / " + max) : getString(R.string.ctrl_status_muted))
                    .setControlTemplate(tmpl)
                    .build();
        }

        return null;
    }

    private PendingIntent makeOpenRemoteIntent() {
        Intent i = new Intent(this, MainActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getActivity(this, 100, i, flags);
    }

    private static final class SimpleSubscription implements Flow.Subscription {
        private final Flow.Subscriber<? super Control> subscriber;
        private final List<Control> items;
        private boolean done = false;

        SimpleSubscription(Flow.Subscriber<? super Control> subscriber, List<Control> items) {
            this.subscriber = subscriber;
            this.items = items;
        }

        @Override
        public void request(long n) {
            if (done || n <= 0) return;
            done = true;
            for (Control c : items) {
                subscriber.onNext(c);
            }
            subscriber.onComplete();
        }

        @Override
        public void cancel() {
            done = true;
        }
    }

    private final class LiveControlsSubscription implements Flow.Subscription {
        private final Flow.Subscriber<? super Control> subscriber;
        private final List<String> controlIds;
        private final RemoteActionDispatcher dispatcher;
        private final DiscoveryManager dm;
        private final PendingIntent openPi;
        private boolean started = false;
        private volatile boolean cancelled = false;

        private final RemoteActionDispatcher.VolumeCallback stateListener =
                (connected, awake, muted, volume, maxVolume) -> emitSnapshot();

        LiveControlsSubscription(Flow.Subscriber<? super Control> subscriber, List<String> controlIds) {
            this.subscriber = subscriber;
            this.controlIds = controlIds;
            this.dispatcher = RemoteActionDispatcher.get(TvControlsService.this);
            this.dm = new DiscoveryManager(TvControlsService.this, null);
            this.openPi = makeOpenRemoteIntent();
        }

        private void emitSnapshot() {
            if (cancelled) return;
            for (String id : controlIds) {
                if (cancelled) return;
                Control c = buildStatefulControl(id, dm, dispatcher, openPi);
                if (c != null) {
                    try { subscriber.onNext(c); } catch (Throwable ignored) {}
                }
            }
        }

        @Override
        public void request(long n) {
            if (cancelled || n <= 0) return;
            if (!started) {
                started = true;
                dispatcher.addStateCallback(stateListener);
            }
            emitSnapshot();
        }

        @Override
        public void cancel() {
            cancelled = true;
            dispatcher.removeStateCallback(stateListener);
        }
    }
}
