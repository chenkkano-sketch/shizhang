package io.tallygarden.ledger;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Persists provider credentials as authenticated ciphertext using the Android Keystore. */
final class SettingsSecrets {
    private static final String VAULT = "assistant_credentials";
    private static final String ALIAS = "io.tallygarden.ledger.assistant.aes.v1";
    private static final String KEYSTORE = "AndroidKeyStore";
    private static final String CIPHER = "AES/GCM/NoPadding";
    private static final int TAG_BITS = 128;
    private static final int NONCE_BYTES = 12;

    private final SharedPreferences preferences;

    SettingsSecrets(Context context) {
        preferences = context.getSharedPreferences(VAULT, Context.MODE_PRIVATE);
    }

    boolean configured(String provider) {
        return preferences.contains(provider);
    }

    synchronized void put(String provider, String secret) throws GeneralSecurityException, IOException {
        if (secret.isEmpty()) {
            remove(provider);
            return;
        }
        Cipher cipher = Cipher.getInstance(CIPHER);
        cipher.init(Cipher.ENCRYPT_MODE, secretKey(true));
        cipher.updateAAD(provider.getBytes(StandardCharsets.UTF_8));
        byte[] iv = cipher.getIV();
        if (iv.length != NONCE_BYTES) throw new GeneralSecurityException("Unexpected nonce length");
        byte[] plain = secret.getBytes(StandardCharsets.UTF_8);
        byte[] encrypted;
        try {
            encrypted = cipher.doFinal(plain);
        } finally {
            Arrays.fill(plain, (byte) 0);
        }
        byte[] envelope = Arrays.copyOf(iv, iv.length + encrypted.length);
        System.arraycopy(encrypted, 0, envelope, iv.length, encrypted.length);
        if (!preferences.edit().putString(provider, Base64.encodeToString(envelope, Base64.NO_WRAP)).commit()) {
            throw new IOException("Credential storage failed");
        }
    }

    synchronized String get(String provider) throws GeneralSecurityException, IOException {
        String raw = preferences.getString(provider, "");
        if (raw.isEmpty()) return "";
        byte[] envelope;
        try {
            envelope = Base64.decode(raw, Base64.NO_WRAP);
        } catch (IllegalArgumentException invalid) {
            throw new GeneralSecurityException("Invalid credential envelope", invalid);
        }
        if (envelope.length < NONCE_BYTES + TAG_BITS / 8) {
            throw new GeneralSecurityException("Incomplete credential envelope");
        }
        Cipher cipher = Cipher.getInstance(CIPHER);
        cipher.init(Cipher.DECRYPT_MODE, secretKey(false), new GCMParameterSpec(TAG_BITS, envelope, 0, NONCE_BYTES));
        cipher.updateAAD(provider.getBytes(StandardCharsets.UTF_8));
        byte[] plain = cipher.doFinal(envelope, NONCE_BYTES, envelope.length - NONCE_BYTES);
        try {
            return new String(plain, StandardCharsets.UTF_8);
        } finally {
            Arrays.fill(plain, (byte) 0);
        }
    }

    synchronized void remove(String provider) throws IOException {
        if (!preferences.edit().remove(provider).commit()) throw new IOException("Credential removal failed");
    }

    private static SecretKey secretKey(boolean create) throws GeneralSecurityException, IOException {
        KeyStore keys = KeyStore.getInstance(KEYSTORE);
        keys.load(null);
        java.security.Key stored = keys.getKey(ALIAS, null);
        if (stored instanceof SecretKey) return (SecretKey) stored;
        if (!create) throw new GeneralSecurityException("Local encryption key unavailable");
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE);
        generator.init(new KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build());
        return generator.generateKey();
    }
}
