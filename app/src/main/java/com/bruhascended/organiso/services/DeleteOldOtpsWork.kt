package com.bruhascended.organiso.services

import android.content.Context
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequest
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.bruhascended.core.constants.LABEL_TRANSACTIONS
import com.bruhascended.core.constants.MESSAGE_TYPE_INBOX
import com.bruhascended.core.constants.deleteSMS
import com.bruhascended.core.data.MainDaoProvider
import com.bruhascended.core.db.MessageDbFactory
import com.bruhascended.core.model.getOtp

/** Deletes received OTPs older than 15 minutes when the user turns on OTP deletion. */
class DeleteOldOtpsWork(context: Context, params: WorkerParameters) : Worker(context, params) {

    override fun doWork(): Result {
        val mContext = applicationContext
        val mainDaos = MainDaoProvider(mContext).getMainDaos()
        for (con in mainDaos[LABEL_TRANSACTIONS].loadAllSync()) {
            MessageDbFactory(mContext).of(con.number).apply {
                manager().loadAllSync().forEach {
                    if (getOtp(it.text) != null && it.type == MESSAGE_TYPE_INBOX &&
                        System.currentTimeMillis() - it.time > 15 * 60 * 1000
                    ) {
                        manager().deleteFromInternal(it)
                        mContext.deleteSMS(it.id!!)
                    }
                }
                val lastMsg = manager().loadLastSync()
                if (lastMsg == null) {
                    mainDaos[LABEL_TRANSACTIONS].delete(con)
                } else if (con.time != lastMsg.time) {
                    con.time = lastMsg.time
                    mainDaos[LABEL_TRANSACTIONS].insert(con)
                }
                close()
            }
        }
        return Result.success()
    }

    companion object {
        fun enqueue(context: Context) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                "delete_old_otps",
                ExistingWorkPolicy.KEEP,
                OneTimeWorkRequest.from(DeleteOldOtpsWork::class.java)
            )
        }
    }
}
