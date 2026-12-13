package org.bookorbitlegacy;

import android.content.Context;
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
    }

    private static void reject(Context context) throws Exception {
        try {
            SessionVault.load(context).client();
            throw new AssertionError("Session accepted foreign metadata");
        } catch (GeneralSecurityException expected) { /* profile binding */ }
    }
}
