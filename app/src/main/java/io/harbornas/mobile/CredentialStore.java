package io.harbornas.mobile;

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

final class CredentialStore {
    private static final String ANDROID_KEYSTORE = "AndroidKeyStore";
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final String KEY_ALIAS = "harbor_nas_login_key";
    private static final String PREF_REMEMBER = "remember_password";
    private static final String PREF_IV = "saved_password_iv";
    private static final String PREF_CIPHER = "saved_password_cipher";
    private static final int GCM_TAG_BITS = 128;

    private CredentialStore() { }

    static boolean isRememberEnabled(SharedPreferences prefs) {
        return prefs != null && prefs.getBoolean(PREF_REMEMBER, false);
    }

    static String load(SharedPreferences prefs) {
        if (!isRememberEnabled(prefs)) return "";
        String ivText = prefs.getString(PREF_IV, "");
        String cipherText = prefs.getString(PREF_CIPHER, "");
        if (ivText.isEmpty() || cipherText.isEmpty()) return "";
        try {
            SecretKey key = existingKey();
            if (key == null) {
                clearSecret(prefs);
                return "";
            }
            byte[] iv = Base64.decode(ivText, Base64.NO_WRAP);
            byte[] encrypted = Base64.decode(cipherText, Base64.NO_WRAP);
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, iv));
            byte[] plain = cipher.doFinal(encrypted);
            return new String(plain, StandardCharsets.UTF_8);
        } catch (Exception ex) {
            clearSecret(prefs);
            return "";
        }
    }

    static boolean save(SharedPreferences prefs, String password) {
        if (prefs == null) return false;
        if (password == null || password.isEmpty()) {
            clear(prefs);
            return false;
        }
        try {
            SecretKey key = getOrCreateKey();
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, key);
            byte[] encrypted = cipher.doFinal(password.getBytes(StandardCharsets.UTF_8));
            byte[] iv = cipher.getIV();
            prefs.edit()
                    .putBoolean(PREF_REMEMBER, true)
                    .putString(PREF_IV, Base64.encodeToString(iv, Base64.NO_WRAP))
                    .putString(PREF_CIPHER, Base64.encodeToString(encrypted, Base64.NO_WRAP))
                    .apply();
            return true;
        } catch (Exception ex) {
            clearSecret(prefs);
            return false;
        }
    }

    static void clear(SharedPreferences prefs) {
        if (prefs == null) return;
        prefs.edit()
                .putBoolean(PREF_REMEMBER, false)
                .remove(PREF_IV)
                .remove(PREF_CIPHER)
                .apply();
    }

    static void clearSecret(SharedPreferences prefs) {
        if (prefs == null) return;
        prefs.edit()
                .remove(PREF_IV)
                .remove(PREF_CIPHER)
                .apply();
    }

    private static SecretKey existingKey() throws Exception {
        KeyStore store = KeyStore.getInstance(ANDROID_KEYSTORE);
        store.load(null);
        KeyStore.Entry entry = store.getEntry(KEY_ALIAS, null);
        if (entry instanceof KeyStore.SecretKeyEntry) {
            return ((KeyStore.SecretKeyEntry) entry).getSecretKey();
        }
        return null;
    }

    private static SecretKey getOrCreateKey() throws Exception {
        SecretKey existing = existingKey();
        if (existing != null) return existing;
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE);
        generator.init(new KeyGenParameterSpec.Builder(
                KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build());
        return generator.generateKey();
    }
}
