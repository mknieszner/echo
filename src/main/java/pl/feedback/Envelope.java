package pl.feedback;

import java.nio.ByteBuffer;
import java.security.*;
import java.security.spec.MGF1ParameterSpec;
import javax.crypto.*;
import javax.crypto.spec.*;

final class Envelope {
    private static final int MAGIC = 0x46424131;
    private static Cipher rsa(int mode, Key key) throws GeneralSecurityException {
        var cipher = Cipher.getInstance("RSA/ECB/OAEPPadding");
        cipher.init(mode,key,new OAEPParameterSpec("SHA-256","MGF1",MGF1ParameterSpec.SHA256,PSource.PSpecified.DEFAULT));
        return cipher;
    }

    static byte[] seal(PublicKey recipient, byte[] json) throws GeneralSecurityException {
        var generator = KeyGenerator.getInstance("AES");
        generator.init(256);
        var key = generator.generateKey();
        var wrapped = rsa(Cipher.ENCRYPT_MODE,recipient).doFinal(key.getEncoded());
        var aes = Cipher.getInstance("AES/GCM/NoPadding");
        aes.init(Cipher.ENCRYPT_MODE,key);
        var body = aes.doFinal(json);
        return ByteBuffer.allocate(20 + wrapped.length + body.length).putInt(MAGIC)
            .putInt(wrapped.length).put(wrapped).put(aes.getIV()).put(body).array();
    }

    static byte[] open(PrivateKey recipient, byte[] encrypted) throws GeneralSecurityException {
        var buffer = ByteBuffer.wrap(encrypted);
        if (buffer.getInt()!=MAGIC) throw new InvalidKeyException();
        int n = buffer.getInt();
        if (n<256 || n>1024) throw new InvalidKeyException();
        var wrapped = new byte[n];
        var iv = new byte[12];
        buffer.get(wrapped).get(iv);
        var key = rsa(Cipher.DECRYPT_MODE,recipient).doFinal(wrapped);
        var aes = Cipher.getInstance("AES/GCM/NoPadding");
        aes.init(Cipher.DECRYPT_MODE,new SecretKeySpec(key,"AES"),new GCMParameterSpec(128,iv));
        return aes.doFinal(encrypted,buffer.position(),buffer.remaining());
    }
}
