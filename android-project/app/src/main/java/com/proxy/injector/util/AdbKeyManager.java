package com.proxy.injector.util;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;

/**
 * Persists an RSA-2048 keypair and self-signed X.509 certificate in app-private
 * SharedPreferences for ADB TLS/SPAKE2 authentication.
 */
public final class AdbKeyManager {
    private static final String PREF_NAME = "adb_key_store";
    private static final String KEY_PUBLIC = "rsa_public";
    private static final String KEY_PRIVATE = "rsa_private";
    private static final String KEY_CERT = "rsa_x509_cert";

    private AdbKeyManager() {}

    public static synchronized KeyPair getOrCreateKeyPair(Context context) throws Exception {
        SharedPreferences prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        String pubB64 = prefs.getString(KEY_PUBLIC, null);
        String privB64 = prefs.getString(KEY_PRIVATE, null);

        if (pubB64 != null && privB64 != null) {
            try {
                KeyFactory factory = KeyFactory.getInstance("RSA");
                PublicKey pub = factory.generatePublic(new X509EncodedKeySpec(Base64.decode(pubB64, Base64.NO_WRAP)));
                PrivateKey priv = factory.generatePrivate(new PKCS8EncodedKeySpec(Base64.decode(privB64, Base64.NO_WRAP)));
                return new KeyPair(pub, priv);
            } catch (Exception ignored) {
                // Regenerate corrupted keypair
            }
        }

        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair pair = generator.generateKeyPair();

        prefs.edit()
                .putString(KEY_PUBLIC, Base64.encodeToString(pair.getPublic().getEncoded(), Base64.NO_WRAP))
                .putString(KEY_PRIVATE, Base64.encodeToString(pair.getPrivate().getEncoded(), Base64.NO_WRAP))
                .remove(KEY_CERT)
                .apply();

        return pair;
    }

    public static synchronized Certificate getOrCreateCertificate(Context context, KeyPair keyPair) throws Exception {
        SharedPreferences prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        String certB64 = prefs.getString(KEY_CERT, null);
        if (certB64 != null) {
            try {
                byte[] der = Base64.decode(certB64, Base64.NO_WRAP);
                return CertificateFactory.getInstance("X.509").generateCertificate(new ByteArrayInputStream(der));
            } catch (Exception ignored) {
                // Regenerate certificate
            }
        }

        byte[] certDer = buildSelfSignedX509Der(keyPair);
        prefs.edit()
                .putString(KEY_CERT, Base64.encodeToString(certDer, Base64.NO_WRAP))
                .apply();
        return CertificateFactory.getInstance("X.509").generateCertificate(new ByteArrayInputStream(certDer));
    }

    public static String getDeviceIdentifier() {
        return "proxy-injector@" + android.os.Build.MODEL.replaceAll("\\s+", "_");
    }

    public static byte[] getPairingCodeBytes(String pairingCode) {
        return pairingCode.getBytes(StandardCharsets.UTF_8);
    }

    // Minimal ASN.1 DER X.509 v3 self-signed certificate builder (SHA256withRSA)
    private static byte[] buildSelfSignedX509Der(KeyPair keyPair) throws Exception {
        // OID 1.2.840.113549.1.1.11 (sha256WithRSAEncryption) + NULL
        byte[] sha256RsaAlgId = derSeq(concat(
                new byte[]{0x06, 0x09, 0x2A, (byte) 0x86, 0x48, (byte) 0x86, (byte) 0xF7, 0x0D, 0x01, 0x01, 0x0B},
                new byte[]{0x05, 0x00}
        ));

        // DN: CN=ProxyInjector
        byte[] cnBytes = "ProxyInjector".getBytes(StandardCharsets.UTF_8);
        byte[] attrTypeAndValue = derSeq(concat(
                new byte[]{0x06, 0x03, 0x55, 0x04, 0x03}, // OID 2.5.4.3 (commonName)
                derTlv(0x0C, cnBytes)                     // UTF8String
        ));
        byte[] name = derSeq(derTlv(0x31, attrTypeAndValue));

        // Validity: 2024-01-01 to 2049-01-01 UTCTime
        byte[] validity = derSeq(concat(
                derTlv(0x17, "240101000000Z".getBytes(StandardCharsets.US_ASCII)),
                derTlv(0x17, "490101000000Z".getBytes(StandardCharsets.US_ASCII))
        ));

        byte[] serialBytes = new BigInteger(64, new SecureRandom()).abs().toByteArray();
        if (serialBytes.length == 0 || (serialBytes[0] & 0x80) != 0) {
            serialBytes = concat(new byte[]{0x01}, serialBytes);
        }

        // TBSCertificate
        byte[] version = derTlv(0xA0, new byte[]{0x02, 0x01, 0x02}); // v3
        byte[] serial = derTlv(0x02, serialBytes);
        byte[] spki = keyPair.getPublic().getEncoded();

        byte[] tbs = derSeq(concat(
                version,
                serial,
                sha256RsaAlgId,
                name,
                validity,
                name,
                spki
        ));

        Signature sig = Signature.getInstance("SHA256withRSA");
        sig.initSign(keyPair.getPrivate());
        sig.update(tbs);
        byte[] signatureBytes = sig.sign();

        // BIT STRING with 0 unused bits
        byte[] sigBitString = derTlv(0x03, concat(new byte[]{0x00}, signatureBytes));

        return derSeq(concat(tbs, sha256RsaAlgId, sigBitString));
    }

    private static byte[] derSeq(byte[] content) {
        return derTlv(0x30, content);
    }

    private static byte[] derTlv(int tag, byte[] content) {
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

    private static byte[] concat(byte[]... arrays) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] arr : arrays) {
            out.write(arr, 0, arr.length);
        }
        return out.toByteArray();
    }
}
