package com.dlb.airaware

import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat

/**
 * Does no work itself. Its ongoing notification tells Android to keep the app alive
 * while the sensor is connected, so alerts still arrive with the screen off.
 */
class SensorService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(this, Notifier.MONITOR)
            .setSmallIcon(R.drawable.ic_stat_air)
            .setContentTitle("AirAware is watching your sensor")
            .setContentText("You'll get an alert if the air gets bad.")
            .setOngoing(true)
            .setContentIntent(open)
            .build()
        ServiceCompat.startForeground(this, 1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        return START_NOT_STICKY
    }

    companion object {
        /** Android may refuse to start it from the background; the alerts still work while the app is open. */
        fun start(context: Context) {
            try { ContextCompat.startForegroundService(context, Intent(context, SensorService::class.java)) } catch (_: Exception) { }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, SensorService::class.java))
        }
    }
}
