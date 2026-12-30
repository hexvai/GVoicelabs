package com.hexvai.banglavoice;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Stores the user's Gemini API key encrypted at rest.
 *
 * The AES-256 key lives in the Android Keystore and never leaves it.
 * Only the AES-GCM ciphertext (with its IV) is kept, in a private
 * SharedPreferences file that is excluded from backup. The plaintext
 * API key is never written to disk, logged, or put in the repository.
 */
final class ApiKeyStore {

    private static final String PREFS_NAME = "bolo_secure_prefs";
    private static final String KEY_CIPHERTEXT = "gemini_api_key_ciphertext";
    private static final String KEYSTORE_ALIAS = "bolo_gemini_api_key";
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final String FORMAT_VERSION = "v1";
    private static final int GCM_TAG_BITS = 128;

    private final SharedPreferences prefs;

    ApiKeyStore(Context context) {
        prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    boolean hasKey() {
        return prefs.contains(KEY_CIPHERTEXT);
    }

    /** Encrypts and saves the key, replacing any previously saved key. */
    void save(String apiKey) throws Exception {
        Cipher cipher = Cipher.getInstance(TRANSFORMATION);
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey());
        byte[] iv = cipher.getIV();
        byte[] ciphertext = cipher.doFinal(apiKey.getBytes(StandardCharsets.UTF_8));
        String stored = FORMAT_VERSION + ":"
                + Base64.encodeToString(iv, Base64.NO_WRAP) + ":"
                + Base64.encodeToString(ciphertext, Base64.NO_WRAP);
        prefs.edit().putString(KEY_CIPHERTEXT, stored).apply();
    }

    /**
     * Returns the decrypted key, or null when no key is saved or the
     * saved value can no longer be decrypted (for example after the
     * Keystore key was invalidated). Undecryptable data is removed so
     * the user can simply save the key again.
     */
    String load() {
        String stored = prefs.getString(KEY_CIPHERTEXT, null);
        if (stored == null) {
            return null;
        }
        try {
            String[] parts = stored.split(":", -1);
            if (parts.length != 3 || !FORMAT_VERSION.equals(parts[0])) {
                throw new IllegalStateException("Unknown stored key format");
            }
            byte[] iv = Base64.decode(parts[1], Base64.NO_WRAP);
            byte[] ciphertext = Base64.decode(parts[2], Base64.NO_WRAP);
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, getExistingKey(),
                    new GCMParameterSpec(GCM_TAG_BITS, iv));
            return new String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8);
        } catch (Exception e) {
            delete();
            return null;
        }
    }

    /** Removes the saved ciphertext and the Keystore key itself. */
    void delete() {
        prefs.edit().remove(KEY_CIPHERTEXT).apply();
        try {
            KeyStore keyStore = KeyStore.getInstance("AndroidKeyStore");
            keyStore.load(null);
            if (keyStore.containsAlias(KEYSTORE_ALIAS)) {
                keyStore.deleteEntry(KEYSTORE_ALIAS);
            }
        } catch (Exception ignored) {
            // The ciphertext is already gone; a leftover Keystore key
            // on its own reveals nothing and is reused or replaced.
        }
    }

    /** Masked form for display, e.g. "••••••••wxyz". Never the full key. */
    static String mask(String apiKey) {
        if (apiKey == null || apiKey.length() <= 4) {
            return "••••••••";
        }
        return "••••••••" + apiKey.substring(apiKey.length() - 4);
    }

    private SecretKey getOrCreateKey() throws Exception {
        SecretKey existing = getExistingKey();
        if (existing != null) {
            return existing;
        }
        KeyGenerator generator = KeyGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(
                KEYSTORE_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build());
        return generator.generateKey();
    }

    private SecretKey getExistingKey() throws Exception {
        KeyStore keyStore = KeyStore.getInstance("AndroidKeyStore");
        keyStore.load(null);
        if (!keyStore.containsAlias(KEYSTORE_ALIAS)) {
            return null;
        }
        return ((KeyStore.SecretKeyEntry) keyStore.getEntry(KEYSTORE_ALIAS, null))
                .getSecretKey();
    }
}
