package dev.anurag.tuck;

import android.content.*;
import android.security.keystore.*;
import android.util.Base64;
import java.security.*;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import static java.nio.charset.StandardCharsets.UTF_8;

final class Vault {
    private static final String ALIAS = "tuck.notion";
    private final SharedPreferences prefs;

    Vault(Context context) {
        prefs = context.getSharedPreferences("connection", Context.MODE_PRIVATE);
    }

    String page() { return prefs.getString("page", ""); }

    private SecretKey key() throws Exception {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        if (store.containsAlias(ALIAS)) return (SecretKey) store.getKey(ALIAS, null);
        KeyGenerator generator = KeyGenerator.getInstance("AES", "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(ALIAS,
            KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes("GCM").setEncryptionPaddings("NoPadding").build());
        return generator.generateKey();
    }

    void save(String page, String token) throws Exception {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key());
        cipher.updateAAD(page.getBytes(UTF_8));
        byte[] encrypted = cipher.doFinal(token.getBytes(UTF_8));
        if (!prefs.edit().putString("page",page)
            .putString("iv",Base64.encodeToString(cipher.getIV(), Base64.NO_WRAP))
            .putString("token",Base64.encodeToString(encrypted, Base64.NO_WRAP)).commit())
            throw new java.io.IOException();
    }

    String token() throws Exception {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128,
            Base64.decode(prefs.getString("iv",""), Base64.NO_WRAP)));
        cipher.updateAAD(page().getBytes(UTF_8));
        return new String(cipher.doFinal(Base64.decode(prefs.getString("token",""), Base64.NO_WRAP)), UTF_8);
    }

    void clear() throws Exception {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        store.deleteEntry(ALIAS);
        if (!prefs.edit().clear().commit()) throw new java.io.IOException();
    }
}
