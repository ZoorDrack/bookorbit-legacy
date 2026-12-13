package org.bookorbitlegacy;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.security.KeyPairGeneratorSpec;
import android.util.Base64;
import java.math.BigInteger;
import java.security.*;
import java.util.*;
import javax.crypto.Cipher;
import javax.security.auth.x500.X500Principal;

/** One active native login. Each replacement gets its own non-exportable RSA key.
 * Only the fixed 64-byte BookOrbit refresh credential goes into the envelope.
 * No disk fallback if the platform keystore is unavailable. */
final class SessionVault {
    static final String FILE = "native_session";
    private static final String STORE = "AndroidKeyStore";
    private static final String PREFIX = "bookorbit.session.";
    private final SharedPreferences prefs;
    private final String alias, base;
    private final int userId;
    private final PublicKey publicKey;

    private SessionVault(SharedPreferences prefs, String alias, String base, int userId, PublicKey key) {
        this.prefs = prefs;
        this.alias = alias;
        this.base = base;
        this.userId = userId;
        this.publicKey = key;
    }

    private static KeyStore keys() throws Exception {
        KeyStore store = KeyStore.getInstance(STORE);
        store.load(null);
        return store;
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    static SessionVault create(Context context, String base, int userId, String refresh) throws Exception {
        String alias = PREFIX + UUID.randomUUID();
        try {
            Calendar end = Calendar.getInstance();
            end.add(Calendar.YEAR, 30);
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA", STORE);
            generator.initialize(new KeyPairGeneratorSpec.Builder(context.getApplicationContext())
                    .setAlias(alias).setKeySize(2048).setSerialNumber(BigInteger.ONE)
                    .setSubject(new X500Principal("CN=BookOrbit Legacy"))
                    .setStartDate(new Date(0)).setEndDate(end.getTime()).build());
            PublicKey key = generator.generateKeyPair().getPublic();
            SessionVault vault = new SessionVault(prefs(context), alias, base, userId, key);
            String envelope = vault.seal(refresh);
            if (!refresh.equals(vault.open(envelope)) || !vault.commit(envelope))
                throw new GeneralSecurityException("Не удалось сохранить вход.");
            return vault;
        } catch (Exception failure) {
            delete(alias);
            throw failure;
        }
    }

    static SessionVault load(Context context) throws Exception {
        SharedPreferences p = prefs(context);
        String alias = p.getString("alias", "");
        String base = p.getString("base", "");
        int userId = p.getInt("user", 0);
        if (!alias.startsWith(PREFIX) || userId <= 0 || !ServerAddress.normalize(base).equals(base))
            return null;
        return new SessionVault(p, alias, base, userId, keys().getCertificate(alias).getPublicKey());
    }

    Api client() throws Exception {
        return new Api(base, userId, open(prefs.getString("wrapped", "")), this);
    }

    private byte[] binding() throws Exception {
        return MessageDigest.getInstance("SHA-256").digest((base+"\n"+userId+"\n"+alias).getBytes("UTF-8"));
    }

    private String seal(String refresh) throws Exception {
        if (userId <= 0 || !refresh.matches("[a-f0-9]{64}")) throw new GeneralSecurityException();
        byte[] payload = Arrays.copyOf(binding(), 96);
        try {
            for (int i=0;i<64;i++) payload[i+32]=(byte) refresh.charAt(i);
            Cipher cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding");
            cipher.init(Cipher.ENCRYPT_MODE, publicKey);
            return Base64.encodeToString(cipher.doFinal(payload), Base64.NO_WRAP);
        } finally { Arrays.fill(payload, (byte)0); }
    }

    private String open(String envelope) throws Exception {
        Cipher cipher = Build.VERSION.SDK_INT < 23
                ? Cipher.getInstance("RSA/ECB/PKCS1Padding", "AndroidOpenSSL")
                : Cipher.getInstance("RSA/ECB/PKCS1Padding");
        cipher.init(Cipher.DECRYPT_MODE, keys().getKey(alias, null));
        byte[] payload = cipher.doFinal(Base64.decode(envelope, Base64.NO_WRAP));
        try {
            if (payload.length != 96 || !MessageDigest.isEqual(binding(), Arrays.copyOf(payload, 32)))
                throw new GeneralSecurityException();
            return new String(payload, 32, 64, "US-ASCII");
        } finally { Arrays.fill(payload, (byte)0); }
    }

    private boolean commit(String envelope) {
        return prefs.edit().putString("base", base).putInt("user", userId)
                .putString("alias", alias).putString("wrapped", envelope).commit();
    }

    // Rotation and removal run under the same lock as replacement in Api.
    boolean rotate(String refresh) throws Exception {
        return alias.equals(prefs.getString("alias", "")) && commit(seal(refresh));
    }

    static void clear(Context context) { clear(prefs(context), null); }
    void clear() { clear(prefs, alias); }

    private static void clear(SharedPreferences p, String expected) {
        String alias = p.getString("alias", "");
        if (expected != null && !expected.equals(alias)) return;
        p.edit().clear().commit();
        if (alias.startsWith(PREFIX)) new Thread(() -> delete(alias)).start();
    }

    private static void delete(String alias) {
        try { keys().deleteEntry(alias); }
        catch (Exception ignored) { /* ciphertext has been forgotten */ }
    }
}
