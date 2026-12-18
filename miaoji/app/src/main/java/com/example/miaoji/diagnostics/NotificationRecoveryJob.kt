package com.example.miaoji.diagnostics

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import com.example.miaoji.ledger.Ledger

/** Handler retries end with the app process. This system job can request a new listener binding later. */
class NotificationRecoveryJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        if (!Ledger.get(this).options.value.automatic) sync(this, false)
        else if (!DiagnosticsRepository.get(this).state.value.notificationConnected &&
            DiagnosticPermissions.read(this).notifications) {
            try {
                android.service.notification.NotificationListenerService.requestRebind(
                    ComponentName(this, DiagnosticNotificationService::class.java))
            } catch (_: SecurityException) {
                // The grant can change between the system check and the rebind request.
            }
        }
        return false
    }

    override fun onStopJob(params: JobParameters) = false

    companion object {
        private const val ID = 2052
        fun sync(context: Context, enabled: Boolean) {
            val scheduler = context.getSystemService(JobScheduler::class.java)
            if (!enabled) { scheduler.cancel(ID); return }
            if (scheduler.getPendingJob(ID) == null) {
                val job = JobInfo.Builder(ID, ComponentName(context, NotificationRecoveryJob::class.java))
                    .setPeriodic(15 * 60_000L).setPersisted(true).build()
                scheduler.schedule(job)
            }
        }
    }
}
