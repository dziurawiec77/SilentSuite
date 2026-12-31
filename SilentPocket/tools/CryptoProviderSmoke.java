import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;
import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Independent OpenJDK provider checks. The Android implementations are exercised by
 * CryptoTest and StorageInstrumentedTest.
 */
class CryptoProviderSmoke {
    public static void main(String[] args) throws Exception {
        byte[] nistCiphertext = HexFormat.of().parseHex(
            "cea7403d4d606b6e074ec5d3baf39d18d0d1c8a799996bf0265b98b5d48ab919"
        );
        var key = new SecretKeySpec(new byte[32], "AES");
        var parameters = new GCMParameterSpec(128, new byte[12]);
        var cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key, parameters);
        require(Arrays.equals(nistCiphertext, cipher.doFinal(new byte[16])), "AES-256-GCM known answer");

        cipher.init(Cipher.DECRYPT_MODE, key, parameters);
        require(Arrays.equals(new byte[16], cipher.doFinal(nistCiphertext)), "AES-256-GCM round trip");

        var corrupted = nistCiphertext.clone();
        corrupted[corrupted.length - 1] ^= 1;
        cipher.init(Cipher.DECRYPT_MODE, key, parameters);
        expectInvalidTag(cipher, corrupted, "GCM rejects a damaged tag");

        cipher.init(Cipher.DECRYPT_MODE, key, parameters);
        cipher.updateAAD("different record".getBytes(StandardCharsets.UTF_8));
        expectInvalidTag(cipher, nistCiphertext, "GCM rejects incorrect associated data");

        var salt = new byte[16];
        for (byte i = 0; i < salt.length; i++) salt[i] = i;
        var spec = new PBEKeySpec("valid passphrase".toCharArray(), salt, 600_000, 256);
        try {
            var raw = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
            require(HexFormat.of().formatHex(raw).equals(
                "8bb32009fd75f2e0b9a5850a896a2374ae74829f13c718918cd22e99848d765a"
            ), "PBKDF2-HMAC-SHA-256 known answer");
            Arrays.fill(raw, (byte) 0);
        } finally {
            spec.clearPassword();
        }
        checkVaultStreamVector();
    }

    private static void checkVaultStreamVector() throws Exception {
        final int block = 256 * 1024;
        var rawKey = new byte[32];
        for (byte i = 0; i < rawKey.length; i++) rawKey[i] = i;
        var key = new SecretKeySpec(rawKey, "AES");
        var aad = "SilentPocket/vault/stream/v1/00000000-0000-0000-0000-000000000001"
            .getBytes(StandardCharsets.UTF_8);
        var plaintext = new byte[block + 23];
        for (int i = 0; i < plaintext.length; i++) plaintext[i] = (byte) (i * 37 + 11);
        var sink = new ByteArrayOutputStream();
        try (var data = new DataOutputStream(sink)) {
            for (int index = 0; index < 3; index++) {
                int offset = Math.min(index * block, plaintext.length);
                int length = Math.min(block, plaintext.length - offset);
                data.writeInt(length);
                data.write(streamCipher(Cipher.ENCRYPT_MODE, key, aad, index, length).doFinal(plaintext, offset, length));
            }
        }
        var encoded = sink.toByteArray();
        var digest = MessageDigest.getInstance("SHA-256").digest(encoded);
        require(HexFormat.of().formatHex(digest).equals(
            "2dfcf702bbdb1fca30d758c87c09cdeff297c5207061d99e43c50db59f93817d"
        ), "Vault wire format matches independent AES-GCM vector");

        try (var data = new DataInputStream(new ByteArrayInputStream(encoded))) {
            var recovered = new ByteArrayOutputStream();
            for (int index = 0; index < 3; index++) {
                int length = data.readInt();
                var ciphertext = new byte[length + 16];
                data.readFully(ciphertext);
                recovered.write(streamCipher(Cipher.DECRYPT_MODE, key, aad, index, length).doFinal(ciphertext));
                if (index == 2) require(length == 0 && data.read() == -1, "Authenticated final record");
            }
            require(Arrays.equals(plaintext, recovered.toByteArray()), "Vault stream model round trip");
        }
        int finalOffset = encoded.length - 16;
        var finalTag = Arrays.copyOfRange(encoded, finalOffset, encoded.length);
        expectInvalidTag(streamCipher(Cipher.DECRYPT_MODE, key, aad, 1, 0), finalTag,
            "Final record rejects changed order");
    }

    private static Cipher streamCipher(int mode, SecretKeySpec key, byte[] aad, long index, int size) throws Exception {
        var iv = ByteBuffer.allocate(12).putInt(0x53504331).putLong(index).array();
        var cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(mode, key, new GCMParameterSpec(128, iv));
        cipher.updateAAD(aad);
        cipher.updateAAD(ByteBuffer.allocate(12).putLong(index).putInt(size).array());
        return cipher;
    }

    private static void expectInvalidTag(Cipher cipher, byte[] ciphertext, String name) throws Exception {
        try {
            cipher.doFinal(ciphertext);
        } catch (AEADBadTagException expected) {
            require(true, name);
            return;
        }
        throw new AssertionError(name);
    }

    private static void require(boolean passed, String message) {
        if (!passed) throw new AssertionError(message);
        System.out.println(message + ": PASS");
    }
}
