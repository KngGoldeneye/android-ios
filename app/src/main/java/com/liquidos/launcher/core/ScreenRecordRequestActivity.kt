package com.liquidos.launcher.core

import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import android.widget.Toast

/** Invisible activity that asks for the screen-capture permission and hands the result to [ScreenRecordService]. */
class ScreenRecordRequestActivity : Activity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val mpm = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        startActivityForResult(mpm.createScreenCaptureIntent(), 1)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode == RESULT_OK && data != null) {
            val i = Intent(this, ScreenRecordService::class.java).setAction(ScreenRecordService.ACTION_START)
                .putExtra(ScreenRecordService.EXTRA_CODE, resultCode).putExtra(ScreenRecordService.EXTRA_DATA, data)
            startForegroundService(i)
        } else Toast.makeText(this, "Screen recording cancelled", Toast.LENGTH_SHORT).show()
        finish()
    }
}
