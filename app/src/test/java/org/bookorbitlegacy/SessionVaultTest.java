package org.bookorbitlegacy;

import java.io.IOException;
import java.security.InvalidKeyException;
import java.security.KeyStoreException;
import org.junit.Test;
import static org.junit.Assert.*;

public class SessionVaultTest {
    @Test public void diagnosticsSeparateStagesAndNeverEchoPrivateDetails() {
        String secret="private-key-alias-or-token";
        for (SessionVault.Stage stage:SessionVault.Stage.values()) {
            SessionVault.Failure failure=new SessionVault.Failure(stage,
                    new IllegalStateException(secret,new InvalidKeyException(secret)));
            String display=failure.describe();
            assertTrue(display.contains(stage.code+"-INVALID"));
            assertFalse(display.contains(secret));
        }
    }

    @Test public void missingCertificateAndFailedWriteGiveDifferentAdvice() {
        String cert=new SessionVault.Failure(SessionVault.Stage.CERT,new KeyStoreException()).describe();
        String storage=new SessionVault.Failure(SessionVault.Stage.WRITE,new IOException()).describe();
        assertTrue(cert.contains("K2-STORE"));
        assertTrue(storage.contains("K5-IO"));
        assertTrue(storage.contains("свободное место"));
    }

    @Test public void detachedClientCannotReplaceAnActiveLogin() throws Exception {
        Api detached=new Api("https://example.org",1,"synthetic",null);
        assertFalse(detached.retrySave());
    }
}
