package com.myplyr.mobile;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Arrays;

import static org.junit.Assert.*;

/**
 * Unit tests for EncryptedBackupHelper AES-256-GCM + PBKDF2WithHmacSHA256
 * roundtrip, header detection, wrong-password rejection, and tamper protection.
 */
public class EncryptedBackupHelperTest {

    @Test
    public void encryptDecryptRoundtripPreservesArabicAndJsonPayload() throws Exception {
        String payload = "{\"version\":2,\"subs\":[{\"name\":\"اشتراك العربية\"}],\"api_key\":\"sk-test-12345\"}";
        String password = "Strong!Password#2026";

        byte[] encrypted = EncryptedBackupHelper.encrypt(payload, password);
        assertTrue(EncryptedBackupHelper.isEncryptedBackup(encrypted));

        byte[] magic = EncryptedBackupHelper.MAGIC_HEADER.getBytes(StandardCharsets.US_ASCII);
        for (int i = 0; i < magic.length; i++) {
            assertEquals(magic[i], encrypted[i]);
        }

        String decrypted = EncryptedBackupHelper.decryptToString(encrypted, password);
        assertEquals(payload, decrypted);
    }

    @Test
    public void encryptProducesUniqueSaltAndIvPerCall() throws Exception {
        String payload = "{\"ok\":true}";
        String password = "same-password";

        byte[] first = EncryptedBackupHelper.encrypt(payload, password);
        byte[] second = EncryptedBackupHelper.encrypt(payload, password);

        assertFalse("Ciphertext must differ due to random salt & IV", Arrays.equals(first, second));
        assertEquals(payload, EncryptedBackupHelper.decryptToString(first, password));
        assertEquals(payload, EncryptedBackupHelper.decryptToString(second, password));
    }

    @Test
    public void decryptWithWrongPasswordThrowsGeneralSecurityException() throws Exception {
        byte[] encrypted = EncryptedBackupHelper.encrypt("{\"secret\":42}", "correct-horse");

        try {
            EncryptedBackupHelper.decryptToString(encrypted, "wrong-battery");
            fail("Expected GeneralSecurityException for wrong password");
        } catch (GeneralSecurityException expected) {
            assertNotNull(expected.getMessage());
        }
    }

    @Test
    public void decryptTamperedCiphertextThrowsGeneralSecurityException() throws Exception {
        byte[] encrypted = EncryptedBackupHelper.encrypt("{\"secret\":42}", "pass1234");
        byte[] tampered = Arrays.copyOf(encrypted, encrypted.length);
        tampered[tampered.length - 1] ^= 0x5A;

        try {
            EncryptedBackupHelper.decryptToString(tampered, "pass1234");
            fail("Expected GeneralSecurityException for tampered GCM payload");
        } catch (GeneralSecurityException expected) {
            assertNotNull(expected.getMessage());
        }
    }

    @Test
    public void isEncryptedBackupRejectsPlainJsonAndShortData() {
        assertFalse(EncryptedBackupHelper.isEncryptedBackup((byte[]) null));
        assertFalse(EncryptedBackupHelper.isEncryptedBackup(new byte[0]));
        assertFalse(EncryptedBackupHelper.isEncryptedBackup("{\"plain\":true}".getBytes(StandardCharsets.UTF_8)));
        assertFalse(EncryptedBackupHelper.isEncryptedBackup("MYPLYR_ENC_V0".getBytes(StandardCharsets.US_ASCII)));
    }
}
