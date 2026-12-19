package cn.resumei.support;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Reads and writes the existing encrypted file and column format. */
@Component
public final class DataCipher {
  private static final SecureRandom rng = new SecureRandom();
  private final SecretKeySpec key;

  public DataCipher(@Value("${data_key}") String secret) {
    key = new SecretKeySpec(HexFormat.of().parseHex(secret.trim()), "AES");
  }

  public byte[] encrypt(byte[] data) {
    return crypt(data, Cipher.ENCRYPT_MODE);
  }

  public byte[] decrypt(byte[] data) {
    return crypt(data, Cipher.DECRYPT_MODE);
  }

  private byte[] crypt(byte[] input, int mode) {
    try {
      Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
      byte[] iv = mode == Cipher.ENCRYPT_MODE ? rng.generateSeed(12) : Arrays.copyOf(input, 12);
      cipher.init(mode, key, new GCMParameterSpec(128, iv));
      if (mode == Cipher.DECRYPT_MODE) return cipher.doFinal(input, 12, input.length - 12);
      return java.nio.ByteBuffer.allocate(input.length + 28)
          .put(iv)
          .put(cipher.doFinal(input))
          .array();
    } catch (Exception e) {
      throw new IllegalStateException("无法处理加密数据");
    }
  }

  public String seal(String s) {
    return Base64.getEncoder().encodeToString(encrypt(s.getBytes(StandardCharsets.UTF_8)));
  }

  public String open(Object encrypted) {
    return new String(
        decrypt(Base64.getDecoder().decode(encrypted.toString())), StandardCharsets.UTF_8);
  }
}
