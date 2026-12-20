package com.myplyr.mobile;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.security.spec.InvalidKeySpecException;
import java.util.Arrays;

import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;
import com.myplyr.mobile.i18n.T;

/**
 * أداة تشفير وفك تشفير النسخ الاحتياطية بكلمة مرور:
 * PBKDF2WithHmacSHA256 (100,000 دورة) + AES-256-GCM (AES/GCM/NoPadding)
 * مع ترويسة سحرية {@code MYPLYR_ENC_V1} وملح وIV عشوائيين لكل عملية تصدير.
 */
public final class EncryptedBackupHelper {

    public static final String MAGIC_HEADER = "MYPLYR_ENC_V1";
    private static final byte[] MAGIC_BYTES = MAGIC_HEADER.getBytes(StandardCharsets.US_ASCII);

    private static final int SALT_LEN = 16;
    private static final int IV_LEN = 12;
    private static final int GCM_TAG_BITS = 128;
    private static final int GCM_TAG_BYTES = GCM_TAG_BITS / 8;
    private static final int KEY_BITS = 256;
    private static final int KEY_BYTES = KEY_BITS / 8;
    private static final int PBKDF2_ITERATIONS = 100_000;

    private static final int HEADER_LEN = MAGIC_BYTES.length + SALT_LEN + IV_LEN;

    private EncryptedBackupHelper() {
    }

    /** يتحقق من وجود الترويسة السحرية {@code MYPLYR_ENC_V1} في بداية البيانات. */
    public static boolean isEncryptedBackup(byte[] data) {
        if (data == null || data.length < MAGIC_BYTES.length) return false;
        for (int i = 0; i < MAGIC_BYTES.length; i++) {
            if (data[i] != MAGIC_BYTES[i]) return false;
        }
        return true;
    }

    /** يتحقق من وجود الترويسة السحرية في بداية الملف. */
    public static boolean isEncryptedBackup(File file) {
        if (file == null || !file.isFile() || file.length() < MAGIC_BYTES.length) return false;
        byte[] head = new byte[MAGIC_BYTES.length];
        try (FileInputStream fis = new FileInputStream(file)) {
            int read = 0;
            while (read < head.length) {
                int n = fis.read(head, read, head.length - read);
                if (n < 0) break;
                read += n;
            }
            return read == head.length && isEncryptedBackup(head);
        } catch (IOException e) {
            return false;
        }
    }

    /** يشفّر نص JSON (UTF-8) بكلمة مرور ويُرجع البايتات بصيغة {@code MYPLYR_ENC_V1}. */
    public static byte[] encrypt(String plaintextUtf8, String password) throws GeneralSecurityException {
        if (plaintextUtf8 == null) throw new IllegalArgumentException("plaintext is null");
        if (password == null || password.isEmpty()) throw new IllegalArgumentException("password is empty");
        char[] pwChars = password.toCharArray();
        try {
            return encrypt(plaintextUtf8.getBytes(StandardCharsets.UTF_8), pwChars);
        } finally {
            Arrays.fill(pwChars, '\0');
        }
    }

    /** يشفّر مصفوفة بايتات بكلمة مرور باستخدام PBKDF2WithHmacSHA256 وAES-256-GCM. */
    public static byte[] encrypt(byte[] plaintext, char[] password) throws GeneralSecurityException {
        if (plaintext == null) throw new IllegalArgumentException("plaintext is null");
        if (password == null || password.length == 0) throw new IllegalArgumentException("password is empty");

        SecureRandom rng = new SecureRandom();
        byte[] salt = new byte[SALT_LEN];
        byte[] iv = new byte[IV_LEN];
        rng.nextBytes(salt);
        rng.nextBytes(iv);

        byte[] keyBytes = deriveKey(password, salt);
        try {
            SecretKeySpec keySpec = new SecretKeySpec(keyBytes, "AES");
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, keySpec, new GCMParameterSpec(GCM_TAG_BITS, iv));
            cipher.updateAAD(MAGIC_BYTES);
            byte[] cipherBytes = cipher.doFinal(plaintext);

            byte[] out = new byte[HEADER_LEN + cipherBytes.length];
            int pos = 0;
            System.arraycopy(MAGIC_BYTES, 0, out, pos, MAGIC_BYTES.length);
            pos += MAGIC_BYTES.length;
            System.arraycopy(salt, 0, out, pos, SALT_LEN);
            pos += SALT_LEN;
            System.arraycopy(iv, 0, out, pos, IV_LEN);
            pos += IV_LEN;
            System.arraycopy(cipherBytes, 0, out, pos, cipherBytes.length);
            return out;
        } finally {
            Arrays.fill(keyBytes, (byte) 0);
        }
    }

    /** يفكّ تشفير بيانات {@code MYPLYR_ENC_V1} ويُرجع نص UTF-8. */
    public static String decryptToString(byte[] encryptedData, String password) throws GeneralSecurityException {
        if (password == null || password.isEmpty()) throw new IllegalArgumentException("password is empty");
        char[] pwChars = password.toCharArray();
        try {
            byte[] plain = decrypt(encryptedData, pwChars);
            return new String(plain, StandardCharsets.UTF_8);
        } finally {
            Arrays.fill(pwChars, '\0');
        }
    }

    /** يفكّ تشفير بيانات {@code MYPLYR_ENC_V1} بكلمة المرور. */
    public static byte[] decrypt(byte[] encryptedData, char[] password) throws GeneralSecurityException {
        if (!isEncryptedBackup(encryptedData)) {
            throw new GeneralSecurityException(T.tr("الملف ليس نسخة احتياطية مشفّرة صالحة (MYPLYR_ENC_V1)", "The file isn't a valid encrypted backup (MYPLYR_ENC_V1)"));
        }
        if (encryptedData.length < HEADER_LEN + GCM_TAG_BYTES) {
            throw new GeneralSecurityException(T.tr("بيانات النسخة المشفّرة ناقصة أو تالفة", "Encrypted backup data is incomplete or corrupted"));
        }
        if (password == null || password.length == 0) {
            throw new GeneralSecurityException(T.tr("يرجى إدخال كلمة المرور", "Please enter the password"));
        }

        int pos = MAGIC_BYTES.length;
        byte[] salt = Arrays.copyOfRange(encryptedData, pos, pos + SALT_LEN);
        pos += SALT_LEN;
        byte[] iv = Arrays.copyOfRange(encryptedData, pos, pos + IV_LEN);
        pos += IV_LEN;
        byte[] cipherBytes = Arrays.copyOfRange(encryptedData, pos, encryptedData.length);

        byte[] keyBytes = deriveKey(password, salt);
        try {
            SecretKeySpec keySpec = new SecretKeySpec(keyBytes, "AES");
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, keySpec, new GCMParameterSpec(GCM_TAG_BITS, iv));
            cipher.updateAAD(MAGIC_BYTES);
            return cipher.doFinal(cipherBytes);
        } catch (AEADBadTagException e) {
            throw new GeneralSecurityException(T.tr("كلمة المرور غير صحيحة أو تم التعديل على الملف", "Wrong password or the file has been modified"), e);
        } finally {
            Arrays.fill(keyBytes, (byte) 0);
        }
    }

    /** يكتب بيانات مشفرة إلى ملف ذرياً. */
    public static void writeEncryptedFile(byte[] plaintext, String password, File out)
            throws IOException, GeneralSecurityException {
        if (out == null) throw new IOException("Target file is null");
        if (password == null || password.isEmpty()) throw new IllegalArgumentException("password is empty");
        char[] pwChars = password.toCharArray();
        byte[] encrypted;
        try {
            encrypted = encrypt(plaintext, pwChars);
        } finally {
            Arrays.fill(pwChars, '\0');
        }
        File parent = out.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            throw new IOException(T.tr("تعذّر إنشاء المجلد: ", "Couldn't create the folder: ") + parent.getAbsolutePath());
        }
        File tmp = new File(parent != null ? parent : new File("."), out.getName() + ".tmp");
        boolean replaced = false;
        try (FileOutputStream fos = new FileOutputStream(tmp, false)) {
            fos.write(encrypted);
            fos.flush();
            try {
                fos.getFD().sync();
            } catch (IOException ignored) {
            }
        }
        try {
            if (tmp.renameTo(out)) {
                replaced = true;
            } else if (out.exists() && out.delete() && tmp.renameTo(out)) {
                replaced = true;
            }
            if (!replaced) {
                throw new IOException(T.tr("تعذّر استبدال الملف المؤقت ذرياً: ", "Couldn't atomically replace the temporary file: ") + out.getAbsolutePath());
            }
        } finally {
            if (!replaced && tmp.exists()) {
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();
            }
        }
    }

    private static byte[] deriveKey(char[] password, byte[] salt) throws GeneralSecurityException {
        try {
            SecretKeyFactory factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
            PBEKeySpec spec = new PBEKeySpec(password, salt, PBKDF2_ITERATIONS, KEY_BITS);
            try {
                return factory.generateSecret(spec).getEncoded();
            } finally {
                spec.clearPassword();
            }
        } catch (NoSuchAlgorithmException | InvalidKeySpecException fallbackNeeded) {
            // API 24-25 لا يوفّر PBKDF2WithHmacSHA256 في SecretKeyFactory؛
            // ننفّذ RFC 2898 PBKDF2-HMAC-SHA256 عبر HmacSHA256 لإنتاج نفس المفتاح تماماً.
            return pbkdf2HmacSha256Fallback(password, salt, PBKDF2_ITERATIONS, KEY_BYTES);
        }
    }

    private static byte[] pbkdf2HmacSha256Fallback(char[] password, byte[] salt, int iterations, int dkLen)
            throws GeneralSecurityException {
        ByteBuffer bb = StandardCharsets.UTF_8.encode(CharBuffer.wrap(password));
        byte[] pwBytes = new byte[bb.remaining()];
        bb.get(pwBytes);
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(pwBytes, "HmacSHA256"));
            int hLen = mac.getMacLength();
            int blocks = (dkLen + hLen - 1) / hLen;
            byte[] dk = new byte[dkLen];
            byte[] blockIndex = new byte[4];
            byte[] u = new byte[hLen];
            byte[] t = new byte[hLen];

            for (int i = 1; i <= blocks; i++) {
                blockIndex[0] = (byte) (i >>> 24);
                blockIndex[1] = (byte) (i >>> 16);
                blockIndex[2] = (byte) (i >>> 8);
                blockIndex[3] = (byte) i;

                mac.reset();
                mac.update(salt);
                mac.update(blockIndex);
                byte[] initial = mac.doFinal();
                System.arraycopy(initial, 0, u, 0, hLen);
                System.arraycopy(initial, 0, t, 0, hLen);

                for (int c = 1; c < iterations; c++) {
                    mac.reset();
                    byte[] next = mac.doFinal(u);
                    System.arraycopy(next, 0, u, 0, hLen);
                    for (int j = 0; j < hLen; j++) {
                        t[j] ^= u[j];
                    }
                }

                int destPos = (i - 1) * hLen;
                int copyLen = Math.min(hLen, dkLen - destPos);
                System.arraycopy(t, 0, dk, destPos, copyLen);
            }
            return dk;
        } finally {
            Arrays.fill(pwBytes, (byte) 0);
        }
    }
}
