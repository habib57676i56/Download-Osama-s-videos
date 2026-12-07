package com.example

import com.example.data.local.MediaCategory
import com.example.download.FormatUtils
import com.example.network.UrlAnalyzer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UrlAnalyzerAndFormatTest {

    @Test
    fun urlNormalization_handlesValidAndInvalidUrls() {
        assertEquals("https://example.com/video.mp4", UrlAnalyzer.normalizeUrl("example.com/video.mp4"))
        assertEquals("https://archive.org/download/clip.mp4", UrlAnalyzer.normalizeUrl("  https://archive.org/download/clip.mp4  "))
        assertNull(UrlAnalyzer.normalizeUrl("not a url"))
        assertNull(UrlAnalyzer.normalizeUrl(""))
    }

    @Test
    fun formatAndCategoryInference_mapsSupportedFormats() {
        assertEquals("MP4", UrlAnalyzer.inferFormatLabel("sample_1080p.mp4", "video/mp4"))
        assertEquals(MediaCategory.VIDEO, UrlAnalyzer.categorize("MP4", "video/mp4"))
        assertEquals("PDF", UrlAnalyzer.inferFormatLabel("manual.pdf", "application/pdf"))
        assertEquals(MediaCategory.DOCUMENT, UrlAnalyzer.categorize("PDF", "application/pdf"))
        assertEquals("ZIP", UrlAnalyzer.inferFormatLabel("archive.zip", "application/zip"))
        assertEquals(MediaCategory.ARCHIVE, UrlAnalyzer.categorize("ZIP", "application/zip"))
        assertEquals("MP3", UrlAnalyzer.inferFormatLabel("track.mp3", "audio/mpeg"))
        assertEquals(MediaCategory.AUDIO, UrlAnalyzer.categorize("MP3", "audio/mpeg"))
    }

    @Test
    fun restrictedHostDetection_allowsPublicPlatformsAndFlagsDrmOnlyServices() {
        assertTrue(UrlAnalyzer.isRestrictedHost("www.netflix.com"))
        assertTrue(UrlAnalyzer.isRestrictedHost("spotify.com"))
        assertFalse(UrlAnalyzer.isRestrictedHost("vimeo.com"))
        assertFalse(UrlAnalyzer.isRestrictedHost("x.com"))
        assertFalse(UrlAnalyzer.isRestrictedHost("commons.wikimedia.org"))
        assertFalse(UrlAnalyzer.isRestrictedHost("github.com"))
    }

    @Test
    fun formatUtils_formatsSizesSpeedAndEta() {
        assertEquals("512 B", FormatUtils.formatBytes(512))
        assertEquals("1.00 MB", FormatUtils.formatBytes(1024L * 1024L))
        assertEquals("2.00 MB/s", FormatUtils.formatSpeed(2L * 1024L * 1024L))
        assertEquals("1m 15s", FormatUtils.formatEta(75L))
        assertEquals("--", FormatUtils.formatEta(null))
    }
}
