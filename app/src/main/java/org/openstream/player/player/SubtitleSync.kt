package org.openstream.player.player

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.util.Consumer
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.ForwardingTrackOutput
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.SniffFailure
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.text.CuesWithTiming
import androidx.media3.extractor.text.DefaultSubtitleParserFactory
import androidx.media3.extractor.text.SubtitleParser
import java.util.concurrent.atomic.AtomicLong

class SubtitleDelayController(initialDelayMs: Long = 0L) {
    private val delayMs = AtomicLong(clampDelayMs(initialDelayMs))

    fun getDelayMs(): Long = delayMs.get()

    fun getDelayUs(): Long = delayMs.get() * MICROS_PER_MS

    fun setDelayMs(valueMs: Long): Long {
        val clamped = clampDelayMs(valueMs)
        delayMs.set(clamped)
        return clamped
    }

    fun shiftTimeUs(rawTimeUs: Long): Long = shiftTimeUs(rawTimeUs, getDelayUs())

    fun shiftTimeUs(rawTimeUs: Long, delayUs: Long): Long {
        if (rawTimeUs == TIME_UNSET_SENTINEL || delayUs == 0L) return rawTimeUs
        return (rawTimeUs + delayUs).coerceAtLeast(0L)
    }

    companion object {
        const val MIN_DELAY_MS: Long = -10_000L
        const val MAX_DELAY_MS: Long = 10_000L
        const val STEP_FINE_MS: Long = 100L
        const val STEP_COARSE_MS: Long = 500L
        const val MICROS_PER_MS: Long = 1_000L
        const val TIME_UNSET_SENTINEL: Long = Long.MIN_VALUE + 1L

        fun clampDelayMs(valueMs: Long): Long = valueMs.coerceIn(MIN_DELAY_MS, MAX_DELAY_MS)
    }
}

@OptIn(UnstableApi::class)
class OffsetSubtitleParserFactory(
    private val delayController: SubtitleDelayController,
    private val delegate: SubtitleParser.Factory = DefaultSubtitleParserFactory()
) : SubtitleParser.Factory {

    override fun supportsFormat(format: Format): Boolean = delegate.supportsFormat(format)

    override fun getCueReplacementBehavior(format: Format): Int =
        delegate.getCueReplacementBehavior(format)

    override fun create(format: Format): SubtitleParser {
        val delegateParser = delegate.create(format)
        return object : SubtitleParser {
            override fun parse(
                data: ByteArray,
                offset: Int,
                length: Int,
                outputOptions: SubtitleParser.OutputOptions,
                output: Consumer<CuesWithTiming>
            ) {
                val delayUs = delayController.getDelayUs()
                delegateParser.parse(data, offset, length, outputOptions) { cues ->
                    val shifted = if (delayUs == 0L || cues.startTimeUs == C.TIME_UNSET) {
                        cues
                    } else {
                        CuesWithTiming(
                            cues.cues,
                            delayController.shiftTimeUs(cues.startTimeUs, delayUs),
                            cues.durationUs
                        )
                    }
                    output.accept(shifted)
                }
            }

            override fun getCueReplacementBehavior(): Int =
                delegateParser.getCueReplacementBehavior()

            override fun reset() {
                delegateParser.reset()
            }
        }
    }
}

@OptIn(UnstableApi::class)
class OffsetExtractorsFactory(
    private val delayController: SubtitleDelayController,
    private val baseFactory: DefaultExtractorsFactory = DefaultExtractorsFactory()
        .setSubtitleParserFactory(DefaultSubtitleParserFactory())
        .experimentalSetTextTrackTranscodingEnabled(true)
) : ExtractorsFactory {

    override fun createExtractors(): Array<Extractor> =
        baseFactory.createExtractors().map { OffsetExtractor(it, delayController) }.toTypedArray()

    override fun createExtractors(
        uri: Uri,
        responseHeaders: Map<String, List<String>>
    ): Array<Extractor> =
        baseFactory.createExtractors(uri, responseHeaders)
            .map { OffsetExtractor(it, delayController) }
            .toTypedArray()
}

@OptIn(UnstableApi::class)
private class OffsetExtractor(
    private val delegate: Extractor,
    private val delayController: SubtitleDelayController
) : Extractor {

    override fun sniff(input: ExtractorInput): Boolean = delegate.sniff(input)

    override fun init(output: ExtractorOutput) {
        delegate.init(OffsetExtractorOutput(output, delayController))
    }

    override fun read(input: ExtractorInput, seekPosition: PositionHolder): Int =
        delegate.read(input, seekPosition)

    override fun seek(position: Long, timeUs: Long) {
        delegate.seek(position, timeUs)
    }

    override fun release() {
        delegate.release()
    }

    override fun getUnderlyingImplementation(): Extractor = delegate.underlyingImplementation

    override fun getSniffFailureDetails(): List<SniffFailure> = delegate.sniffFailureDetails
}

@OptIn(UnstableApi::class)
private class OffsetExtractorOutput(
    private val delegate: ExtractorOutput,
    private val delayController: SubtitleDelayController
) : ExtractorOutput {

    override fun track(id: Int, type: Int): TrackOutput {
        val raw = delegate.track(id, type)
        return if (type == C.TRACK_TYPE_TEXT) {
            OffsetTextTrackOutput(raw, delayController)
        } else {
            raw
        }
    }

    override fun endTracks() {
        delegate.endTracks()
    }

    override fun seekMap(seekMap: SeekMap) {
        delegate.seekMap(seekMap)
    }
}

@OptIn(UnstableApi::class)
private class OffsetTextTrackOutput(
    downstream: TrackOutput,
    private val delayController: SubtitleDelayController
) : ForwardingTrackOutput(downstream) {

    override fun sampleMetadata(
        timeUs: Long,
        flags: Int,
        size: Int,
        offset: Int,
        cryptoData: TrackOutput.CryptoData?
    ) {
        super.sampleMetadata(delayController.shiftTimeUs(timeUs), flags, size, offset, cryptoData)
    }
}
