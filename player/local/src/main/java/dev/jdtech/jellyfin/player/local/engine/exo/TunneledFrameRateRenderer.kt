package dev.jdtech.jellyfin.player.local.engine.exo

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.DecoderInputBuffer
import androidx.media3.exoplayer.FormatHolder
import androidx.media3.exoplayer.ForwardingRenderer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.RendererConfiguration
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.SampleStream
import dev.jdtech.jellyfin.player.local.domain.ServerFrameRate
import timber.log.Timber

/**
 * CE (#1024): gives the video renderer the frame rate the server knows for a tunneled stream whose
 * container names none, so that ExoPlayer votes for it on the surface.
 *
 * ExoPlayer votes (`Surface.setFrameRate`, through `VideoFrameReleaseHelper`) with the rate of its
 * `FixedFrameRateEstimator`. That estimator starts at the video `Format.frameRate` and learns the
 * real rate from the frames the renderer releases. Tunneled, the codec renders the frames itself,
 * so the estimator never sees one and only the format's rate is left. `MatroskaExtractor` sets no
 * frame rate on a format, so a tunneled mkv had nothing to vote with; HLS and mp4 name one.
 *
 * Only a tunneled stream is changed, and only a video format without a frame rate: without
 * tunneling the estimator votes as before, and a format that has a rate keeps it. The rate comes
 * from the [ServerFrameRate] tag of the item the stream belongs to. Only the format the renderer
 * reads changes: the track groups, and so `DisplayRefreshRateManager`, see the stream's own.
 */
@OptIn(UnstableApi::class)
internal class TunneledFrameRateRenderer(baseRenderer: Renderer) :
    ForwardingRenderer(baseRenderer) {

    private var timeline: Timeline = Timeline.EMPTY
    private var tunneling = false
    private var stream: FrameRateSampleStream? = null

    override fun setTimeline(timeline: Timeline) {
        this.timeline = timeline
        super.setTimeline(timeline)
    }

    override fun enable(
        configuration: RendererConfiguration,
        formats: Array<out Format>,
        stream: SampleStream,
        positionUs: Long,
        joining: Boolean,
        mayRenderStartOfStream: Boolean,
        startPositionUs: Long,
        offsetUs: Long,
        mediaPeriodId: MediaSource.MediaPeriodId,
    ) {
        tunneling = configuration.tunneling
        super.enable(
            configuration,
            formats,
            wrap(stream, formats, mediaPeriodId),
            positionUs,
            joining,
            mayRenderStartOfStream,
            startPositionUs,
            offsetUs,
            mediaPeriodId,
        )
    }

    override fun replaceStream(
        formats: Array<out Format>,
        stream: SampleStream,
        startPositionUs: Long,
        offsetUs: Long,
        mediaPeriodId: MediaSource.MediaPeriodId,
    ) {
        super.replaceStream(
            formats,
            wrap(stream, formats, mediaPeriodId),
            startPositionUs,
            offsetUs,
            mediaPeriodId,
        )
    }

    /** The player compares this with the stream it handed over, not with the wrapper. */
    override fun getStream(): SampleStream? = stream?.upstream ?: super.getStream()

    override fun disable() {
        super.disable()
        stream = null
    }

    private fun wrap(
        stream: SampleStream,
        formats: Array<out Format>,
        mediaPeriodId: MediaSource.MediaPeriodId,
    ): SampleStream {
        val fps = timeline.serverFrameRate(mediaPeriodId.periodUid)
        // Device checks read this line (docs/mpv-checklist.md): -1.0 is a format without a rate.
        Timber.d(
            "Video stream: tunneling=$tunneling, format frame rate=" +
                "${formats.map { it.frameRate }}, server's=$fps",
        )
        val wrapped = frameRateStream(stream, tunneling, fps)
        this.stream = wrapped as? FrameRateSampleStream
        return wrapped
    }
}

/** The [ServerFrameRate] of the item the period [periodUid] belongs to, if it has one. */
@OptIn(UnstableApi::class)
internal fun Timeline.serverFrameRate(periodUid: Any): Float? {
    val periodIndex = getIndexOfPeriod(periodUid)
    if (periodIndex == C.INDEX_UNSET) return null
    val windowIndex = getPeriod(periodIndex, Timeline.Period()).windowIndex
    val tag = getWindow(windowIndex, Timeline.Window()).mediaItem.localConfiguration?.tag
    return (tag as? ServerFrameRate)?.fps
}

/**
 * [stream] as the video renderer reads it: tunneled and with a known [fps], its video formats get
 * that rate where they have none; otherwise [stream] itself.
 */
@OptIn(UnstableApi::class)
internal fun frameRateStream(stream: SampleStream, tunneling: Boolean, fps: Float?): SampleStream =
    if (tunneling && fps != null && fps > 0f) FrameRateSampleStream(stream, fps) else stream

/** This format with the frame rate [fps] if it is a video format without one. */
@OptIn(UnstableApi::class)
internal fun Format.withFrameRate(fps: Float): Format =
    if (frameRate > 0f || !(fps > 0f) || !MimeTypes.isVideo(sampleMimeType)) {
        this
    } else {
        buildUpon().setFrameRate(fps).build()
    }

/** Fills in the frame rate of the formats [upstream] reads, see [Format.withFrameRate]. */
@OptIn(UnstableApi::class)
internal class FrameRateSampleStream(val upstream: SampleStream, private val fps: Float) :
    SampleStream {

    override fun isReady(): Boolean = upstream.isReady

    override fun maybeThrowError() = upstream.maybeThrowError()

    override fun readData(
        formatHolder: FormatHolder,
        buffer: DecoderInputBuffer,
        readFlags: Int,
    ): Int {
        val result = upstream.readData(formatHolder, buffer, readFlags)
        if (result == C.RESULT_FORMAT_READ) {
            val format = formatHolder.format
            val filled = format?.withFrameRate(fps)
            if (filled != null && filled !== format) {
                Timber.d("Tunneled video without a frame rate, the server's: ${fps}fps")
                formatHolder.format = filled
            }
        }
        return result
    }

    override fun skipData(positionUs: Long): Int = upstream.skipData(positionUs)
}
