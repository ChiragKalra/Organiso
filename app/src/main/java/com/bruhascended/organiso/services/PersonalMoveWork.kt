package com.bruhascended.organiso.services

import android.content.Context
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequest
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.bruhascended.core.constants.LABEL_PERSONAL
import com.bruhascended.core.data.MainDaoProvider

/**
 * Moves Personal conversations to their next most likely category when the user turns on
 * "contacts only" for Personal.
 */
class PersonalMoveWork(context: Context, params: WorkerParameters) : Worker(context, params) {

    override fun doWork(): Result {
        val mainDaos = MainDaoProvider(applicationContext).getMainDaos()
        for (con in mainDaos[LABEL_PERSONAL].loadAllSync()) {
            var label: Int
            con.probabilities.clone().apply {
                this[LABEL_PERSONAL] = 0f
                var max = -1f
                var maxInd = -1
                forEachIndexed { index, f ->
                    if (f > max) {
                        max = f
                        maxInd = index
                    }
                }
                label = maxInd
            }
            if (label != -1) {
                mainDaos[LABEL_PERSONAL].delete(con)
                con.label = label
                mainDaos[label].insert(con)
            }
        }
        return Result.success()
    }

    companion object {
        fun enqueue(context: Context) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                "move_personal_non_contacts",
                ExistingWorkPolicy.KEEP,
                OneTimeWorkRequest.from(PersonalMoveWork::class.java)
            )
        }
    }
}
