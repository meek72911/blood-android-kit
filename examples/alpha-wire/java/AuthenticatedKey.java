package local.family.vault.nativebridge;
import android.content.Context;
import android.security.keystore.*;
import java.io.*;
import java.security.*;
import javax.crypto.*;
import static android.security.keystore.KeyProperties.*;

/** Generic device-local non-exportable authenticated AES key.
 * Fail closed on missing key when caller indicates encrypted data exists.
 */
final class AuthenticatedKey {
    private static final Object LOCK=new Object();
    static Key open(String alias,boolean hasEncryptedData)throws Exception{
        if(alias==null||alias.length()<1||alias.length()>96)throw new GeneralSecurityException("Invalid key alias");
        synchronized(LOCK){
            KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);Key k;
            if(!ks.containsAlias(alias)){
                if(hasEncryptedData)throw new GeneralSecurityException("Missing storage key");
                KeyGenerator kg=KeyGenerator.getInstance(KEY_ALGORITHM_AES,"AndroidKeyStore");
                kg.init(new KeyGenParameterSpec.Builder(alias,PURPOSE_ENCRYPT|PURPOSE_DECRYPT)
                    .setBlockModes(BLOCK_MODE_GCM).setEncryptionPaddings(ENCRYPTION_PADDING_NONE)
                    .setKeySize(256).setUserAuthenticationRequired(true)
                    .setUserAuthenticationParameters(300,AUTH_DEVICE_CREDENTIAL|AUTH_BIOMETRIC_STRONG).build());
                k=kg.generateKey();
            }else k=ks.getKey(alias,null);
            if(k==null)throw new GeneralSecurityException("Storage key unavailable");return k;
        }
    }
}
