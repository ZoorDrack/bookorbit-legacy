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
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.X509EncodedKeySpec;
import org.conscrypt.Conscrypt;
import javax.security.auth.x500.X500Principal;

/** One encrypted refresh credential. Never fall back to a key stored alongside the data. */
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

    static boolean present(Context context) {
        return prefs(context).contains("wrapped");
    }

    static SessionVault create(Context context, String base, int userId, String refresh) throws Exception {
        try {
            return generate(context,base,userId,refresh,false);
        } catch (GeneralSecurityException | RuntimeException legacyFailure) {
            // Some early providers accept only the RSA default size. Verify it below.
            return generate(context,base,userId,refresh,true);
        }
    }

    private static SessionVault generate(Context context,String base,int userId,String refresh,
                                         boolean defaults) throws Exception {
        String alias=PREFIX+UUID.randomUUID();
        try {
            Calendar end=Calendar.getInstance();
            end.add(Calendar.YEAR,10);
            KeyPairGenerator generator=KeyPairGenerator.getInstance("RSA",STORE);
            KeyPairGeneratorSpec.Builder spec=new KeyPairGeneratorSpec.Builder(context.getApplicationContext())
                    .setAlias(alias).setSerialNumber(BigInteger.ONE)
                    .setSubject(new X500Principal("CN=BookOrbit Legacy"))
                    .setStartDate(new Date(0)).setEndDate(end.getTime());
            if (!defaults) spec.setKeySize(2048);
            generator.initialize(spec.build());
            generator.generateKeyPair();
            // Exercise the same path used by a fresh process before reporting success.
            SessionVault vault=new SessionVault(prefs(context),alias,base,userId,publicKey(alias));
            String envelope=vault.seal(refresh);
            if (!refresh.equals(vault.open(envelope)) || !vault.commit(envelope))
                throw new GeneralSecurityException("Не удалось сохранить вход.");
            return vault;
        } catch (Exception failure) {
            delete(alias);
            throw failure;
        }
    }

    private static PublicKey publicKey(String alias) throws Exception {
        java.security.cert.Certificate certificate=keys().getCertificate(alias);
        if (certificate==null) throw new KeyStoreException();
        PublicKey key=KeyFactory.getInstance("RSA").generatePublic(
                new X509EncodedKeySpec(certificate.getPublicKey().getEncoded()));
        if (!(key instanceof RSAPublicKey) || ((RSAPublicKey)key).getModulus().bitLength()<2048)
            throw new InvalidKeyException();
        return key;
    }

    static SessionVault load(Context context) throws Exception {
        SharedPreferences p=prefs(context);
        String alias=p.getString("alias","");
        String base=p.getString("base","");
        int userId=p.getInt("user",0);
        if (!alias.startsWith(PREFIX) || userId<=0 || !ServerAddress.normalize(base).equals(base))
            return null;
        return new SessionVault(p,alias,base,userId,publicKey(alias));
    }

    Api client() throws Exception {
        return new Api(base,userId,open(prefs.getString("wrapped","")),this);
    }

    private byte[] binding() throws Exception {
        return MessageDigest.getInstance("SHA-256").digest((base+"\n"+userId+"\n"+alias).getBytes("UTF-8"));
    }

    private static final String RSA="RSA/ECB/PKCS1Padding";

    private byte[] decrypt(byte[] wrapped) throws Exception {
        Key key=keys().getKey(alias,null);
        if (!(key instanceof PrivateKey)) throw new InvalidKeyException();
        Cipher cipher;
        if (Build.VERSION.SDK_INT<23) {
            try {
                cipher=Cipher.getInstance(RSA,"AndroidOpenSSL");
                cipher.init(Cipher.DECRYPT_MODE,key);
                return cipher.doFinal(wrapped);
            } catch (GeneralSecurityException | RuntimeException unsupported) {
                // A vendor ROM may expose the key only to its own provider.
            }
        }
        cipher=Cipher.getInstance(RSA);
        cipher.init(Cipher.DECRYPT_MODE,key);
        return cipher.doFinal(wrapped);
    }

    private static Cipher aes() throws GeneralSecurityException {
        if (Build.VERSION.SDK_INT>=21) return Cipher.getInstance("AES/GCM/NoPadding");
        try { return Cipher.getInstance("AES/GCM/NoPadding",Conscrypt.newProvider()); }
        catch (LinkageError unavailable) { throw new GeneralSecurityException(unavailable); }
    }

    private String seal(String refresh) throws Exception {
        if (userId<=0 || refresh==null || refresh.isEmpty() || refresh.length()>8192)
            throw new GeneralSecurityException();
        byte[] value=refresh.getBytes("UTF-8");
        byte[] key=new byte[32], iv=new byte[12];
        try {
            SecureRandom random=new SecureRandom();
            random.nextBytes(key);
            random.nextBytes(iv);
            Cipher cipher=aes();
            cipher.init(Cipher.ENCRYPT_MODE,new SecretKeySpec(key,"AES"),new GCMParameterSpec(128,iv));
            cipher.updateAAD(binding());
            byte[] encrypted=cipher.doFinal(value);
            Cipher wrapper=Cipher.getInstance(RSA);
            wrapper.init(Cipher.ENCRYPT_MODE,publicKey);
            return "2."+encode(wrapper.doFinal(key))+"."+encode(iv)+"."+encode(encrypted);
        } finally {
            Arrays.fill(key,(byte)0);
            Arrays.fill(value,(byte)0);
        }
    }

    private static String encode(byte[] bytes) { return Base64.encodeToString(bytes,Base64.NO_WRAP); }
    private static byte[] decode(String value) { return Base64.decode(value,Base64.NO_WRAP); }

    private String open(String envelope) throws Exception {
        if (envelope.length()>50000) throw new GeneralSecurityException();
        if (!envelope.startsWith("2.")) {
            // 0.0.19–0.0.22. The next successful refresh replaces the old record.
            byte[] payload=decrypt(decode(envelope));
            try {
                if (payload.length!=96 || !MessageDigest.isEqual(binding(),Arrays.copyOf(payload,32)))
                    throw new GeneralSecurityException();
                return new String(payload,32,64,"US-ASCII");
            } finally { Arrays.fill(payload,(byte)0); }
        }
        String[] parts=envelope.split("\\.",4);
        if (parts.length!=4) throw new GeneralSecurityException();
        byte[] key=decrypt(decode(parts[1]));
        try {
            byte[] iv=decode(parts[2]);
            if (key.length!=32 || iv.length!=12) throw new GeneralSecurityException();
            Cipher cipher=aes();
            cipher.init(Cipher.DECRYPT_MODE,new SecretKeySpec(key,"AES"),new GCMParameterSpec(128,iv));
            cipher.updateAAD(binding());
            byte[] value=cipher.doFinal(decode(parts[3]));
            try { return new String(value,"UTF-8"); }
            finally { Arrays.fill(value,(byte)0); }
        } finally { Arrays.fill(key,(byte)0); }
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
    void retireKey() { delete(alias); }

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
