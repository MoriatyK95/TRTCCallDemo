package com.example.trtccalldemo

import android.util.Base64
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.util.zip.Deflater
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Generates a UserSig for AtomicXCore authentication.
 *
 * WARNING: This is for LOCAL TESTING ONLY.
 * In production, UserSig must be generated on your backend server
 * to prevent SDKSecretKey from leaking to the client.
 *
 * See Section 4 of the AtomicXCore VoIP Integration Guide for
 * the backend (Go / Node.js) implementation.
 */
object GenerateTestUserSig {

    private const val EXPIRY = 604800 // 7 days in seconds

    fun genTestUserSig(userId: String): String {
        val currTime = System.currentTimeMillis() / 1000
        val sdkAppId = Constants.SDK_APP_ID
        val secretKey = Constants.SDK_SECRET_KEY

        // 1. Build the HMAC content string
        val contentToSign = buildString {
            append("TLS.identifier:").append(userId).append('\n')
            append("TLS.sdkappid:").append(sdkAppId).append('\n')
            append("TLS.time:").append(currTime).append('\n')
            append("TLS.expire:").append(EXPIRY).append('\n')
        }

        // 2. HMAC-SHA256 signature
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secretKey.toByteArray(StandardCharsets.UTF_8), "HmacSHA256"))
        val signatureBytes = mac.doFinal(contentToSign.toByteArray(StandardCharsets.UTF_8))
        val base64Sig = Base64.encodeToString(signatureBytes, Base64.NO_WRAP)

        // 3. Assemble JSON payload
        val jsonObj = JSONObject().apply {
            put("TLS.ver", "2.0")
            put("TLS.identifier", userId)
            put("TLS.sdkappid", sdkAppId)
            put("TLS.expire", EXPIRY)
            put("TLS.time", currTime)
            put("TLS.sig", base64Sig)
        }

        // 4. Zlib-compress
        val jsonBytes = jsonObj.toString().toByteArray(StandardCharsets.UTF_8)
        val deflater = Deflater()
        deflater.setInput(jsonBytes)
        deflater.finish()
        val buffer = ByteArray(2048)
        val compressedLength = deflater.deflate(buffer)
        deflater.end()

        // 5. Base64 encode with URL-safe character substitution
        val base64 = Base64.encodeToString(
            buffer.copyOf(compressedLength),
            Base64.NO_WRAP
        )
        return base64
            .replace('+', '*')
            .replace('/', '-')
            .replace('=', '_')
    }
}
