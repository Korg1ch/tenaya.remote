// SPDX-License-Identifier: GPL-3.0-or-later
package tenaya.korg1ch.remote.protocol;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.math.BigInteger;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.Principal;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;

import javax.net.ssl.KeyManager;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509KeyManager;
import javax.net.ssl.X509TrustManager;

/**
 * Generates and persists a software RSA-2048 + X.509 v3 client certificate in app-private storage,
 * computes ATVR v2 SHA-256 pairing secrets, and manages TOFU SHA-256 server certificate pinning.
 */
public final class AtvCertManager {
    private static final String KEY_FILE = "atvr_client.key";
    private static final String CERT_FILE = "atvr_client.der";
    private static final String PREF_PINS = "tv_cert_pins";

    public static final class PinException extends Exception {
        public static final int CODE_LENGTH = 1;
        public static final int CODE_MISMATCH = 2;
        public static final int CODE_UNSUPPORTED_KEY = 3;

        public final int code;

        public PinException(int code, String message) {
            super(message);
            this.code = code;
        }
    }

    private final Context appCtx;
    private final SharedPreferences pinPrefs;
    private volatile PrivateKey privateKey;
    private volatile X509Certificate clientCert;

    public AtvCertManager(Context ctx) {
        this.appCtx = ctx.getApplicationContext();
        this.pinPrefs = appCtx.getSharedPreferences(PREF_PINS, Context.MODE_PRIVATE);
    }

    /** Lazily loads or generates the RSA-2048 X.509 identity off the UI thread (called on network threads). */
    private synchronized void ensureKeypairLoaded() throws Exception {
        if (privateKey != null && clientCert != null) return;

        File keyFile = new File(appCtx.getFilesDir(), KEY_FILE);
        File certFile = new File(appCtx.getFilesDir(), CERT_FILE);

        PrivateKey loadedKey = null;
        X509Certificate loadedCert = null;

        if (keyFile.exists() && certFile.exists() && keyFile.length() > 0 && certFile.length() > 0) {
            try {
                byte[] kBytes = readAll(keyFile);
                byte[] cBytes = readAll(certFile);
                loadedKey = KeyFactory.getInstance("RSA")
                        .generatePrivate(new PKCS8EncodedKeySpec(kBytes));
                loadedCert = (X509Certificate) CertificateFactory.getInstance("X.509")
                        .generateCertificate(new ByteArrayInputStream(cBytes));
            } catch (Throwable corrupted) {
                keyFile.delete();
                certFile.delete();
                loadedKey = null;
                loadedCert = null;
            }
        }

        if (loadedKey != null && loadedCert != null) {
            this.privateKey = loadedKey;
            this.clientCert = loadedCert;
            return;
        }

        KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
        kpg.initialize(2048);
        KeyPair kp = kpg.generateKeyPair();
        byte[] certDer = buildSelfSignedCertDer(kp);

        writeAtomic(keyFile, kp.getPrivate().getEncoded());
        writeAtomic(certFile, certDer);

        this.privateKey = kp.getPrivate();
        this.clientCert = (X509Certificate) CertificateFactory.getInstance("X.509")
                .generateCertificate(new ByteArrayInputStream(certDer));
    }

    /**
     * Creates a TLSv1.2 context with the client identity.
     * Looks up a previously pinned SHA-256 server fingerprint by stable {@code deviceId} first,
     * falling back to {@code host} for legacy pins.
     */
    public SSLContext createSslContext(
            final X509Certificate[] outServerCert, final String deviceId, final String host) throws Exception {
        ensureKeypairLoaded();
        final X509Certificate cert = this.clientCert;
        final PrivateKey key = this.privateKey;
        String pin = (deviceId != null && !deviceId.isEmpty()) ? pinPrefs.getString(deviceId, null) : null;
        if (pin == null && host != null && !host.isEmpty()) {
            pin = pinPrefs.getString(host, null);
        }
        final String expectedPin = pin;

        X509KeyManager km = new X509KeyManager() {
            @Override
            public String[] getClientAliases(String keyType, Principal[] issuers) { return new String[]{"tenaya-remote"}; }

            @Override
            public String chooseClientAlias(String[] keyType, Principal[] issuers, Socket socket) { return "tenaya-remote"; }

            @Override
            public String[] getServerAliases(String keyType, Principal[] issuers) { return null; }

            @Override
            public String chooseServerAlias(String keyType, Principal[] issuers, Socket socket) { return null; }

            @Override
            public X509Certificate[] getCertificateChain(String alias) { return new X509Certificate[]{cert}; }

            @Override
            public PrivateKey getPrivateKey(String alias) { return key; }
        };

        X509TrustManager tm = new X509TrustManager() {
            @Override
            public void checkClientTrusted(X509Certificate[] chain, String authType) {}

            @Override
            public void checkServerTrusted(X509Certificate[] chain, String authType) throws CertificateException {
                if (chain == null || chain.length == 0) {
                    throw new CertificateException("Empty server certificate chain");
                }
                X509Certificate leaf = chain[0];
                if (outServerCert != null && outServerCert.length > 0) {
                    outServerCert[0] = leaf;
                }
                if (expectedPin != null) {
                    String actual = sha256Hex(leaf);
                    if (!expectedPin.equalsIgnoreCase(actual)) {
                        throw new CertificateException("Server certificate pin mismatch");
                    }
                }
            }

            @Override
            public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
        };

        SSLContext ctx = SSLContext.getInstance("TLSv1.2");
        ctx.init(new KeyManager[]{km}, new TrustManager[]{tm}, null);
        return ctx;
    }

    public boolean hasPin(String deviceId, String host) {
        if (deviceId != null && !deviceId.isEmpty() && pinPrefs.contains(deviceId)) return true;
        return host != null && !host.isEmpty() && pinPrefs.contains(host);
    }

    public String pinServerCert(String deviceId, String host, X509Certificate cert) {
        if (cert == null) return null;
        try {
            String fp = sha256Hex(cert);
            SharedPreferences.Editor ed = pinPrefs.edit();
            if (deviceId != null && !deviceId.isEmpty()) ed.putString(deviceId, fp);
            if (host != null && !host.isEmpty()) ed.putString(host, fp);
            if (fp.length() >= 16) ed.putString("cert:" + fp.substring(0, 16), fp);
            ed.apply();
            return fp;
        } catch (Throwable ignored) {
            return null;
        }
    }

    public void unpinServerCert(String deviceId, String host) {
        SharedPreferences.Editor ed = pinPrefs.edit();
        if (deviceId != null && !deviceId.isEmpty()) ed.remove(deviceId);
        if (host != null && !host.isEmpty()) ed.remove(host);
        ed.apply();
    }

    /**
     * Computes ATVR v2 PairingSecret:
     * SHA-256(clientMod || clientExp || serverMod || serverExp || secretBytes[1..3])
     */
    public byte[] computePairingSecret(X509Certificate serverCert, String hexPin) throws PinException, Exception {
        ensureKeypairLoaded();
        String clean = hexPin == null ? "" : hexPin.trim().replaceAll("[^0-9a-fA-F]", "");
        if (clean.length() != 6) {
            throw new PinException(PinException.CODE_LENGTH, "PIN must be 6 HEX chars");
        }
        byte[] codeBytes = new byte[3];
        for (int i = 0; i < 3; i++) {
            codeBytes[i] = (byte) Integer.parseInt(clean.substring(i * 2, i * 2 + 2), 16);
        }

        PublicKey cliRaw = clientCert.getPublicKey();
        PublicKey srvRaw = serverCert != null ? serverCert.getPublicKey() : null;
        if (!(cliRaw instanceof RSAPublicKey) || !(srvRaw instanceof RSAPublicKey)) {
            throw new PinException(PinException.CODE_UNSUPPORTED_KEY, "Server certificate does not use RSA");
        }
        RSAPublicKey cliPub = (RSAPublicKey) cliRaw;
        RSAPublicKey srvPub = (RSAPublicKey) srvRaw;

        MessageDigest sha = MessageDigest.getInstance("SHA-256");
        sha.update(unsignedBytes(cliPub.getModulus()));
        sha.update(unsignedBytes(cliPub.getPublicExponent()));
        sha.update(unsignedBytes(srvPub.getModulus()));
        sha.update(unsignedBytes(srvPub.getPublicExponent()));
        sha.update(codeBytes, 1, 2);
        byte[] digest = sha.digest();

        if (digest[0] != codeBytes[0]) {
            throw new PinException(PinException.CODE_MISMATCH, "Wrong PIN code");
        }
        return digest;
    }

    private static String sha256Hex(X509Certificate cert) throws CertificateException {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(cert.getEncoded());
            StringBuilder sb = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16));
                sb.append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (CertificateException e) {
            throw e;
        } catch (Exception e) {
            throw new CertificateException("Failed to hash certificate", e);
        }
    }

    private static byte[] unsignedBytes(BigInteger val) {
        byte[] b = val.toByteArray();
        if (b.length > 1 && b[0] == 0) {
            byte[] trimmed = new byte[b.length - 1];
            System.arraycopy(b, 1, trimmed, 0, trimmed.length);
            return trimmed;
        }
        return b;
    }

    // --- Minimal pure-Java ASN.1 DER builder for self-signed SHA256withRSA X.509 v3 cert ---
    private static byte[] buildSelfSignedCertDer(KeyPair kp) throws Exception {
        // OID 1.2.840.113549.1.1.11 (sha256WithRSAEncryption) + NULL
        byte[] algId = derSeq(concat(
                new byte[]{0x06, 0x09, 0x2A, (byte) 0x86, 0x48, (byte) 0x86, (byte) 0xF7, 0x0D, 0x01, 0x01, 0x0B},
                new byte[]{0x05, 0x00}
        ));
        // Subject/Issuer: CN=tenaya-remote
        byte[] cnAttr = derSeq(concat(
                new byte[]{0x06, 0x03, 0x55, 0x04, 0x03},
                derTag(0x0C, "tenaya-remote".getBytes(StandardCharsets.UTF_8))
        ));
        byte[] name = derSeq(derTag(0x31, cnAttr));
        // Validity: 2020-01-01 to 2049-12-31 UTC
        byte[] validity = derSeq(concat(
                derTag(0x17, "200101000000Z".getBytes(StandardCharsets.US_ASCII)),
                derTag(0x17, "491231235959Z".getBytes(StandardCharsets.US_ASCII))
        ));
        byte[] serialBytes = new byte[8];
        new SecureRandom().nextBytes(serialBytes);
        serialBytes[0] &= 0x7F;
        if (serialBytes[0] == 0) serialBytes[0] = 0x01;
        byte[] serial = derTag(0x02, serialBytes);

        byte[] version = derTag(0xA0, derTag(0x02, new byte[]{0x02}));
        byte[] spki = kp.getPublic().getEncoded();

        byte[] tbs = derSeq(concat(version, serial, algId, name, validity, name, spki));

        Signature sig = Signature.getInstance("SHA256withRSA");
        sig.initSign(kp.getPrivate());
        sig.update(tbs);
        byte[] sigBytes = sig.sign();

        byte[] bitStr = new byte[sigBytes.length + 1];
        bitStr[0] = 0x00;
        System.arraycopy(sigBytes, 0, bitStr, 1, sigBytes.length);

        return derSeq(concat(tbs, algId, derTag(0x03, bitStr)));
    }

    private static byte[] derSeq(byte[] content) {
        return derTag(0x30, content);
    }

    private static byte[] derTag(int tag, byte[] content) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(tag);
        int len = content.length;
        if (len < 128) {
            out.write(len);
        } else if (len < 256) {
            out.write(0x81);
            out.write(len);
        } else {
            out.write(0x82);
            out.write((len >> 8) & 0xFF);
            out.write(len & 0xFF);
        }
        out.write(content, 0, len);
        return out.toByteArray();
    }

    private static byte[] concat(byte[]... parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] p : parts) out.write(p, 0, p.length);
        return out.toByteArray();
    }

    private static byte[] readAll(File f) throws Exception {
        byte[] b = new byte[(int) f.length()];
        try (FileInputStream in = new FileInputStream(f)) {
            int off = 0;
            while (off < b.length) {
                int r = in.read(b, off, b.length - off);
                if (r < 0) break;
                off += r;
            }
        }
        return b;
    }

    private static void writeAtomic(File target, byte[] data) throws Exception {
        File tmp = new File(target.getParentFile(), target.getName() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(data);
            out.getFD().sync();
        }
        if (target.exists()) target.delete();
        if (!tmp.renameTo(target)) {
            try (FileOutputStream out = new FileOutputStream(target)) {
                out.write(data);
            }
            tmp.delete();
        }
        try {
            target.setReadable(false, false);
            target.setReadable(true, true);
            target.setWritable(false, false);
            target.setWritable(true, true);
        } catch (Throwable ignored) {}
    }
}