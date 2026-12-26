package org.webrtc

import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.os.Build

/**
 * Plays the doorbell's H.264 on whatever decoder the TV has: its video chip first, and software if the
 * chip is busy with what's already on. WebRTC's own factory leaves H.264 out when it doesn't recognise
 * a chip's colour formats, though they don't matter when drawing straight to the screen.
 *
 * It's in WebRTC's package because the decoder class it needs isn't public.
 */
class H264Decoders(private val egl: EglBase.Context) : VideoDecoderFactory {
    private val names: List<String> by lazy {
        MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
            .filter { !it.isEncoder && it.supportedTypes.any { type -> type.equals(H264, ignoreCase = true) } }
            .sortedBy(::software)
            .map { it.name }
    }

    override fun getSupportedCodecs(): Array<VideoCodecInfo> = if (names.isEmpty()) emptyArray() else arrayOf(
        VideoCodecInfo("H264", H264Utils.getDefaultH264Params(true), emptyList()),
        VideoCodecInfo("H264", H264Utils.getDefaultH264Params(false), emptyList()),
    )

    override fun createDecoder(info: VideoCodecInfo): VideoDecoder? {
        val chip = names.firstOrNull() ?: return null
        val spare = names.last()
        return if (spare == chip) decoder(chip) else VideoDecoderFallback(decoder(spare), decoder(chip))
    }

    // It checks the colour format it is given, then never uses it, because "egl" has it draw to a texture.
    private fun decoder(name: String) =
        AndroidVideoDecoder(MediaCodecWrapperFactoryImpl(), name, VideoCodecMimeType.H264, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar, egl)

    private fun software(codec: MediaCodecInfo) =
        if (Build.VERSION.SDK_INT >= 29) codec.isSoftwareOnly else codec.name.startsWith("OMX.google.") || codec.name.startsWith("c2.android.")

    private companion object {
        const val H264 = "video/avc"
    }
}
