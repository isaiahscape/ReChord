package com.music.bitchord.playback.recovery

import androidx.media3.common.C
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.upstream.BandwidthMeter
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import com.music.bitchord.playback.resolve.TrackUnavailableException
import com.music.bitchord.playback.resolve.trackUnavailableIn
import java.util.concurrent.atomic.AtomicLong

/**
 * Media3's retry budget, with one thing added: a load error that cannot
 * succeed on a second attempt does not get one.
 *
 * The default is three tries at a 1s/2s/3s backoff against *any* IOException,
 * stacked on top of [PlaybackErrorRecovery]'s own attempts. Against a track that
 * can never be served that is only silence before the same answer.
 *
 * Only [TrackUnavailableException] is refused, and it is refused rather than
 * delayed because it is the type that says the answer cannot change. Everything
 * else keeps the default behaviour, which is right: a shaped response or a
 * dropped connection is worth another go.
 */
internal class PermanentAwareLoadErrorPolicy : DefaultLoadErrorHandlingPolicy() {
    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        if (trackUnavailableIn(loadErrorInfo.exception) != null) return C.TIME_UNSET
        return super.getRetryDelayMsFor(loadErrorInfo)
    }
}

/** Counts every byte a player reads, cache or network, progressive or DASH. */
internal class CountingBandwidthMeter(private val delegate: BandwidthMeter) : BandwidthMeter by delegate {
    val bytes = AtomicLong()

    private val counter = object : TransferListener {
        override fun onTransferInitializing(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {
            delegate.transferListener?.onTransferInitializing(source, dataSpec, isNetwork)
        }

        override fun onTransferStart(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {
            delegate.transferListener?.onTransferStart(source, dataSpec, isNetwork)
        }

        override fun onBytesTransferred(
            source: DataSource,
            dataSpec: DataSpec,
            isNetwork: Boolean,
            bytesTransferred: Int,
        ) {
            bytes.addAndGet(bytesTransferred.toLong())
            delegate.transferListener?.onBytesTransferred(source, dataSpec, isNetwork, bytesTransferred)
        }

        override fun onTransferEnd(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {
            delegate.transferListener?.onTransferEnd(source, dataSpec, isNetwork)
        }
    }

    override fun getTransferListener(): TransferListener = counter
}
