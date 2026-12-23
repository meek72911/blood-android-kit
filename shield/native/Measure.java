package local.shield;
import java.util.*;
import javax.crypto.*;
public class Measure {
    private static volatile int sink;
    public static void main(String[] args) throws Exception {
        byte[] data=new byte[1024*1024];
        KeyGenerator generator=KeyGenerator.getInstance("AES");
        generator.init(256);
        SecretKey key=generator.generateKey();
        for(int i=0;i<6;i++){
            int count=0;
            long t=System.nanoTime();
            for(int n=0;n<100000;n++) if(Policy.allowed(1,31,n))count++;
            long jni=System.nanoTime()-t;
            sink=count;
            if(count!=100000) throw new AssertionError();
            Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE,key);
            t=System.nanoTime();
            byte[] record=Vault.seal(c,new byte[]{1},data);
            long seal=System.nanoTime()-t;
            t=System.nanoTime();
            try(Vault.Document doc=Vault.open(Vault.decrypt(key,record),record)){
                if(!Arrays.equals(data,doc.data))throw new AssertionError();
            }
            System.out.println(jni+" "+seal+" "+(System.nanoTime()-t));
        }
    }
}
