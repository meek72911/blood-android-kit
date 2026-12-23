package local.shield;

import android.os.Build;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyInfo;
import android.security.keystore.KeyProperties;
import java.security.KeyStore;
import java.security.UnrecoverableKeyException;
import javax.crypto.SecretKey;
import javax.crypto.SecretKeyFactory;
import javax.crypto.KeyGenerator;

final class DeviceKeys {
    private static final String PROVIDER = "AndroidKeyStore";

    private static String alias(boolean restored) {
        return restored ? "shield.fixture.recovery.v1" : "shield.fixture.source.v1";
    }

    static void removeDemoKeys() throws Exception {
        KeyStore ks = KeyStore.getInstance(PROVIDER);
        ks.load(null);
        for (boolean restored : new boolean[]{true, false}) {
            if (ks.containsAlias(alias(restored))) ks.deleteEntry(alias(restored));
        }
    }

    private static KeyInfo info(SecretKey key) throws Exception {
        SecretKeyFactory f = SecretKeyFactory.getInstance(key.getAlgorithm(), PROVIDER);
        return (KeyInfo) f.getKeySpec(key, KeyInfo.class);
    }

    static boolean credential(SecretKey key) throws Exception {
        KeyInfo info = info(key);
        if (!info.isUserAuthenticationRequired() || info.getUserAuthenticationValidityDurationSeconds() > 0)
            throw new UnrecoverableKeyException();
        return (info.getUserAuthenticationType() & KeyProperties.AUTH_DEVICE_CREDENTIAL) != 0;
    }

    // Called only by the serialized worker. A cancelled import can leave an unused key.
    static SecretKey load(boolean restored, boolean importingIntoEmptySlot, boolean allowCredential, boolean strongBox) throws Exception {
        String alias = alias(restored);
        KeyStore ks = KeyStore.getInstance(PROVIDER);
        ks.load(null);
        if (ks.containsAlias(alias)) {
            SecretKey existing = (SecretKey) ks.getKey(alias, null);
            if (existing == null) throw new UnrecoverableKeyException();
            if (strongBox && (Build.VERSION.SDK_INT < 31 ||
                    info(existing).getSecurityLevel() != KeyProperties.SECURITY_LEVEL_STRONGBOX))
                throw new UnrecoverableKeyException();
            return existing;
        }
        if (!importingIntoEmptySlot) throw new UnrecoverableKeyException();
        KeyGenerator gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER);
        gen.init(new KeyGenParameterSpec.Builder(alias,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setUserAuthenticationRequired(true)
                .setIsStrongBoxBacked(strongBox)
                .setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG |
                        (allowCredential ? KeyProperties.AUTH_DEVICE_CREDENTIAL : 0))
                .setInvalidatedByBiometricEnrollment(!allowCredential)
                .build());
        SecretKey key = gen.generateKey();
        if (strongBox && (Build.VERSION.SDK_INT < 31 ||
                info(key).getSecurityLevel() != KeyProperties.SECURITY_LEVEL_STRONGBOX))
            throw new UnrecoverableKeyException();
        return key;
    }

    @SuppressWarnings("deprecation")
    static String protection(SecretKey key) throws Exception {
        KeyInfo info = info(key);
        if (Build.VERSION.SDK_INT < 31) {
            return info.isInsideSecureHardware() ? "Hardware (type unavailable)" : "No hardware reported";
        }
        switch (info.getSecurityLevel()) {
            case KeyProperties.SECURITY_LEVEL_STRONGBOX: return "StrongBox";
            case KeyProperties.SECURITY_LEVEL_TRUSTED_ENVIRONMENT: return "Trusted environment";
            case KeyProperties.SECURITY_LEVEL_SOFTWARE: return "Software";
            default: return "Unknown security level";
        }
    }
}
