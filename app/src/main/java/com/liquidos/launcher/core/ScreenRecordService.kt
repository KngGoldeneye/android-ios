package com.liquidos.launcher.core

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.widget.Toast
import java.io.File

/**
 * Screen recording for the Control Center tile. [ScreenRecordRequestActivity] obtains the MediaProjection
 * permission, then starts this foreground service, which records the screen to an MP4 (Movies/ via MediaStore on
 * Android 10+, the app's own Movies folder on Android 9). Tapping the tile again, or the notification, stops it.
 */
class ScreenRecordService : Service() {
    private var projection: MediaProjection? = null
    private var recorder: MediaRecorder? = null
    private var display: VirtualDisplay? = null
    private var pfd: ParcelFileDescriptor? = null
    private var uri: Uri? = null
    private var file: File? = null

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> stopRecording()
            ACTION_START -> if (!recording) startRecording(intent)
        }
        return START_NOT_STICKY
    }

    private fun startRecording(intent: Intent) {
        val data = intent.getParcelableExtra<Intent>(EXTRA_DATA)
        val code = intent.getIntExtra(EXTRA_CODE, 0)
        startForegroundCompat()
        try {
            val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val proj = mpm.getMediaProjection(code, data ?: throw IllegalStateException("no projection data"))
            val dm = resources.displayMetrics
            val w = dm.widthPixels and 1.inv(); val h = dm.heightPixels and 1.inv()
            val rec = MediaRecorder()
            rec.setVideoSource(MediaRecorder.VideoSource.SURFACE)
            rec.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            rec.setVideoEncoder(MediaRecorder.VideoEncoder.H264)
            rec.setVideoSize(w, h); rec.setVideoFrameRate(30); rec.setVideoEncodingBitRate((w * h * 4).coerceAtMost(12_000_000))
            rec.setOutputFile(openOutput())
            rec.prepare()
            proj.registerCallback(object : MediaProjection.Callback() { override fun onStop() { Handler(Looper.getMainLooper()).post { stopRecording() } } }, Handler(Looper.getMainLooper()))
            display = proj.createVirtualDisplay("LiquidScreenRecord", w, h, dm.densityDpi, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, rec.surface, null, null)
            rec.start()
            projection = proj; recorder = rec
            setState(true)
        } catch (e: Exception) {
            Toast.makeText(this, "Screen recording failed", Toast.LENGTH_SHORT).show()
            cleanup(); stopSelf()
        }
    }

    private fun openOutput(): java.io.FileDescriptor {
        val name = "ScreenRecording_" + System.currentTimeMillis() + ".mp4"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val v = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, name); put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES); put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            uri = contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, v)
            pfd = contentResolver.openFileDescriptor(uri!!, "w")
            return pfd!!.fileDescriptor
        }
        val dir = getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: filesDir
        dir.mkdirs(); file = File(dir, name)
        pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_WRITE or ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_TRUNCATE)
        return pfd!!.fileDescriptor
    }

    private fun stopRecording() {
        val saved = recording
        try { recorder?.stop() } catch (_: Exception) {}
        cleanup()
        if (saved) Toast.makeText(this, "Screen recording saved to Movies", Toast.LENGTH_SHORT).show()
        stopForeground(true); stopSelf()
    }

    private fun cleanup() {
        try { display?.release() } catch (_: Exception) {}
        try { recorder?.release() } catch (_: Exception) {}
        try { projection?.stop() } catch (_: Exception) {}
        try { pfd?.close() } catch (_: Exception) {}
        val u = uri
        if (u != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try { contentResolver.update(u, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null) } catch (_: Exception) {}
        }
        display = null; recorder = null; projection = null; pfd = null; uri = null
        setState(false)
    }

    private fun startForegroundCompat() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Screen Recording", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(this, 0, Intent(this, ScreenRecordService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, CHANNEL).setSmallIcon(android.R.drawable.presence_video_online)
            .setContentTitle("Recording screen").setContentText("Tap to stop").setContentIntent(stop).setOngoing(true).build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION) else startForeground(ID, n)
    }

    override fun onDestroy() { if (recording) cleanup(); super.onDestroy() }

    companion object {
        const val ACTION_START = "com.liquidos.launcher.SCREEN_RECORD_START"
        const val ACTION_STOP = "com.liquidos.launcher.SCREEN_RECORD_STOP"
        const val EXTRA_CODE = "code"; const val EXTRA_DATA = "data"
        private const val CHANNEL = "screen_record"; private const val ID = 4107
        @Volatile var recording = false
            private set
        private val listeners = ArrayList<() -> Unit>()
        fun add(l: () -> Unit) { if (l !in listeners) listeners.add(l) }
        fun remove(l: () -> Unit) { listeners.remove(l) }
        private fun setState(v: Boolean) { recording = v; Handler(Looper.getMainLooper()).post { listeners.toList().forEach { it() } } }
    }
}
