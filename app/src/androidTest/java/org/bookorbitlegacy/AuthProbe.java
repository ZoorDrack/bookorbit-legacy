package org.bookorbitlegacy;

import android.app.Instrumentation;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ScrollView;
import android.content.SharedPreferences;
import java.security.GeneralSecurityException;
import java.util.Arrays;

/** Disposable emulator profile only. No private device or account data. */
final class AuthProbe {
    static void check(Context context) throws Exception {
        String base = "http://10.0.2.2:18097";
        SharedPreferences p = context.getSharedPreferences(SessionVault.FILE, Context.MODE_PRIVATE);
        char[] chars = new char[64];
        Arrays.fill(chars, 'a');
        String first = new String(chars);
        SessionVault.create(context, base, 1, first);
        String wrapped = p.getString("wrapped", "");
        if (wrapped.isEmpty() || p.getAll().toString().contains(first))
            throw new AssertionError("Session envelope");
        SessionVault.clearOtherProfile(context,base,1);
        if (!wrapped.equals(p.getString("wrapped",""))) throw new AssertionError("Premature session removal");
        // A modified ciphertext must not be accepted under the KitKat IV compatibility path.
        int data=wrapped.lastIndexOf('.')+1;
        p.edit().putString("wrapped",wrapped.substring(0,data)+(wrapped.charAt(data)=='A' ? "B" : "A")
                +wrapped.substring(data+1)).apply();
        reject(context);
        p.edit().putString("wrapped",wrapped).apply();

        char[] longToken=new char[512];
        Arrays.fill(longToken,'X');
        String opaque=new org.json.JSONObject().put("native",new String(longToken)).toString();
        if (!SessionVault.load(context).rotate(opaque) || SessionVault.load(context).client()==null
                || p.getAll().toString().contains(new String(longToken))) throw new AssertionError("Opaque credential");
        p.edit().putString("wrapped",wrapped).commit();

        // A modified server or account must fail before any network request.
        p.edit().putInt("user", 2).apply();
        reject(context);
        p.edit().putInt("user", 1).putString("base",base+"/changed").apply();
        reject(context);
        p.edit().putString("base",base).apply();
        Api cold = Api.restore(context);
        if (cold == null || !base.equals(cold.base) || cold.userId != 1 || cold != Api.restore(context))
            throw new AssertionError("Restore or reuse");
        cold.libraries();
        if (wrapped.equals(p.getString("wrapped", ""))) throw new AssertionError("Missing refresh rotation");
        Api next = SessionVault.load(context).client();
        next.libraries();
        if (next.expired()) throw new AssertionError("Rotated session rejected");

        String previous = p.getString("alias", "");
        Api replacement = new Api(base);
        replacement.login("demo", "demo");
        if (!replacement.remember(context) || !cold.expired() || Api.restore(context) != replacement
                || previous.equals(p.getString("alias", ""))) throw new AssertionError("Session replacement");
        next.logout();
        if (SessionVault.load(context)==null) throw new AssertionError("Stale logout erased new session");
        replacement.logout();
        if (!p.getAll().isEmpty() || Api.restore(context)!=null)
            throw new AssertionError("Logout must clear persisted state immediately");
        SessionVault.create(context,base,1,first);
        SessionVault.clearOtherProfile(context,base,2);
        if (SessionVault.present(context)) throw new AssertionError("Another profile inherited a login");
    }

    // Each phase runs in a new OS process after am force-stop. No surviving static Api.
    static void process(Instrumentation runner,String phase) throws Exception {
        Context app=runner.getTargetContext();
        SharedPreferences store=app.getSharedPreferences(SessionVault.FILE,Context.MODE_PRIVATE);
        String base="http://10.0.2.2:18097";
        if (phase.equals("retry")) {
            // Both initial attempts fail before creating a key. On retry only the alternate
            // KitKat path works. A new process must still open and rotate the saved login.
            Context unavailable=new ContextWrapper(app) {
                int failures=3;
                @Override public Context getApplicationContext() {
                    if (failures-- > 0) throw new IllegalStateException("private diagnostic detail");
                    return app;
                }
            };
            Context login=new ContextWrapper(app) {
                @Override public Context getApplicationContext() { return unavailable; }
            };
            Api api=new Api(base);
            api.login("demo","demo");
            if (api.remember(login) || !api.canRetrySave() || Api.restore(app)!=api
                    || !api.persistenceProblem().contains("K1-STATE")
                    || api.persistenceProblem().contains("private") || SessionVault.present(app))
                throw new AssertionError("Transient failure must leave only a live session");
            if (!api.retrySave() || api.persistenceProblem()!=null || !SessionVault.present(app)
                    || store.getString("alias","").length()>32 || SessionVault.load(app).client()==null)
                throw new AssertionError("KitKat retry failed: "+api.persistenceProblem());
            return;
        }
        if (phase.equals("legacy")) {
            // Assemble the exact RSA-only format written by 0.0.22, then stop this process.
            char[] chars=new char[64];
            Arrays.fill(chars,'a');
            SessionVault.create(app,base,1,new String(chars));
            String alias=store.getString("alias","");
            java.security.KeyStore keys=java.security.KeyStore.getInstance("AndroidKeyStore");
            keys.load(null);
            javax.crypto.Cipher rsa=javax.crypto.Cipher.getInstance("RSA/ECB/PKCS1Padding");
            rsa.init(javax.crypto.Cipher.ENCRYPT_MODE,keys.getCertificate(alias).getPublicKey());
            byte[] binding=java.security.MessageDigest.getInstance("SHA-256")
                    .digest((base+"\n1\n"+alias).getBytes("UTF-8"));
            byte[] value=Arrays.copyOf(binding,96);
            Arrays.fill(value,32,96,(byte)'a');
            String old=android.util.Base64.encodeToString(rsa.doFinal(value),android.util.Base64.NO_WRAP);
            if (!store.edit().putString("wrapped",old).commit()) throw new AssertionError("Legacy fixture");
            return;
        }
        if (phase.equals("native") || phase.equals("cookie")) {
            Api api=new Api(base);
            api.login(phase.equals("cookie") ? "cookie" : "demo","demo");
            if (!api.remember(app)) throw new AssertionError("Session was not persisted: "+phase);
            String record=store.getAll().toString();
            if (record.contains("demo-test-token") || record.contains("unused") || record.contains("cccccccccccccccc"))
                throw new AssertionError("Unprotected session metadata");
            return;
        }
        String before=store.getString("wrapped","");
        boolean signedOut=phase.equals("signedOut");
        MainActivity activity=(MainActivity)runner.startActivitySync(new Intent(app,MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        boolean[] ready={false};
        for (int i=0;i<100 && !ready[0];i++) {
            runner.runOnMainSync(() -> {
                View screen=((ViewGroup)activity.findViewById(android.R.id.content)).getChildAt(0);
                if (signedOut) ready[0]=screen instanceof ScrollView;
                else if (screen instanceof ShelfView) {
                    ShelfView shelf=(ShelfView)screen;
                    ready[0]=shelf.reading!=null && shelf.reading.getCount()==2;
                }
            });
            if (!ready[0]) SystemClock.sleep(80);
        }
        if (!ready[0]) throw new AssertionError("Startup screen: "+phase);
        Api api=Api.restore(app);
        if (signedOut) {
            if (api!=null || SessionVault.present(app)) throw new AssertionError("Session survived logout");
        } else {
            if (api==null || api.libraries().length()!=6 || before.equals(store.getString("wrapped",""))
                    || !store.getString("wrapped","").startsWith("2."))
                throw new AssertionError("Cold rotation: "+phase);
            if (phase.equals("logout")) {
                api.logout();
                if (api.retrySave() || SessionVault.present(app)) throw new AssertionError("Retry after logout");
            }
        }
        runner.runOnMainSync(activity::finish);
    }

    private static void reject(Context context) throws Exception {
        try {
            SessionVault.load(context).client();
            throw new AssertionError("Session accepted foreign metadata");
        } catch (GeneralSecurityException expected) { /* profile binding */ }
    }
}
