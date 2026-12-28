// SPDX-License-Identifier: GPL-3.0-or-later
package tenaya.korg1ch.remote.protocol;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.net.wifi.WifiManager;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Discovers Android TV Remote v2 devices over mDNS (_androidtvremote2._tcp) with serialized NSD
 * resolution and persists known/paired devices keyed by stable hardware identity (mDNS TXT bt= MAC
 * or TLS certificate fingerprint) rather than display name or volatile DHCP IP.
 */
public final class DiscoveryManager {
    private static final String SERVICE_TYPE = "_androidtvremote2._tcp.";
    private static final String PREFS = "tv_devices_v2";
    private static final String KEY_DEVICES = "devices_json";
    private static final String KEY_LAST_HOST = "last_host";
    private static final String KEY_LAST_ID = "last_device_id";
    public static final int DEFAULT_PORT = 6466;

    public static final class Device {
        public String id;
        public String name;
        public String host;
        public int port;
        public boolean paired;
        public boolean discovered;
        public String serviceName;
        public String mac;

        public Device(String id, String name, String host, int port, boolean paired, String mac) {
            this.id = (id != null && !id.trim().isEmpty()) ? id.trim() : ("ip:" + host);
            this.name = name;
            this.host = host;
            this.port = port > 0 ? port : DEFAULT_PORT;
            this.paired = paired;
            this.mac = WakeOnLan.normalizeMac(mac);
        }
    }

    public interface Listener {
        void onDevicesChanged(List<Device> devices);
    }

    private final Context appCtx;
    private final SharedPreferences prefs;
    private final NsdManager nsd;
    private final WifiManager wifi;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Listener listener;

    private final Object lock = new Object();
    private final Map<String, Device> devices = new LinkedHashMap<>();
    private final ArrayDeque<NsdServiceInfo> resolveQueue = new ArrayDeque<>();

    private WifiManager.MulticastLock multicastLock;
    private NsdManager.DiscoveryListener discListener;
    private boolean discoveryActive = false;
    private boolean wantRunning = false;
    private boolean resolving = false;

    public DiscoveryManager(Context ctx, Listener listener) {
        this.appCtx = ctx.getApplicationContext();
        this.prefs = appCtx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        this.nsd = (NsdManager) appCtx.getSystemService(Context.NSD_SERVICE);
        this.wifi = (WifiManager) appCtx.getSystemService(Context.WIFI_SERVICE);
        this.listener = listener;
        loadSaved();
    }

    public List<Device> getDevices() {
        synchronized (lock) {
            List<Device> out = new ArrayList<>(devices.size());
            for (Device d : devices.values()) {
                Device copy = new Device(d.id, d.name, d.host, d.port, d.paired, d.mac);
                copy.discovered = d.discovered;
                copy.serviceName = d.serviceName;
                out.add(copy);
            }
            return out;
        }
    }

    public Device findById(String id) {
        if (id == null || id.trim().isEmpty()) return null;
        synchronized (lock) {
            Device d = devices.get(id.trim());
            if (d == null) return null;
            Device copy = new Device(d.id, d.name, d.host, d.port, d.paired, d.mac);
            copy.discovered = d.discovered;
            copy.serviceName = d.serviceName;
            return copy;
        }
    }

    public Device findByHost(String host) {
        if (host == null || host.trim().isEmpty()) return null;
        String h = host.trim();
        synchronized (lock) {
            for (Device d : devices.values()) {
                if (h.equals(d.host)) {
                    Device copy = new Device(d.id, d.name, d.host, d.port, d.paired, d.mac);
                    copy.discovered = d.discovered;
                    copy.serviceName = d.serviceName;
                    return copy;
                }
            }
            return null;
        }
    }

    public String getLastDeviceId() {
        String id = prefs.getString(KEY_LAST_ID, null);
        return (id != null && !id.trim().isEmpty()) ? id.trim() : null;
    }

    public String getLastHost() {
        String h = prefs.getString(KEY_LAST_HOST, null);
        return (h != null && !h.trim().isEmpty()) ? h.trim() : null;
    }

    public void setLastDevice(String deviceId, String host) {
        SharedPreferences.Editor ed = prefs.edit();
        if (deviceId == null || deviceId.trim().isEmpty()) {
            ed.remove(KEY_LAST_ID);
        } else {
            ed.putString(KEY_LAST_ID, deviceId.trim());
        }
        if (host == null || host.trim().isEmpty()) {
            ed.remove(KEY_LAST_HOST);
        } else {
            ed.putString(KEY_LAST_HOST, host.trim());
        }
        ed.apply();
    }

    public Device addManual(String name, String host, int port, String mac) {
        String cleanHost = host == null ? "" : host.trim();
        if (cleanHost.isEmpty()) return null;
        String cleanName = (name == null || name.trim().isEmpty()) ? cleanHost : name.trim();
        int cleanPort = port > 0 ? port : DEFAULT_PORT;
        String cleanMac = WakeOnLan.normalizeMac(mac);
        String key = cleanMac != null ? ("mac:" + cleanMac) : ("ip:" + cleanHost);

        Device dev;
        synchronized (lock) {
            dev = devices.get(key);
            if (dev == null) {
                // Check if an entry already exists at this IP
                for (Device existing : devices.values()) {
                    if (cleanHost.equals(existing.host)) {
                        dev = existing;
                        break;
                    }
                }
            }
            if (dev == null) {
                dev = new Device(key, cleanName, cleanHost, cleanPort, false, cleanMac);
                devices.put(dev.id, dev);
            } else {
                dev.name = cleanName;
                dev.host = cleanHost;
                dev.port = cleanPort;
                if (cleanMac != null) dev.mac = cleanMac;
            }
            saveLocked();
        }
        notifyListener();
        return dev;
    }

    public void markPaired(String deviceId, String host, String certFingerprint) {
        synchronized (lock) {
            Device d = findInternalLocked(deviceId, host);
            if (d != null) {
                d.paired = true;
                // Upgrade volatile ip: key to hardware-stable cert: key when no MAC was advertised
                if (d.id.startsWith("ip:") && certFingerprint != null && certFingerprint.length() >= 16) {
                    String newId = "cert:" + certFingerprint.substring(0, 16);
                    devices.remove(d.id);
                    d.id = newId;
                    devices.put(d.id, d);
                }
                saveLocked();
            }
        }
        notifyListener();
    }

    public void markOffline(String deviceId, String host) {
        boolean changed = false;
        synchronized (lock) {
            Device d = findInternalLocked(deviceId, host);
            if (d != null && d.discovered) {
                d.discovered = false;
                changed = true;
            }
        }
        if (changed) notifyListener();
    }

    public void removeDevice(String deviceId, String host) {
        boolean removed = false;
        String removedId = null;
        synchronized (lock) {
            Device d = findInternalLocked(deviceId, host);
            if (d != null) {
                removedId = d.id;
                devices.remove(d.id);
                saveLocked();
                removed = true;
            }
        }
        if (!removed) return;
        if (removedId.equals(getLastDeviceId()) || (host != null && host.equals(getLastHost()))) {
            setLastDevice(null, null);
        }
        notifyListener();
    }

    private Device findInternalLocked(String deviceId, String host) {
        if (deviceId != null && !deviceId.trim().isEmpty()) {
            Device d = devices.get(deviceId.trim());
            if (d != null) return d;
        }
        if (host != null && !host.trim().isEmpty()) {
            String h = host.trim();
            for (Device d : devices.values()) {
                if (h.equals(d.host)) return d;
            }
        }
        return null;
    }

    public void start() {
        synchronized (lock) {
            wantRunning = true;
            if (discoveryActive || discListener != null) return;
            acquireMulticastLockLocked();
            beginDiscoveryLocked();
        }
    }

    public void stop() {
        NsdManager.DiscoveryListener toStop;
        synchronized (lock) {
            wantRunning = false;
            resolveQueue.clear();
            resolving = false;
            toStop = discListener;
            discListener = null;
            discoveryActive = false;
            releaseMulticastLockLocked();
        }
        if (nsd != null && toStop != null) {
            try {
                nsd.stopServiceDiscovery(toStop);
            } catch (Throwable ignored) {}
        }
    }

    private void beginDiscoveryLocked() {
        if (nsd == null || !wantRunning) return;

        final NsdManager.DiscoveryListener dl = new NsdManager.DiscoveryListener() {
            @Override
            public void onDiscoveryStarted(String regType) {
                synchronized (lock) {
                    discoveryActive = true;
                }
            }

            @Override
            public void onServiceFound(NsdServiceInfo info) {
                if (info == null) return;
                synchronized (lock) {
                    if (!wantRunning) return;
                    resolveQueue.addLast(info);
                    if (!resolving) {
                        resolveNextLocked();
                    }
                }
            }

            @Override
            public void onServiceLost(NsdServiceInfo info) {
                if (info == null || info.getServiceName() == null) return;
                String lostSvc = info.getServiceName();
                boolean changed = false;
                synchronized (lock) {
                    for (Device d : devices.values()) {
                        if (lostSvc.equals(d.serviceName)) {
                            if (d.discovered) {
                                d.discovered = false;
                                changed = true;
                            }
                        }
                    }
                }
                if (changed) notifyListener();
            }

            @Override
            public void onDiscoveryStopped(String serviceType) {
                synchronized (lock) {
                    discoveryActive = false;
                    if (discListener == this) discListener = null;
                    if (wantRunning && discListener == null) {
                        acquireMulticastLockLocked();
                        beginDiscoveryLocked();
                    }
                }
            }

            @Override
            public void onStartDiscoveryFailed(String serviceType, int errorCode) {
                synchronized (lock) {
                    discoveryActive = false;
                    if (discListener == this) discListener = null;
                    releaseMulticastLockLocked();
                }
            }

            @Override
            public void onStopDiscoveryFailed(String serviceType, int errorCode) {
                synchronized (lock) {
                    discoveryActive = false;
                    if (discListener == this) discListener = null;
                    releaseMulticastLockLocked();
                }
            }
        };

        discListener = dl;
        try {
            nsd.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, dl);
        } catch (Throwable ignored) {
            discListener = null;
            discoveryActive = false;
            releaseMulticastLockLocked();
        }
    }

    @SuppressWarnings("deprecation")
    private void resolveNextLocked() {
        if (!wantRunning || nsd == null) {
            resolving = false;
            return;
        }
        NsdServiceInfo next = resolveQueue.pollFirst();
        if (next == null) {
            resolving = false;
            return;
        }
        resolving = true;
        try {
            nsd.resolveService(next, new NsdManager.ResolveListener() {
                @Override
                public void onResolveFailed(NsdServiceInfo serviceInfo, int errorCode) {
                    synchronized (lock) {
                        resolveNextLocked();
                    }
                }

                @Override
                public void onServiceResolved(NsdServiceInfo resolved) {
                    String host = pickBestHostAddress(resolved);
                    int port = resolved.getPort() > 0 ? resolved.getPort() : DEFAULT_PORT;
                    String svcName = resolved.getServiceName();
                    String btId = extractBtAttr(resolved);
                    String wolMac = extractWolMacAttr(resolved);
                    boolean updated = false;

                    synchronized (lock) {
                        if (host != null && !host.trim().isEmpty()) {
                            String cleanHost = host.trim();
                            String displayName = (svcName != null && !svcName.trim().isEmpty())
                                    ? svcName.trim() : cleanHost;
                            String stableKey = btId != null ? ("bt:" + btId)
                                    : (wolMac != null ? ("mac:" + wolMac) : ("ip:" + cleanHost));

                            // 1. Prefer exact hardware ID match (handles DHCP IP changes seamlessly!)
                            Device existing = devices.get(stableKey);

                            // 2. Migrate a previously saved IP-only entry at the same address
                            if (existing == null) {
                                Device byHost = findInternalLocked(null, cleanHost);
                                if (byHost != null && byHost.id.startsWith("ip:") && (btId != null || wolMac != null)) {
                                    devices.remove(byHost.id);
                                    byHost.id = stableKey;
                                    if (wolMac != null && (byHost.mac == null || byHost.mac.isEmpty())) {
                                        byHost.mac = wolMac;
                                    }
                                    devices.put(byHost.id, byHost);
                                    existing = byHost;
                                } else if (byHost != null) {
                                    existing = byHost;
                                }
                            }

                            if (existing == null) {
                                existing = new Device(stableKey, displayName, cleanHost, port, false, wolMac);
                                devices.put(existing.id, existing);
                            } else {
                                existing.host = cleanHost;
                                existing.port = port;
                                if (existing.name == null || existing.name.equals(cleanHost)) {
                                    existing.name = displayName;
                                }
                                if (wolMac != null && (existing.mac == null || existing.mac.isEmpty())) {
                                    existing.mac = wolMac;
                                }
                            }
                            existing.discovered = true;
                            existing.serviceName = svcName;
                            saveLocked();
                            updated = true;
                        }
                        resolveNextLocked();
                    }
                    if (updated) notifyListener();
                }
            });
        } catch (Throwable ignored) {
            resolveNextLocked();
        }
    }

    /**
     * Picks the best reachable IP for multi-homed TVs (e.g. Nvidia Shield / Sony Bravia on IPv6):
     * prefers IPv4 from getHostAddresses() on API 34+, falling back to non-link-local IPv6.
     */
    @SuppressWarnings("deprecation")
    private static String pickBestHostAddress(NsdServiceInfo resolved) {
        if (android.os.Build.VERSION.SDK_INT >= 34) {
            try {
                List<InetAddress> addrs = resolved.getHostAddresses();
                if (addrs != null && !addrs.isEmpty()) {
                    for (InetAddress a : addrs) {
                        if (a instanceof Inet4Address && !a.isLoopbackAddress()) {
                            return a.getHostAddress();
                        }
                    }
                    for (InetAddress a : addrs) {
                        if (a != null && !a.isLoopbackAddress() && !a.isLinkLocalAddress()) {
                            return a.getHostAddress();
                        }
                    }
                }
            } catch (Throwable ignored) {}
        }
        InetAddress addr = resolved.getHost();
        if (addr == null || addr.isLoopbackAddress()) return null;
        if (addr instanceof Inet4Address) return addr.getHostAddress();
        if (!addr.isLinkLocalAddress()) return addr.getHostAddress();
        return null;
    }

    /** Extracts Bluetooth MAC from mDNS TXT (used strictly for stable device identity, NOT WoL). */
    private static String extractBtAttr(NsdServiceInfo info) {
        try {
            Map<String, byte[]> attrs = info.getAttributes();
            if (attrs == null) return null;
            byte[] val = attrs.get("bt");
            if (val != null && val.length > 0) {
                return WakeOnLan.normalizeMac(new String(val, StandardCharsets.UTF_8));
            }
        } catch (Throwable ignored) {}
        return null;
    }

    /** Extracts LAN/Wi-Fi MAC from mDNS TXT when explicitly advertised (never uses Bluetooth bt=). */
    private static String extractWolMacAttr(NsdServiceInfo info) {
        try {
            Map<String, byte[]> attrs = info.getAttributes();
            if (attrs == null) return null;
            for (String key : new String[]{"mac", "eth"}) {
                byte[] val = attrs.get(key);
                if (val != null && val.length > 0) {
                    String mac = WakeOnLan.normalizeMac(new String(val, StandardCharsets.UTF_8));
                    if (mac != null) return mac;
                }
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private void acquireMulticastLockLocked() {
        if (wifi == null) return;
        try {
            if (multicastLock == null) {
                multicastLock = wifi.createMulticastLock("tenaya_mdns");
                multicastLock.setReferenceCounted(false);
            }
            if (!multicastLock.isHeld()) {
                multicastLock.acquire();
            }
        } catch (Throwable ignored) {}
    }

    private void releaseMulticastLockLocked() {
        try {
            if (multicastLock != null && multicastLock.isHeld()) {
                multicastLock.release();
            }
        } catch (Throwable ignored) {}
    }

    private void loadSaved() {
        String raw = prefs.getString(KEY_DEVICES, "[]");
        synchronized (lock) {
            try {
                JSONArray arr = new JSONArray(raw);
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o == null) continue;
                    String host = o.optString("host", "").trim();
                    if (host.isEmpty()) continue;
                    String name = o.optString("name", host).trim();
                    if (name.isEmpty()) name = host;
                    int port = o.optInt("port", DEFAULT_PORT);
                    boolean paired = o.optBoolean("paired", false);
                    String id = o.optString("id", "").trim();
                    // Separate real WoL MAC from legacy records where mDNS bt= was stored in "mac"
                    String wolMac = o.has("wol_mac") ? o.optString("wol_mac", null) : null;
                    if (wolMac == null && o.has("mac")) {
                        String legacyMac = WakeOnLan.normalizeMac(o.optString("mac", null));
                        if (legacyMac != null && !id.equals("bt:" + legacyMac)) {
                            wolMac = legacyMac;
                        }
                    }
                    if (id.isEmpty()) {
                        String normMac = WakeOnLan.normalizeMac(wolMac);
                        id = normMac != null ? ("mac:" + normMac) : ("ip:" + host);
                    }
                    devices.put(id, new Device(id, name, host, port, paired, wolMac));
                }
            } catch (Throwable ignored) {}
        }
    }

    private void saveLocked() {
        try {
            JSONArray arr = new JSONArray();
            for (Device d : devices.values()) {
                if (d.host == null || d.host.trim().isEmpty()) continue;
                JSONObject o = new JSONObject();
                o.put("id", d.id);
                o.put("name", d.name);
                o.put("host", d.host);
                o.put("port", d.port);
                o.put("paired", d.paired);
                if (d.mac != null) o.put("wol_mac", d.mac);
                arr.put(o);
            }
            prefs.edit().putString(KEY_DEVICES, arr.toString()).apply();
        } catch (Throwable ignored) {}
    }

    private void notifyListener() {
        if (listener == null) return;
        final List<Device> snap = getDevices();
        main.post(() -> listener.onDevicesChanged(snap));
    }
}
