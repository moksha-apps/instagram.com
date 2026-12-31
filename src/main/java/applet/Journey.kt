package applet

import android.os.SystemClock
import android.util.Log
import applet.android.BuildConfig

/** Event names and elapsed times only. Never pass account, query or content data. */
internal object Journey {
    fun mark(event: String, start: Long = 0L) {
        if (!BuildConfig.DEBUG && BuildConfig.BUILD_TYPE != "developer") return
        val time = if (start > 0) " ms=${SystemClock.elapsedRealtime() - start}" else ""
        Log.i("MokshaUX", event + time)
    }
}
