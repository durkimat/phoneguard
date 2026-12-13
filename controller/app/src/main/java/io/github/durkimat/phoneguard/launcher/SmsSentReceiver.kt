package io.github.durkimat.phoneguard.launcher

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Hears from the network whether a text went. */
class SmsSentReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) =
        LauncherData.sentResult(c, i.getLongExtra("at", 0), resultCode == Activity.RESULT_OK, i.getBooleanExtra("last", true))
}
