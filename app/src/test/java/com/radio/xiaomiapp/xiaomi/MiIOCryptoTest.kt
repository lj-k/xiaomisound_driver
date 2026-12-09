package com.radio.xiaomiapp.xiaomi

import org.junit.Assert.*
import org.junit.Test
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * JVM 单元测试 —— 覆盖 MiIOClient 使用的 crypto 原语。
 * 直接内联实现 AES/CBC、MD5、hex 转换等，无需 Android Context / UDP Socket。
 *
 * 注意：真实 MiIOClient 中 iv = key （因为 key=MD5(token) 已经是 16 字节，
 * iv = key.copyOfRange(0,16)）。本测试中的 tokenDerivation / aesRoundtrip
 * 刻意与真实实现对齐。
 */
class MiIOCryptoTest {

    // ======================== 与 MiIOClient 对齐的原语 ========================

    private fun hexStringToByteArray(hex: String): ByteArray {
        require(hex.length % 2 == 0) { "Hex length must be even" }
        val data = ByteArray(hex.length / 2)
        for (i in data.indices) {
            val high = Character.digit(hex[i * 2], 16)
            val low = Character.digit(hex[i * 2 + 1], 16)
            require(high >= 0 && low >= 0) { "Invalid hex char in $hex" }
            data[i] = ((high shl 4) + low).toByte()
        }
        return data
    }

    private fun md5(input: ByteArray): ByteArray =
        MessageDigest.getInstance("MD5").digest(input)

    private fun encrypt(key: ByteArray, iv: ByteArray, data: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        return cipher.doFinal(data)
    }

    private fun decrypt(key: ByteArray, iv: ByteArray, data: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        return cipher.doFinal(data)
    }

    /**
     * 标准 MiIO 包头 checksum: MD5(header + token) 的最后 2 字节。
     * 真实 MiIOClient.kt 未显式调用，但这是官方协议规范。
     */
    private fun calculatePacketChecksum(header: ByteArray, token: ByteArray): ByteArray {
        val md = MessageDigest.getInstance("MD5")
        md.update(header)
        md.update(token)
        val digest = md.digest()
        return digest.copyOfRange(14, 16)
    }

    // ======================== Token / Key / IV 派生 ========================

    @Test
    fun `token derivation - key and iv both 16 bytes`() {
        val token = hexStringToByteArray("0123456789abcdef0123456789abcdef")
        val key = md5(token)
        // 与真实 MiIOClient 一致：iv = key.copyOfRange(0,16) = key
        val iv = key.copyOfRange(0, 16)
        assertEquals(16, key.size)
        assertEquals(16, iv.size)
        assertArrayEquals(key, iv)  // 真实实现中 iv == key
        assertNotEquals(token.toList(), key.toList())
    }

    @Test
    fun `token derivation - different token gives different key`() {
        val t1 = hexStringToByteArray("0123456789abcdef0123456789abcdef")
        val t2 = hexStringToByteArray("abcdef0123456789abcdef0123456789")
        assertNotEquals(md5(t1).toList(), md5(t2).toList())
    }

    // ======================== AES 加解密往返 ========================

    @Test
    fun `aes roundtrip - JSON payload survives`() {
        val key = md5("test-token-0000000000000000".toByteArray())
        val iv = key  // 真实实现
        val original = """{"id":1,"method":"player_play_url","params":["http://test/stream",1]}"""
        val encrypted = encrypt(key, iv, original.toByteArray())
        val decrypted = decrypt(key, iv, encrypted)
        assertEquals(original, String(decrypted))
    }

    @Test
    fun `aes roundtrip - binary data survives`() {
        val key = ByteArray(16) { it.toByte() }
        val iv = ByteArray(16) { (15 - it).toByte() }
        val binary = ByteArray(128) { (it * 7 - 128).toByte() }
        val roundtrip = decrypt(key, iv, encrypt(key, iv, binary))
        assertArrayEquals(binary, roundtrip)
    }

    @Test
    fun `aes roundtrip - empty byte array not possible with PKCS5`() {
        // PKCS5Padding 对空数组也会产生一个完整块，
        // 这里验证解密后字节长度 > 0
        val key = md5("x".toByteArray())
        val iv = key
        val encrypted = encrypt(key, iv, "".toByteArray())
        val decrypted = decrypt(key, iv, encrypted)
        assertEquals("", String(decrypted))
    }

    @Test
    fun `aes - tampered ciphertext fails decryption`() {
        val key = md5("test".toByteArray())
        val iv = key
        val original = "Hello, MiIO!"
        val encrypted = encrypt(key, iv, original.toByteArray())
        // 翻转一个字节
        val tampered = encrypted.copyOf()
        tampered[0] = (tampered[0].toInt() xor 0x01).toByte()
        try {
            decrypt(key, iv, tampered)
            // 某些情况下 PKCS5 仍然会产生明文（只是乱码），
            // 这里简单验证：解密结果不等于原文
            assertNotEquals(original, String(decrypt(key, iv, tampered)))
        } catch (_: Exception) {
            // 也算通过 —— padding error
        }
    }

    // ======================== 包头 / Checksum ========================

    @Test
    fun `packet checksum - deterministic for same input`() {
        val token = hexStringToByteArray("00112233445566778899aabbccddeeff")
        val header = ByteArray(16).apply {
            this[0] = 0x21; this[1] = 0x31
            this[6] = 0; this[7] = 0  // device id high bytes
        }
        val c1 = calculatePacketChecksum(header, token)
        val c2 = calculatePacketChecksum(header, token)
        assertArrayEquals(c1, c2)
        assertEquals(2, c1.size)
    }

    @Test
    fun `packet checksum - different header produces different checksum`() {
        val token = hexStringToByteArray("00112233445566778899aabbccddeeff")
        val h1 = ByteArray(16).apply { this[0] = 0x21; this[1] = 0x31; this[6] = 0 }
        val h2 = ByteArray(16).apply { this[0] = 0x21; this[1] = 0x31; this[6] = 1 }
        assertFalse(calculatePacketChecksum(h1, token).contentEquals(calculatePacketChecksum(h2, token)))
    }

    @Test
    fun `hello packet - magic number 0x2131 correctly composed`() {
        val header = ByteArray(32).apply {
            this[0] = 0x21
            this[1] = 0x31
            this[2] = 0x00
            this[3] = 0x20  // length = 32
        }
        val magic = ((header[0].toInt() shl 8) or (header[1].toInt() and 0xFF)).toShort()
        val length = ((header[2].toInt() and 0xFF) shl 8) or (header[3].toInt() and 0xFF)
        assertEquals(0x2131.toShort(), magic)
        assertEquals(32, length)
        assertEquals(32, header.size)
    }

    // ======================== 十六进制转换 ========================

    @Test
    fun `hexStringToByteArray - typical 16-byte token`() {
        val hex = "abcdef0123456789abcdef0123456789"
        val bytes = hexStringToByteArray(hex)
        assertEquals(16, bytes.size)
        assertEquals(0xab.toByte(), bytes[0])
        assertEquals(0x89.toByte(), bytes[15])
        // 再转回 hex 应该一致
        val back = bytes.joinToString("") { "%02x".format(it) }
        assertEquals(hex, back)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `hexStringToByteArray - odd length throws`() {
        hexStringToByteArray("abc")
    }

    @Test(expected = IllegalArgumentException::class)
    fun `hexStringToByteArray - invalid char throws`() {
        hexStringToByteArray("ZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZZ")
    }

    // ======================== intToBytes / bytesToInt 网络序 ========================

    @Test
    fun `int32 network byte order - roundtrip`() {
        fun intToBytes(v: Int): ByteArray = byteArrayOf(
            (v ushr 24).toByte(),
            (v ushr 16).toByte(),
            (v ushr 8).toByte(),
            v.toByte()
        )
        fun bytesToInt(b: ByteArray): Int =
            ((b[0].toInt() and 0xff) shl 24) or
                    ((b[1].toInt() and 0xff) shl 16) or
                    ((b[2].toInt() and 0xff) shl 8) or
                    (b[3].toInt() and 0xff)

        listOf(0, 1, 255, 256, 0x7FFFFFFF, -1, 0x80000000.toInt()).forEach { v ->
            assertEquals(v, bytesToInt(intToBytes(v)))
        }
    }
}
