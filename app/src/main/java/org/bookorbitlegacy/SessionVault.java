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
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.RSAKeyGenParameterSpec;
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

    static void clearOtherProfile(Context context,String base,int userId) {
        SharedPreferences p=prefs(context);
        if (p.contains("wrapped") && (p.getInt("user",0)!=userId || !base.equals(p.getString("base",""))))
            clear(p,null);
    }

    enum Stage {
        KEY("K1","Android не создал ключ для входа."),
        CERT("K2","Android не открыл сертификат созданного ключа."),
        SEAL("K3","Не удалось зашифровать данные для продления входа."),
        OPEN("K4","Android не расшифровал проверочную запись."),
        WRITE("K5","Не удалось записать зашифрованные данные. Проверь свободное место на устройстве.");

        final String code,description;
        Stage(String code,String description) { this.code=code; this.description=description; }
    }

    // Never show provider messages: they can include key aliases or credential data.
    static final class Failure extends GeneralSecurityException {
        final Stage stage;
        Failure(Stage stage,Throwable cause) {
            super(stage.code,cause);
            this.stage=stage;
        }

        String describe() {
            String reason="OTHER";
            Throwable cause=getCause();
            for (int i=0;cause!=null && i<6;i++,cause=cause.getCause()) {
                if (cause instanceof KeyStoreException) reason="STORE";
                else if (cause instanceof UnrecoverableKeyException) reason="KEY";
                else if (cause instanceof InvalidKeyException) reason="INVALID";
                else if (cause instanceof InvalidAlgorithmParameterException) reason="PARAM";
                else if (cause instanceof NoSuchAlgorithmException || cause instanceof NoSuchProviderException
                        || cause instanceof LinkageError) reason="PROVIDER";
                else if (cause instanceof javax.crypto.BadPaddingException) reason="DATA";
                else if (cause instanceof IllegalStateException) reason="STATE";
                else if (cause instanceof SecurityException) reason="ACCESS";
                else if (cause instanceof java.io.IOException) reason="IO";
            }
            return stage.description+"\nКод "+stage.code+"-"+reason;
        }
    }

    static SessionVault create(Context context, String base, int userId, String refresh) throws Exception {
        try {
            return generate(context,base,userId,refresh,false);
        } catch (Failure first) {
            if (first.stage==Stage.WRITE) throw first;
            try {
                return generate(context,base,userId,refresh,true);
            } catch (Failure second) {
                // Report the furthest step reached if the alternate specification was rejected.
                throw first.stage.ordinal()>second.stage.ordinal() ? first : second;
            }
        }
    }

    private static SessionVault generate(Context context,String base,int userId,String refresh,
                                         boolean compatibility) throws Failure {
        String alias=PREFIX+UUID.randomUUID();
        Stage stage=Stage.KEY;
        try {
            if (compatibility) {
                // Keep the alternate alias short for legacy keystore implementations.
                byte[] suffix=new byte[9];
                new SecureRandom().nextBytes(suffix);
                alias=PREFIX+Base64.encodeToString(suffix,Base64.URL_SAFE|Base64.NO_WRAP|Base64.NO_PADDING);
            }
            Calendar end=Calendar.getInstance();
            end.add(Calendar.YEAR,10);
            KeyPairGenerator generator=KeyPairGenerator.getInstance("RSA",STORE);
            KeyPairGeneratorSpec.Builder spec=new KeyPairGeneratorSpec.Builder(context.getApplicationContext())
                    .setAlias(alias).setSerialNumber(BigInteger.ONE)
                    .setSubject(new X500Principal("CN=BookOrbit Legacy"))
                    .setStartDate(new Date()).setEndDate(end.getTime());
            if (!compatibility) spec.setKeySize(2048);
            else if (Build.VERSION.SDK_INT<23) {
                // KitKat otherwise uses the same 2048-bit default on both attempts.
                // Supplying the public exponent changes the arguments sent to keymaster.
                spec.setAlgorithmParameterSpec(new RSAKeyGenParameterSpec(2048,RSAKeyGenParameterSpec.F4));
            }
            generator.initialize(spec.build());
            generator.generateKeyPair();
            // Exercise the same path used by a fresh process before reporting success.
            stage=Stage.CERT;
            PublicKey key=publicKey(alias);
            stage=Stage.WRITE;
            SharedPreferences p=prefs(context);
            SessionVault vault=new SessionVault(p,alias,base,userId,key);
            stage=Stage.SEAL;
            String envelope=vault.seal(refresh);
            stage=Stage.OPEN;
            if (!refresh.equals(vault.open(envelope))) throw new GeneralSecurityException();
            stage=Stage.WRITE;
            String previous=p.getString("alias","");
            if (!vault.commit(envelope)) throw new java.io.IOException();
            if (previous.startsWith(PREFIX) && !previous.equals(alias)) delete(previous);
            return vault;
        } catch (Exception | LinkageError failure) {
            delete(alias);
            throw new Failure(stage,failure);
        }
    }

    private static PublicKey publicKey(String alias) throws Exception {
        java.security.cert.Certificate certificate=keys().getCertificate(alias);
        if (certificate==null) throw new KeyStoreException();
        PublicKey key=certificate.getPublicKey();
        // A provider can expose a usable RSA key without an exportable X.509 encoding.
        if (!(key instanceof RSAPublicKey) || Build.VERSION.SDK_INT>=23)
            key=KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(key.getEncoded()));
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

    private byte[] binding() throws GeneralSecurityException {
        return MessageDigest.getInstance("SHA-256").digest(
                (base+"\n"+userId+"\n"+alias).getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    private static final String RSA="RSA/ECB/PKCS1Padding";

    private byte[] decrypt(byte[] wrapped) throws Exception {
        Key key=keys().getKey(alias,null);
        if (!(key instanceof PrivateKey)) throw new InvalidKeyException();
        if (Build.VERSION.SDK_INT<23) {
            try {
                return decrypt(Cipher.getInstance(RSA,"AndroidOpenSSL"),key,wrapped);
            } catch (GeneralSecurityException | RuntimeException unsupported) {
                // A vendor ROM may expose the key only to its own provider.
            }
        }
        try {
            return decrypt(Cipher.getInstance(RSA),key,wrapped);
        } catch (GeneralSecurityException | RuntimeException unsupported) {
            if (Build.VERSION.SDK_INT>=23) throw unsupported;
            // Same RSA padding, alternate transformation name used by older providers.
            return decrypt(Cipher.getInstance("RSA/None/PKCS1Padding"),key,wrapped);
        }
    }

    private static byte[] decrypt(Cipher cipher,Key key,byte[] wrapped) throws GeneralSecurityException {
        cipher.init(Cipher.DECRYPT_MODE,key);
        return cipher.doFinal(wrapped);
    }

    private Cipher aes(int mode,byte[] key,byte[] iv) throws GeneralSecurityException {
        Cipher cipher;
        SecretKeySpec secret=new SecretKeySpec(key,"AES");
        if (Build.VERSION.SDK_INT>=21) {
            cipher=Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(mode,secret,new GCMParameterSpec(128,iv));
        } else {
            // Our bundled Conscrypt uses a 128-bit tag for IvParameterSpec. This avoids
            // relying on the ROM's GCM parameter implementation on KitKat.
            cipher=Cipher.getInstance("AES/GCM/NoPadding",Conscrypt.newProvider());
            cipher.init(mode,secret,new IvParameterSpec(iv));
        }
        cipher.updateAAD(binding());
        return cipher;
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
            byte[] encrypted=aes(Cipher.ENCRYPT_MODE,key,iv).doFinal(value);
            if (encrypted.length!=value.length+16) throw new GeneralSecurityException();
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
            byte[] value=aes(Cipher.DECRYPT_MODE,key,iv).doFinal(decode(parts[3]));
            try { return new String(value,"UTF-8"); }
            finally { Arrays.fill(value,(byte)0); }
        } finally { Arrays.fill(key,(byte)0); }
    }

    private boolean commit(String envelope) {
        String oldAlias=prefs.getString("alias",null),oldEnvelope=prefs.getString("wrapped",null);
        String oldBase=prefs.getString("base",null);
        int oldUser=prefs.getInt("user",0);
        if (prefs.edit().putString("base", base).putInt("user", userId)
                .putString("alias", alias).putString("wrapped", envelope).commit()) return true;
        // Even a failed commit updates SharedPreferences in memory. Do not retain
        // a reference to the new key that the caller will discard on failure.
        SharedPreferences.Editor restore=prefs.edit();
        if (oldEnvelope==null || oldAlias==null) restore.clear();
        else restore.putString("alias",oldAlias).putString("wrapped",oldEnvelope)
                .putString("base",oldBase).putInt("user",oldUser);
        restore.apply();
        return false;
    }

    // Rotation and removal run under the same lock as replacement in Api.
    boolean rotate(String refresh) throws Exception {
        if (!alias.equals(prefs.getString("alias", ""))) return false;
        String envelope=seal(refresh);
        return refresh.equals(open(envelope)) && commit(envelope);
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
        catch (Exception | LinkageError ignored) { /* ciphertext has been forgotten */ }
    }
}
