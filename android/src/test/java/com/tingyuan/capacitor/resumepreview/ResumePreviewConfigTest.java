package com.tingyuan.capacitor.resumepreview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ResumePreviewConfigTest {
    @Test
    public void defaultsMatchDocumentedValues() {
        ResumePreviewConfig config = ResumePreviewConfig.from(null);
        assertTrue(config.enabled);
        assertEquals(5_000, config.minBackgroundMs);
        assertEquals(2_500, config.maxVisibleMs);
        assertEquals(250, config.maxDrawWaitMs);
        assertEquals(120, config.fadeDurationMs);
        assertEquals(960, config.maxEdge);
        assertEquals(3, config.commitFrames);
        assertTrue(config.offscreenPreRaster);
        assertTrue(config.blockTouchDuringPreview);
    }

    @Test
    public void clampsOutOfRangeValuesSafely() {
        ResumePreviewConfig low = new ResumePreviewConfig(false, -100, 10, -5, -1, 10, -3, false, false);
        assertFalse(low.enabled);
        assertEquals(0, low.minBackgroundMs);
        assertEquals(200, low.maxVisibleMs);
        assertEquals(0, low.maxDrawWaitMs);
        assertEquals(0, low.fadeDurationMs);
        assertEquals(240, low.maxEdge);
        assertEquals(0, low.commitFrames);
        assertFalse(low.offscreenPreRaster);
        assertFalse(low.blockTouchDuringPreview);

        ResumePreviewConfig high = new ResumePreviewConfig(
            true,
            99_000_000,
            99_000,
            99_000,
            99_000,
            10_000,
            99,
            true,
            true
        );
        assertEquals(3_600_000, high.minBackgroundMs);
        assertEquals(15_000, high.maxVisibleMs);
        assertEquals(2_000, high.maxDrawWaitMs);
        assertEquals(1_000, high.fadeDurationMs);
        assertEquals(2_400, high.maxEdge);
        assertEquals(10, high.commitFrames);
    }
}
