package com.betterbgu.app.feature.player

import androidx.annotation.OptIn
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.Consumer
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.text.CuesWithTiming
import androidx.media3.extractor.text.DefaultSubtitleParserFactory
import androidx.media3.extractor.text.SubtitleParser

@OptIn(UnstableApi::class)
internal class SpeakerSubtitleFactory(
    private val enabled: Boolean,
    private val delegate: SubtitleParser.Factory = DefaultSubtitleParserFactory(),
) : SubtitleParser.Factory by delegate {
    override fun create(format: Format): SubtitleParser {
        val parser = delegate.create(format)
        if (!enabled || format.sampleMimeType != MimeTypes.TEXT_VTT) return parser

        return object : SubtitleParser {
            override fun getCueReplacementBehavior() = parser.cueReplacementBehavior
            override fun reset() = parser.reset()

            override fun parse(
                data: ByteArray,
                offset: Int,
                length: Int,
                outputOptions: SubtitleParser.OutputOptions,
                output: Consumer<CuesWithTiming>,
            ) {
                val original = data.decodeToString(offset, offset + length)
                val filtered = SpeakerLabels.filter(original)
                if (filtered === original) {
                    parser.parse(data, offset, length, outputOptions, output)
                } else {
                    parser.parse(filtered.encodeToByteArray(), outputOptions, output)
                }
            }
        }
    }
}
