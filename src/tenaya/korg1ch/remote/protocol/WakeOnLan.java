// SPDX-License-Identifier: GPL-3.0-or-later
package tenaya.korg1ch.remote.protocol;

import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.util.Locale;

/**
 * Sends standard IEEE 802.3 Wake-on-LAN (WoL) UDP Magic Packets (6x 0xFF + 16x MAC)
 * bound to the active Wi-Fi/Ethernet network so phone VPNs do not swallow LAN broadcasts.
 */
public final class WakeOnLan {
    private static final int WOL_PORT = 9;

    private WakeOnLan() {}

    /** Normalizes a MAC address string to uppercase AA:BB:CC:DD:EE:FF, or returns null if invalid. */
    public static String normalizeMac(String raw) {
        if (raw == null) return null;
        String hex = raw.replaceAll("[^0-9a-fA-F]", "").toUpperCase(Locale.US);
        if (hex.length() != 12) return null;
        // Reject all-zeros or broadcast MAC
        if (hex.equals("000000000000") || hex.equals("FFFFFFFFFFFF")) return null;
        StringBuilder sb = new StringBuilder(17);
        for (int i = 0; i < 12; i += 2) {
            if (i > 0) sb.append(':');
            sb.append(hex.charAt(i)).append(hex.charAt(i + 1));
        }
        return sb.toString();
    }

    /** Sends a 3-packet WoL burst asynchronously on a background thread. */
    public static void sendAsync(final ConnectivityManager cm, final String mac, final String lastHost) {
        final String clean = normalizeMac(mac);
        if (clean == null) return;
        new Thread(() -> sendBurst(cm, clean, lastHost), "tenaya-wol").start();
    }

    private static void sendBurst(ConnectivityManager cm, String cleanMac, String lastHost) {
        byte[] macBytes = parseMacBytes(cleanMac);
        if (macBytes == null) return;

        byte[] packet = new byte[6 + 16 * 6];
        for (int i = 0; i < 6; i++) packet[i] = (byte) 0xFF;
        for (int i = 0; i < 16; i++) {
            System.arraycopy(macBytes, 0, packet, 6 + i * 6, 6);
        }

        String subnetBcast = computeSubnetBroadcast(lastHost);
        DatagramSocket sock = null;
        try {
            sock = new DatagramSocket();
            sock.setBroadcast(true);
            bindToLan(cm, sock);

            InetAddress globalBcast = InetAddress.getByName("255.255.255.255");
            InetAddress subAddr = subnetBcast != null ? InetAddress.getByName(subnetBcast) : null;

            for (int burst = 0; burst < 3; burst++) {
                sock.send(new DatagramPacket(packet, packet.length, globalBcast, WOL_PORT));
                if (subAddr != null) {
                    sock.send(new DatagramPacket(packet, packet.length, subAddr, WOL_PORT));
                }
                if (burst < 2) {
                    try {
                        Thread.sleep(65L);
                    } catch (InterruptedException ignored) {
                        break;
                    }
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (sock != null) {
                try {
                    sock.close();
                } catch (Throwable ignored) {}
            }
        }
    }

    private static byte[] parseMacBytes(String cleanMac) {
        String[] parts = cleanMac.split(":");
        if (parts.length != 6) return null;
        byte[] out = new byte[6];
        for (int i = 0; i < 6; i++) {
            out[i] = (byte) Integer.parseInt(parts[i], 16);
        }
        return out;
    }

    private static String computeSubnetBroadcast(String ip) {
        if (ip == null) return null;
        String[] p = ip.trim().split("\\.");
        if (p.length != 4) return null;
        for (String part : p) {
            try {
                int v = Integer.parseInt(part);
                if (v < 0 || v > 255) return null;
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return p[0] + "." + p[1] + "." + p[2] + ".255";
    }

    @SuppressWarnings("deprecation")
    private static void bindToLan(ConnectivityManager cm, DatagramSocket sock) {
        if (cm == null) return;
        try {
            Network[] nets = cm.getAllNetworks();
            if (nets == null) return;
            for (Network n : nets) {
                NetworkCapabilities caps = cm.getNetworkCapabilities(n);
                if (caps != null
                        && (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                            || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))
                        && !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                    n.bindSocket(sock);
                    return;
                }
            }
        } catch (Throwable ignored) {}
    }
}
