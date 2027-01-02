package com.reelix.app.data.pan115

import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.security.SecureRandom
import java.util.Base64

/**
 * Pure JDK port of SheltonZhu/115driver `pkg/crypto/m115` (RSA + XOR).
 * No third-party crypto dependencies required.
 */
object M115Crypto {
    private val N = BigInteger(
        "8686980c0f5a24c4b9d43020cd2c22703ff3f450756529058b1cf88f09b86021" +
            "36477198a6e2683149659bd122c33592fdb5ad47944ad1ea4d36c6b172aad633" +
            "8c3bb6ac6227502d010993ac967d1aef00f0c8e038de2e4d3bc2ec368af2e9f1" +
            "0a6f1eda4f7262f136420c07c331b871bf139f74f3010e3c4fe57df3afb71683",
        16,
    )
    private val E = BigInteger("10001", 16)
    private val KEY_LENGTH = N.bitLength() / 8

    private val XOR_KEY_SEED = intArrayOf(
        0xf0, 0xe5, 0x69, 0xae, 0xbf, 0xdc, 0xbf, 0x8a,
        0x1a, 0x45, 0xe8, 0xbe, 0x7d, 0xa6, 0x73, 0xb8,
        0xde, 0x8f, 0xe7, 0xc4, 0x45, 0xda, 0x86, 0xc4,
        0x9b, 0x64, 0x8b, 0x14, 0x6a, 0xb4, 0xf1, 0xaa,
        0x38, 0x01, 0x35, 0x9e, 0x26, 0x69, 0x2c, 0x86,
        0x00, 0x6b, 0x4f, 0xa5, 0x36, 0x34, 0x62, 0xa6,
        0x2a, 0x96, 0x68, 0x18, 0xf2, 0x4a, 0xfd, 0xbd,
        0x6b, 0x97, 0x8f, 0x4d, 0x8f, 0x89, 0x13, 0xb7,
        0x6c, 0x8e, 0x93, 0xed, 0x0e, 0x0d, 0x48, 0x3e,
        0xd7, 0x2f, 0x88, 0xd8, 0xfe, 0xfe, 0x7e, 0x86,
        0x50, 0x95, 0x4f, 0xd1, 0xeb, 0x83, 0x26, 0x34,
        0xdb, 0x66, 0x7b, 0x9c, 0x7e, 0x9d, 0x7a, 0x81,
        0x32, 0xea, 0xb6, 0x33, 0xde, 0x3a, 0xa9, 0x59,
        0x34, 0x66, 0x3b, 0xaa, 0xba, 0x81, 0x60, 0x48,
        0xb9, 0xd5, 0x81, 0x9c, 0xf8, 0x6c, 0x84, 0x77,
        0xff, 0x54, 0x78, 0x26, 0x5f, 0xbe, 0xe8, 0x1e,
        0x36, 0x9f, 0x34, 0x80, 0x5c, 0x45, 0x2c, 0x9b,
        0x76, 0xd5, 0x1b, 0x8f, 0xcc, 0xc3, 0xb8, 0xf5,
    ).map { it.toByte() }.toByteArray()

    private val XOR_CLIENT_KEY = intArrayOf(
        0x78, 0x06, 0xad, 0x4c, 0x33, 0x86, 0x5d, 0x18,
        0x4c, 0x01, 0x3f, 0x46,
    ).map { it.toByte() }.toByteArray()

    private val random = SecureRandom()

    fun generateKey(): ByteArray = ByteArray(16).also { random.nextBytes(it) }

    fun encode(input: ByteArray, key: ByteArray): String {
        require(key.size == 16) { "m115 key must be 16 bytes" }
        val buf = ByteArray(16 + input.size)
        System.arraycopy(key, 0, buf, 0, 16)
        System.arraycopy(input, 0, buf, 16, input.size)

        val payload = buf.copyOfRange(16, buf.size)
        xorTransform(payload, xorDeriveKey(key, 4))
        reverseInPlace(payload)
        xorTransform(payload, XOR_CLIENT_KEY)
        System.arraycopy(payload, 0, buf, 16, payload.size)

        val encrypted = rsaEncrypt(buf)
        return encodeBase64(encrypted)
    }

    fun decode(input: String, key: ByteArray): ByteArray {
        require(key.size == 16) { "m115 key must be 16 bytes" }
        val encrypted = decodeBase64(input)
        val data = rsaDecrypt(encrypted)
        require(data.size >= 16) { "m115 decoded payload too short" }

        val serverKey = data.copyOfRange(0, 16)
        val output = data.copyOfRange(16, data.size)
        xorTransform(output, xorDeriveKey(serverKey, 12))
        reverseInPlace(output)
        xorTransform(output, xorDeriveKey(key, 4))
        return output
    }

    internal fun xorDeriveKey(seed: ByteArray, size: Int): ByteArray {
        val out = ByteArray(size)
        for (i in 0 until size) {
            val sum = ((seed[i].toInt() and 0xff) + (XOR_KEY_SEED[size * i].toInt() and 0xff)) and 0xff
            out[i] = (sum xor (XOR_KEY_SEED[size * (size - i - 1)].toInt() and 0xff)).toByte()
        }
        return out
    }

    internal fun xorTransform(data: ByteArray, key: ByteArray) {
        val mod = data.size % 4
        if (mod > 0) {
            for (i in 0 until mod) {
                data[i] = (data[i].toInt() xor key[i % key.size].toInt()).toByte()
            }
        }
        for (i in mod until data.size) {
            data[i] = (data[i].toInt() xor key[(i - mod) % key.size].toInt()).toByte()
        }
    }

    private fun reverseInPlace(data: ByteArray) {
        var i = 0
        var j = data.size - 1
        while (i < j) {
            val tmp = data[i]
            data[i] = data[j]
            data[j] = tmp
            i++
            j--
        }
    }

    private fun rsaEncrypt(input: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        var offset = 0
        val maxSlice = KEY_LENGTH - 11
        while (offset < input.size) {
            val sliceLen = minOf(maxSlice, input.size - offset)
            val slice = input.copyOfRange(offset, offset + sliceLen)
            out.write(rsaEncryptSlice(slice))
            offset += sliceLen
        }
        return out.toByteArray()
    }

    private fun rsaEncryptSlice(input: ByteArray): ByteArray {
        val padSize = KEY_LENGTH - input.size - 3
        val padData = ByteArray(padSize).also { random.nextBytes(it) }
        val buf = ByteArray(KEY_LENGTH)
        buf[0] = 0
        buf[1] = 2
        for (i in 0 until padSize) {
            buf[2 + i] = (((padData[i].toInt() and 0xff) % 0xff) + 0x01).toByte()
        }
        buf[padSize + 2] = 0
        System.arraycopy(input, 0, buf, padSize + 3, input.size)

        val msg = BigInteger(1, buf)
        val raw = msg.modPow(E, N).toByteArray()
        return toFixedLength(raw, KEY_LENGTH)
    }

    private fun rsaDecrypt(input: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        var offset = 0
        while (offset < input.size) {
            val sliceLen = minOf(KEY_LENGTH, input.size - offset)
            val slice = input.copyOfRange(offset, offset + sliceLen)
            out.write(rsaDecryptSlice(slice))
            offset += sliceLen
        }
        return out.toByteArray()
    }

    private fun rsaDecryptSlice(input: ByteArray): ByteArray {
        val msg = BigInteger(1, input)
        val raw = msg.modPow(E, N).toByteArray()
        val data = if (raw.size > 1 && raw[0] == 0.toByte()) raw.copyOfRange(1, raw.size) else raw
        for (i in 1 until data.size) {
            if (data[i] == 0.toByte()) {
                return data.copyOfRange(i + 1, data.size)
            }
        }
        return ByteArray(0)
    }

    private fun toFixedLength(src: ByteArray, length: Int): ByteArray {
        if (src.size == length) return src
        if (src.size > length) return src.copyOfRange(src.size - length, src.size)
        val out = ByteArray(length)
        System.arraycopy(src, 0, out, length - src.size, src.size)
        return out
    }

    private fun encodeBase64(bytes: ByteArray): String =
        runCatching { android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP) }
            .getOrNull()?.takeIf { it.isNotEmpty() }
            ?: Base64.getEncoder().encodeToString(bytes)

    private fun decodeBase64(text: String): ByteArray =
        runCatching { android.util.Base64.decode(text, android.util.Base64.DEFAULT) }
            .getOrNull()?.takeIf { it.isNotEmpty() }
            ?: Base64.getDecoder().decode(text.trim())
}
