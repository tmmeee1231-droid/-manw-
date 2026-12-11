package com.manw.killua

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.IBinder
import android.util.DisplayMetrics
import android.view.WindowManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpSender
import org.webrtc.ScreenCapturerAndroid
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoSource
import org.webrtc.VideoTrack
import java.util.concurrent.ConcurrentHashMap

class ScreenBroadcastService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val peers = ConcurrentHashMap<String, PeerConnection>()
    private val pendingCandidates = ConcurrentHashMap<String, MutableList<IceCandidate>>()
    private var factory: PeerConnectionFactory? = null
    private var capturer: ScreenCapturerAndroid? = null
    private var videoSource: VideoSource? = null
    private var videoTrack: VideoTrack? = null
    private var egl: EglBase? = null
    private var textureHelper: SurfaceTextureHelper? = null
    private var projection: MediaProjection? = null
    private var running = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, 0) ?: 0
        val data = getProjectionIntent(intent) ?: run { stopSelf(); return START_NOT_STICKY }
        createNotificationChannel()
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        KilluaDiagnostics.record(this, "BROADCAST_START_REQUESTED", "resultCode=$resultCode")
        if (!running) scope.launch { startCapture(resultCode, data) }
        return START_STICKY
    }

    private fun getProjectionIntent(intent: Intent?): Intent? {
        return if (Build.VERSION.SDK_INT >= 33) intent?.getParcelableExtra(EXTRA_PROJECTION_DATA, Intent::class.java)
        else @Suppress("DEPRECATION") (intent?.getParcelableExtra(EXTRA_PROJECTION_DATA) as? Intent)
    }

    private suspend fun startCapture(resultCode: Int, data: Intent) {
        try {
            PeerConnectionFactory.initialize(
                PeerConnectionFactory.InitializationOptions.builder(this).createInitializationOptions()
            )
            egl = EglBase.create()
            factory = PeerConnectionFactory.builder()
                .setVideoEncoderFactory(DefaultVideoEncoderFactory(egl!!.eglBaseContext, true, true))
                .setVideoDecoderFactory(DefaultVideoDecoderFactory(egl!!.eglBaseContext))
                .createPeerConnectionFactory()
            videoSource = factory!!.createVideoSource(true)
            textureHelper = SurfaceTextureHelper.create("KilluaScreenCapture", egl!!.eglBaseContext)
            capturer = ScreenCapturerAndroid(data, object : MediaProjection.Callback() {
                override fun onStop() { stopSelf() }
            })
            capturer!!.initialize(textureHelper, this, videoSource!!.capturerObserver)
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            (getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(metrics)
            val width = (metrics.widthPixels / 2) * 2
            val height = (metrics.heightPixels / 2) * 2
            KilluaDiagnostics.record(this, "CAPTURE_INITIALIZED", "width=$width height=$height")
            capturer!!.startCapture(width, height, 15)
            KilluaDiagnostics.record(this, "CAPTURE_STARTED")
            videoTrack = factory!!.createVideoTrack("KILLUA_SCREEN_TRACK", videoSource).apply {
                setEnabled(true)
            }
            running = true
            pollSessions()
        } catch (e: Exception) {
            KilluaDiagnostics.record(this, "CAPTURE_START_FAILED", e.javaClass.simpleName + ": " + (e.message ?: "no message"))
            stopSelf()
        }
    }

    private suspend fun pollSessions() {
        while (scope.isActive && running) {
            try {
                PairingApi.requestedSessions(this).forEach { session ->
                    val id = session.optString("id")
                    if (id.isNotBlank() && !peers.containsKey(id)) createPeer(id)
                }
                peers.keys.toList().forEach { sessionId ->
                    PairingApi.pollDeviceSignals(this, sessionId).forEach { signal ->
                        handleSignal(sessionId, signal)
                    }
                }
            } catch (e: Exception) {
                KilluaDiagnostics.record(this@ScreenBroadcastService, "SIGNAL_POLL_FAILED", e.javaClass.simpleName + ": " + (e.message ?: "no message"))
            }
            delay(900)
        }
    }

    private fun createPeer(sessionId: String) {
        val iceServers = listOf(
            PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer()
        )
        val config = PeerConnection.RTCConfiguration(iceServers).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
        }
        val observer = object : PeerConnection.Observer {
            override fun onSignalingChange(state: PeerConnection.SignalingState?) {}
            override fun onIceConnectionChange(state: PeerConnection.IceConnectionState?) {
                KilluaDiagnostics.record(this@ScreenBroadcastService, "ICE_STATE", state?.name ?: "null")
                if (state == PeerConnection.IceConnectionState.FAILED || state == PeerConnection.IceConnectionState.DISCONNECTED) {
                    scope.launch { PairingApi.endDeviceSession(this@ScreenBroadcastService, sessionId); closePeer(sessionId) }
                }
            }
            override fun onIceConnectionReceivingChange(receiving: Boolean) {}
            override fun onIceGatheringChange(state: PeerConnection.IceGatheringState?) {}
            override fun onIceCandidate(candidate: IceCandidate?) {
                if (candidate != null) scope.launch {
                    PairingApi.sendDeviceSignal(this@ScreenBroadcastService, sessionId, JSONObject()
                        .put("type", "candidate").put("candidate", candidate.sdp)
                        .put("sdpMid", candidate.sdpMid).put("sdpMLineIndex", candidate.sdpMLineIndex))
                }
            }
            override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) {}
            override fun onAddStream(stream: org.webrtc.MediaStream?) {}
            override fun onRemoveStream(stream: org.webrtc.MediaStream?) {}
            override fun onDataChannel(channel: org.webrtc.DataChannel?) {
                channel ?: return
                channel.registerObserver(object : org.webrtc.DataChannel.Observer {
                    override fun onBufferedAmountChange(previousAmount: Long) {}
                    override fun onStateChange() {}
                    override fun onMessage(buffer: org.webrtc.DataChannel.Buffer) {
                        if (buffer.binary) return
                        try {
                            val bytes = ByteArray(buffer.data.remaining())
                            buffer.data.get(bytes)
                            val command = JSONObject(String(bytes, Charsets.UTF_8))
                            if (command.optString("type") == "gesture") {
                                KilluaAccessibilityService.instance?.dispatchRemoteGesture(
                                    command.optDouble("x1", 0.5).toFloat(),
                                    command.optDouble("y1", 0.5).toFloat(),
                                    command.optDouble("x2", 0.5).toFloat(),
                                    command.optDouble("y2", 0.5).toFloat(),
                                    command.optLong("duration", 120L)
                                )
                            }
                        } catch (_: Exception) { }
                    }
                })
            }
            override fun onRenegotiationNeeded() {}
            override fun onAddTrack(receiver: org.webrtc.RtpReceiver?, streams: Array<out org.webrtc.MediaStream>?) {}
        }
        val peer = factory?.createPeerConnection(config, observer) ?: return
        peers[sessionId] = peer
        videoTrack?.let { peer.addTrack(it, listOf("KILLUA_STREAM")) }
    }

    private fun handleSignal(sessionId: String, signal: JSONObject) {
        val peer = peers[sessionId] ?: return
        when (signal.optString("type")) {
            "offer" -> {
                KilluaDiagnostics.record(this, "REMOTE_OFFER_RECEIVED")
                val sdp = signal.optString("sdp")
                if (sdp.isBlank()) return
                peer.setRemoteDescription(object : SdpObserver {
                    override fun onCreateSuccess(desc: SessionDescription?) {}
                    override fun onSetSuccess() {
                        pendingCandidates.remove(sessionId)?.forEach { peer.addIceCandidate(it) }
                        peer.createAnswer(object : SdpObserver {
                            override fun onCreateSuccess(answer: SessionDescription?) {
                                if (answer == null) return
                                peer.setLocalDescription(object : SdpObserver {
                                    override fun onCreateSuccess(desc: SessionDescription?) {}
                                    override fun onSetSuccess() {
                                        scope.launch { PairingApi.sendDeviceSignal(this@ScreenBroadcastService, sessionId,
                                            JSONObject().put("type", "answer").put("sdp", answer.description)) }
                                    }
                                    override fun onCreateFailure(error: String?) {}
                                    override fun onSetFailure(error: String?) {}
                                }, answer)
                            }
                            override fun onSetSuccess() {}
                            override fun onCreateFailure(error: String?) {}
                            override fun onSetFailure(error: String?) {}
                        }, MediaConstraints())
                    }
                    override fun onCreateFailure(error: String?) {}
                    override fun onSetFailure(error: String?) {}
                }, SessionDescription(SessionDescription.Type.OFFER, sdp))
            }
            "candidate" -> {
                val candidate = IceCandidate(signal.optString("sdpMid"),
                    signal.optInt("sdpMLineIndex"), signal.optString("candidate"))
                if (peer.remoteDescription != null) peer.addIceCandidate(candidate)
                else pendingCandidates.getOrPut(sessionId) { mutableListOf() }.add(candidate)
            }
            "end" -> { KilluaDiagnostics.record(this, "REMOTE_SESSION_ENDED"); closePeer(sessionId); stopSelf() }
        }
    }

    private fun closePeer(id: String) {
        peers.remove(id)?.close()
        pendingCandidates.remove(id)
    }

    override fun onDestroy() {
        running = false
        runBlocking(Dispatchers.IO) {
            peers.keys.toList().forEach { id ->
                try { PairingApi.endDeviceSession(this@ScreenBroadcastService, id) } catch (_: Exception) { }
            }
        }
        peers.keys.toList().forEach { closePeer(it) }
        try { capturer?.stopCapture() } catch (_: Exception) {}
        capturer?.dispose()
        videoTrack?.dispose()
        videoSource?.dispose()
        textureHelper?.dispose()
        factory?.dispose()
        egl?.release()
        projection?.stop()
        scope.cancel()
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(NotificationChannel(CHANNEL_ID, "بث شاشة كيلوا", NotificationManager.IMPORTANCE_LOW))
        }
    }
    private fun buildNotification(): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1, Intent(this, ScreenBroadcastService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_view).setContentTitle("كيلوا — بث الشاشة نشط")
            .setContentText("الشاشة تتم مشاركتها بموافقتك. افتح التطبيق لإيقاف البث.")
            .setContentIntent(open).addAction(android.R.drawable.ic_media_pause, "إيقاف البث", stop).setOngoing(true).build()
        else @Suppress("DEPRECATION") (Notification.Builder(this).setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle("كيلوا — بث الشاشة نشط").setContentText("الشاشة تتم مشاركتها بموافقتك.")
            .setContentIntent(open).setOngoing(true).build())
    }

    companion object {
        const val EXTRA_RESULT_CODE = "projection_result_code"
        const val EXTRA_PROJECTION_DATA = "projection_data"
        const val ACTION_STOP = "com.manw.killua.STOP_SCREEN_BROADCAST"
        private const val CHANNEL_ID = "killua_screen_broadcast"
        private const val NOTIFICATION_ID = 4102
    }
}
