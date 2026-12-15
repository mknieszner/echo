package pl.feedback;

import org.junit.jupiter.api.Test;
import java.security.*;
import static org.junit.jupiter.api.Assertions.*;

class EnvelopeTest {
    @Test void onlyRecipientCanReadAuthenticData() throws Exception {
        var generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        var pair = generator.generateKeyPair();
        var input = "próba".getBytes();
        var encrypted = Envelope.seal(pair.getPublic(),input);
        assertArrayEquals(input,Envelope.open(pair.getPrivate(),encrypted));
        assertFalse(java.util.Arrays.equals(encrypted,Envelope.seal(pair.getPublic(),input)));
        var other = generator.generateKeyPair();
        assertThrows(GeneralSecurityException.class,()->Envelope.open(other.getPrivate(),encrypted));
        encrypted[encrypted.length-1]^=1;
        assertThrows(GeneralSecurityException.class,()->Envelope.open(pair.getPrivate(),encrypted));
    }
}
