package com.example.trtccalldemo

/**
 * TRTC Console credentials.
 *
 * How to get these:
 *   1. Go to console.trtc.io
 *   2. Create an Application under the "Call" product
 *   3. Open Application Info → copy SDKAppID and SDKSecretKey
 *
 * WARNING: Embedding SDKSecretKey in the client is for LOCAL TESTING ONLY.
 * In production, generate UserSig on your backend server.
 */
object Constants {
    const val SDK_APP_ID: Int = 0              // Replace: e.g. 1400000001
    const val SDK_SECRET_KEY: String = ""       // Replace: e.g. "070689a18f..."
}
