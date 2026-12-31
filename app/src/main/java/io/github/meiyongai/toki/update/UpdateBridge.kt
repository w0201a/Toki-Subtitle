package io.github.meiyongai.toki.subtitle.update

import android.content.Context
import android.os.Bundle
import android.os.Message
import android.os.Messenger
import io.github.meiyongai.toki.subtitle.BuildConfig
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

/** The manager owns the check and the version choice for both front ends. */
internal object UpdateBridge {
    const val CHECK = "checkTokiRelease"
    const val IGNORE = "ignoreTokiRelease"
    const val AVAILABLE = 1
    const val FAILED = -1
    private val sequence = AtomicLong()
    private val worker by lazy {
        Executors.newSingleThreadExecutor { task -> Thread(task, "Toki-update").apply { isDaemon = true } }
    }

    internal fun reply(receiver: Messenger, code: Int, item: AppRelease? = null) {
        val message = Message.obtain()
        message.what = code
        if (item != null) message.data = Bundle().apply { putString("release", item.encode()) }
        receiver.send(message)
    }

    @Suppress("DEPRECATION")
    fun handle(context: Context, method: String, input: Bundle): Bundle {
        val app = context.applicationContext
        if (method == IGNORE) {
            val version = requireNotNull(ReleaseVersion.parse(input.getString("version").orEmpty()))
            val saved = UpdatePreferences.engine(app, BuildConfig.VERSION_NAME).ignoreVersion(version)
            return Bundle().apply { putBoolean("saved", saved) }
        }
        require(method == CHECK)
        val receiver = requireNotNull(input.getParcelable<Messenger>("result"))
        val ticket = sequence.incrementAndGet()
        worker.execute {
            // If the host was reopened while a request was in flight, only check the current entry.
            if (ticket != sequence.get()) return@execute
            runCatching {
                val engine = UpdatePreferences.engine(app, BuildConfig.VERSION_NAME)
                val result = engine.check(false)
                if (ticket != sequence.get()) return@execute
                when {
                    result is UpdateResult.Available && engine.claimNotice(result.release, false) ->
                        reply(receiver, AVAILABLE, result.release)
                    result == UpdateResult.Failed -> reply(receiver, FAILED)
                    else -> reply(receiver, 0)
                }
            }.onFailure { runCatching { reply(receiver, FAILED) } }
        }
        return Bundle.EMPTY
    }
}
