package com.example.trtccalldemo

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.trtccalldemo.ui.theme.TRTCCallDemoTheme
import io.trtc.tuikit.atomicxcore.api.CompletionHandler
import io.trtc.tuikit.atomicxcore.api.login.LoginStore
import io.trtc.tuikit.atomicxcore.api.call.CallEndReason
import io.trtc.tuikit.atomicxcore.api.call.CallParams
import io.trtc.tuikit.atomicxcore.api.call.CallListener
import io.trtc.tuikit.atomicxcore.api.call.CallMediaType
import io.trtc.tuikit.atomicxcore.api.call.CallStore
import io.trtc.tuikit.atomicxcore.api.device.AudioRoute
import io.trtc.tuikit.atomicxcore.api.device.DeviceStore
import com.tencent.cloud.tuikit.engine.call.TUICallEngine
import com.tencent.cloud.tuikit.engine.common.TUICommonDefine
import kotlinx.coroutines.delay

private const val TAG = "TRTCCallDemo"

// ═════════════════════════════════════════════════════════════════
//  App screens
// ═════════════════════════════════════════════════════════════════

enum class AppScreen { LOGIN, HOME, OUTGOING, INCOMING, IN_CALL }

// ═════════════════════════════════════════════════════════════════
//  Main Activity
// ═════════════════════════════════════════════════════════════════

class MainActivity : ComponentActivity() {

    // ── observable state ────────────────────────────────────────
    private var appScreen by mutableStateOf(AppScreen.LOGIN)
    private var currentUserId by mutableStateOf("")
    private var remoteUserId by mutableStateOf("")
    private var isMuted by mutableStateOf(false)
    private var isSpeakerOn by mutableStateOf(false)
    private var statusMessage by mutableStateOf("")
    private var isLoading by mutableStateOf(false)

    private var callListener: CallListener? = null
    private var pendingMicPermission = false

    // ── lifecycle ──────────────────────────────────────────────
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            // Request mic permission immediately after login so incoming calls work
            val micPermissionLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestPermission()
            ) { granted ->
                Log.i(TAG, "Microphone permission granted=$granted")
            }

            LaunchedEffect(appScreen) {
                if (appScreen == AppScreen.HOME && pendingMicPermission) {
                    pendingMicPermission = false
                    val hasMic = ContextCompat.checkSelfPermission(
                        this@MainActivity, Manifest.permission.RECORD_AUDIO
                    ) == PackageManager.PERMISSION_GRANTED
                    if (!hasMic) {
                        micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    }
                }
            }

            TRTCCallDemoTheme {
                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    Box(modifier = Modifier.padding(innerPadding)) {
                        when (appScreen) {
                            AppScreen.LOGIN    -> LoginScreen()
                            AppScreen.HOME     -> HomeScreen()
                            AppScreen.OUTGOING -> OutgoingCallScreen()
                            AppScreen.INCOMING -> IncomingCallScreen()
                            AppScreen.IN_CALL  -> InCallScreen()
                        }
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        callListener?.let { CallStore.shared.removeListener(it) }
    }

    // ═════════════════════════════════════════════════════════════
    //  Login / Logout
    // ═════════════════════════════════════════════════════════════

    private fun doLogin(userId: String) {
        if (userId.isBlank()) {
            statusMessage = "Please enter a User ID"
            return
        }
        if (Constants.SDK_APP_ID == 0 || Constants.SDK_SECRET_KEY.isEmpty()) {
            statusMessage = "Set SDK_APP_ID and SDK_SECRET_KEY in Constants.kt first"
            return
        }

        isLoading = true
        statusMessage = "Logging in..."
        currentUserId = userId
        val userSig = GenerateTestUserSig.genTestUserSig(userId)

        LoginStore.shared.login(
            this,
            Constants.SDK_APP_ID,
            userId,
            userSig,
            object : CompletionHandler {
                override fun onSuccess() {
                    Log.i(TAG, "Login success for $userId")
                    // Initialize TUICallEngine FIRST, then setup listener
                    TUICallEngine.createInstance(this@MainActivity).init(
                        Constants.SDK_APP_ID, userId, userSig,
                        object : TUICommonDefine.Callback {
                            override fun onSuccess() {
                                Log.i(TAG, "TUICallEngine init success")
                                runOnUiThread {
                                    isLoading = false
                                    statusMessage = ""
                                    pendingMicPermission = true
                                    setupCallListener()
                                    appScreen = AppScreen.HOME
                                }
                            }
                            override fun onError(code: Int, message: String?) {
                                Log.e(TAG, "TUICallEngine init failed: $code — $message")
                                runOnUiThread {
                                    isLoading = false
                                    statusMessage = "Engine init failed ($code)"
                                }
                            }
                        }
                    )
                }

                override fun onFailure(code: Int, desc: String) {
                    Log.e(TAG, "Login failed: code=$code, desc=$desc")
                    runOnUiThread {
                        isLoading = false
                        statusMessage = "Login failed ($code): $desc"
                    }
                }
            }
        )
    }

    private fun doLogout() {
        callListener?.let { CallStore.shared.removeListener(it) }
        callListener = null
        LoginStore.shared.logout(object : CompletionHandler {
            override fun onSuccess() {
                DeviceStore.shared().reset()
            }
            override fun onFailure(code: Int, desc: String) {
                Log.e(TAG, "Logout failed: $code — $desc")
            }
        })
        appScreen = AppScreen.LOGIN
        currentUserId = ""
        statusMessage = ""
    }

    // ═════════════════════════════════════════════════════════════
    //  Call Listener — subscribe once after login
    // ═════════════════════════════════════════════════════════════

    private fun setupCallListener() {
        callListener = object : CallListener() {
            override fun onCallReceived(
                callId: String,
                mediaType: CallMediaType,
                userData: String
            ) {
                super.onCallReceived(callId, mediaType, userData)
                Log.i(TAG, "Incoming call: callId=$callId, userData=$userData")
                runOnUiThread {
                    remoteUserId = userData.ifEmpty { "Caller" }
                    appScreen = AppScreen.INCOMING
                }
            }

            override fun onCallStarted(callId: String, mediaType: CallMediaType) {
                Log.i(TAG, "Call connected: $callId (current screen=$appScreen)")
                runOnUiThread {
                    isMuted = false
                    isSpeakerOn = false
                    // Only transition to IN_CALL from INCOMING (callee accepted).
                    // For OUTGOING (caller), onCallStarted fires immediately —
                    // stay on OUTGOING until callee accepts or call ends.
                    if (appScreen == AppScreen.INCOMING) {
                        appScreen = AppScreen.IN_CALL
                    }
                }
            }

            override fun onCallEnded(
                callId: String,
                mediaType: CallMediaType,
                reason: CallEndReason,
                userId: String
            ) {
                Log.i(TAG, "Call ended: reason=$reason")
                runOnUiThread {
                    DeviceStore.shared().reset()
                    appScreen = AppScreen.HOME
                    Toast.makeText(this@MainActivity, "Call ended", Toast.LENGTH_SHORT).show()
                }
            }
        }
        callListener?.let { CallStore.shared.addListener(it) }
    }

    // ═════════════════════════════════════════════════════════════
    //  Call Actions
    // ═════════════════════════════════════════════════════════════

    private fun makeCall(calleeId: String) {
        if (calleeId.isBlank()) {
            Toast.makeText(this, "Enter a Callee User ID", Toast.LENGTH_SHORT).show()
            return
        }
        remoteUserId = calleeId
        appScreen = AppScreen.OUTGOING

        val params = CallParams().apply {
            timeout = 30
            userData = currentUserId   // so callee knows who is calling
        }

        CallStore.shared.calls(
            listOf(calleeId),
            CallMediaType.Audio,
            params,
            object : CompletionHandler {
                override fun onSuccess() {
                    Log.i(TAG, "Call initiated to $calleeId")
                }

                override fun onFailure(code: Int, desc: String) {
                    Log.e(TAG, "Call failed: $code — $desc")
                    runOnUiThread {
                        appScreen = AppScreen.HOME
                        Toast.makeText(this@MainActivity, "Call failed: $desc", Toast.LENGTH_SHORT)
                            .show()
                    }
                }
            }
        )
    }

    private fun acceptCall() {
        CallStore.shared.accept(object : CompletionHandler {
            override fun onSuccess() {
                Log.i(TAG, "Call accepted")
                runOnUiThread {
                    isMuted = false
                    isSpeakerOn = false
                    appScreen = AppScreen.IN_CALL
                }
            }
            override fun onFailure(code: Int, desc: String) {
                Log.e(TAG, "Accept failed: $code $desc")
                runOnUiThread {
                    appScreen = AppScreen.HOME
                    Toast.makeText(this@MainActivity, "Accept failed", Toast.LENGTH_SHORT).show()
                }
            }
        })
    }

    private fun rejectCall() {
        CallStore.shared.reject(object : CompletionHandler {
            override fun onSuccess() {
                Log.i(TAG, "Call rejected")
                runOnUiThread { appScreen = AppScreen.HOME }
            }
            override fun onFailure(code: Int, desc: String) {
                Log.e(TAG, "Reject failed: $code $desc")
                runOnUiThread { appScreen = AppScreen.HOME }
            }
        })
    }

    private fun hangupCall() {
        CallStore.shared.hangup(object : CompletionHandler {
            override fun onSuccess() {
                Log.i(TAG, "Call hung up")
                runOnUiThread {
                    DeviceStore.shared().reset()
                    appScreen = AppScreen.HOME
                }
            }
            override fun onFailure(code: Int, desc: String) {
                Log.e(TAG, "Hangup failed: $code $desc")
                runOnUiThread {
                    DeviceStore.shared().reset()
                    appScreen = AppScreen.HOME
                }
            }
        })
    }

    private fun toggleMute() {
        isMuted = !isMuted
        if (isMuted) {
            DeviceStore.shared().closeLocalMicrophone()
        } else {
            DeviceStore.shared().openLocalMicrophone(null)
        }
    }

    private fun toggleSpeaker() {
        isSpeakerOn = !isSpeakerOn
        if (isSpeakerOn) {
            DeviceStore.shared().setAudioRoute(AudioRoute.SPEAKERPHONE)
        } else {
            DeviceStore.shared().setAudioRoute(AudioRoute.EARPIECE)
        }
    }

    // ═════════════════════════════════════════════════════════════
    //  Screen — Login
    // ═════════════════════════════════════════════════════════════

    @Composable
    private fun LoginScreen() {
        var userId by remember { mutableStateOf("") }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text("TRTC Call Demo", fontSize = 28.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            Text(
                "AtomicXCore VoIP",
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(Modifier.height(48.dp))

            OutlinedTextField(
                value = userId,
                onValueChange = { userId = it },
                label = { Text("Your User ID") },
                placeholder = { Text("e.g. user_alice") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(Modifier.height(16.dp))

            Button(
                onClick = { doLogin(userId) },
                enabled = !isLoading,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
            ) {
                if (isLoading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(24.dp),
                        color = MaterialTheme.colorScheme.onPrimary,
                        strokeWidth = 2.dp
                    )
                } else {
                    Text("Login", fontSize = 16.sp)
                }
            }

            if (statusMessage.isNotEmpty()) {
                Spacer(Modifier.height(16.dp))
                Text(
                    text = statusMessage,
                    color = if ("failed" in statusMessage.lowercase())
                        MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 14.sp,
                    textAlign = TextAlign.Center
                )
            }
        }
    }

    // ═════════════════════════════════════════════════════════════
    //  Screen — Home (Dial)
    // ═════════════════════════════════════════════════════════════

    @Composable
    private fun HomeScreen() {
        var calleeId by remember { mutableStateOf("") }
        val context = LocalContext.current

        val permissionLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) { granted ->
            if (granted) {
                makeCall(calleeId)
            } else {
                Toast.makeText(context, "Microphone permission is required", Toast.LENGTH_SHORT)
                    .show()
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(48.dp))

            Text(
                "Logged in as",
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(currentUserId, fontSize = 24.sp, fontWeight = FontWeight.Bold)

            Spacer(Modifier.height(48.dp))

            OutlinedTextField(
                value = calleeId,
                onValueChange = { calleeId = it },
                label = { Text("Callee User ID") },
                placeholder = { Text("e.g. user_bob") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(Modifier.height(16.dp))

            Button(
                onClick = {
                    val hasMic = ContextCompat.checkSelfPermission(
                        context, Manifest.permission.RECORD_AUDIO
                    ) == PackageManager.PERMISSION_GRANTED
                    if (hasMic) makeCall(calleeId)
                    else permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF4CAF50))
            ) {
                Icon(
                    Icons.Default.Call,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text("Audio Call", fontSize = 16.sp)
            }

            Spacer(Modifier.weight(1f))

            TextButton(onClick = { doLogout() }) {
                Text("Logout", color = MaterialTheme.colorScheme.error)
            }

            Spacer(Modifier.height(16.dp))
        }
    }

    // ═════════════════════════════════════════════════════════════
    //  Screen — Outgoing Call
    // ═════════════════════════════════════════════════════════════

    @Composable
    private fun OutgoingCallScreen() {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                "Calling...",
                fontSize = 16.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            Text(remoteUserId, fontSize = 28.sp, fontWeight = FontWeight.Bold)

            Spacer(Modifier.height(80.dp))

            IconButton(
                onClick = { hangupCall() },
                modifier = Modifier
                    .size(72.dp)
                    .clip(CircleShape)
                    .background(Color.Red)
            ) {
                Icon(
                    Icons.Default.CallEnd,
                    contentDescription = "Cancel call",
                    tint = Color.White,
                    modifier = Modifier.size(36.dp)
                )
            }
            Spacer(Modifier.height(8.dp))
            Text("Cancel", fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }

    // ═════════════════════════════════════════════════════════════
    //  Screen — Incoming Call
    // ═════════════════════════════════════════════════════════════

    @Composable
    private fun IncomingCallScreen() {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                "Incoming Audio Call",
                fontSize = 16.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            Text(remoteUserId, fontSize = 28.sp, fontWeight = FontWeight.Bold)

            Spacer(Modifier.height(80.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(64.dp)) {
                // Reject
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    IconButton(
                        onClick = { rejectCall() },
                        modifier = Modifier
                            .size(72.dp)
                            .clip(CircleShape)
                            .background(Color.Red)
                    ) {
                        Icon(
                            Icons.Default.CallEnd,
                            contentDescription = "Reject",
                            tint = Color.White,
                            modifier = Modifier.size(36.dp)
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("Reject", fontSize = 14.sp)
                }

                // Accept
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    IconButton(
                        onClick = { acceptCall() },
                        modifier = Modifier
                            .size(72.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF4CAF50))
                    ) {
                        Icon(
                            Icons.Default.Call,
                            contentDescription = "Accept",
                            tint = Color.White,
                            modifier = Modifier.size(36.dp)
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("Accept", fontSize = 14.sp)
                }
            }
        }
    }

    // ═════════════════════════════════════════════════════════════
    //  Screen — In Call (Connected)
    // ═════════════════════════════════════════════════════════════

    @Composable
    private fun InCallScreen() {
        var callSeconds by remember { mutableIntStateOf(0) }

        LaunchedEffect(Unit) {
            while (true) {
                delay(1000)
                callSeconds++
            }
        }

        val timeStr = String.format("%02d:%02d", callSeconds / 60, callSeconds % 60)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(remoteUserId, fontSize = 28.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Text(timeStr, fontSize = 20.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)

            Spacer(Modifier.height(80.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(40.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Mute toggle
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    IconButton(
                        onClick = { toggleMute() },
                        modifier = Modifier
                            .size(60.dp)
                            .clip(CircleShape)
                            .background(
                                if (isMuted) MaterialTheme.colorScheme.errorContainer
                                else MaterialTheme.colorScheme.surfaceVariant
                            )
                    ) {
                        Icon(
                            if (isMuted) Icons.Default.MicOff else Icons.Default.Mic,
                            contentDescription = "Toggle mute",
                            modifier = Modifier.size(28.dp)
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        if (isMuted) "Unmute" else "Mute",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                // Hangup
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    IconButton(
                        onClick = { hangupCall() },
                        modifier = Modifier
                            .size(72.dp)
                            .clip(CircleShape)
                            .background(Color.Red)
                    ) {
                        Icon(
                            Icons.Default.CallEnd,
                            contentDescription = "End call",
                            tint = Color.White,
                            modifier = Modifier.size(36.dp)
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "End",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                // Speaker toggle
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    IconButton(
                        onClick = { toggleSpeaker() },
                        modifier = Modifier
                            .size(60.dp)
                            .clip(CircleShape)
                            .background(
                                if (isSpeakerOn) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surfaceVariant
                            )
                    ) {
                        Icon(
                            if (isSpeakerOn) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeOff,
                            contentDescription = "Toggle speaker",
                            modifier = Modifier.size(28.dp)
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        if (isSpeakerOn) "Speaker" else "Earpiece",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
