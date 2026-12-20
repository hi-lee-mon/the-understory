package com.understory.transfer;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TransferFxTimelineTest {
    @Test
    void directionValidationAndDurationMatchTheTwoCanonicalDirections() {
        assertTrue(TransferFxTimeline.validDirection(TransferFxTimeline.ENTER_UNDERSTORY));
        assertTrue(TransferFxTimeline.validDirection(TransferFxTimeline.RETURN_OVERWORLD));
        assertFalse(TransferFxTimeline.validDirection("sideways"));
        assertEquals(90, TransferFxTimeline.durationFor(TransferFxTimeline.ENTER_UNDERSTORY));
        assertEquals(70, TransferFxTimeline.durationFor(TransferFxTimeline.RETURN_OVERWORLD));
    }

    @Test
    void intensityRisesPlateausAndFalls() {
        int duration = 100;

        assertEquals(0.0F, TransferFxTimeline.intensity(0, duration));
        assertEquals(0.5F, TransferFxTimeline.intensity(10, duration), 0.0001F);
        assertEquals(1.0F, TransferFxTimeline.intensity(20, duration), 0.0001F);
        assertEquals(1.0F, TransferFxTimeline.intensity(70, duration), 0.0001F);
        assertEquals(0.5F, TransferFxTimeline.intensity(85, duration), 0.0001F);
        assertEquals(0.0F, TransferFxTimeline.intensity(101, duration));
        assertEquals(0.0F, TransferFxTimeline.intensity(-1, duration));
        assertEquals(0.0F, TransferFxTimeline.intensity(1, 0));
    }

    @Test
    void visualAndAudioShapeDiffersByDirection() {
        float full = 1.0F;

        assertTrue(TransferFxTimeline.fovScale(TransferFxTimeline.ENTER_UNDERSTORY, full) < 1.0D);
        assertTrue(TransferFxTimeline.fovScale(TransferFxTimeline.RETURN_OVERWORLD, full) > 1.0D);
        assertTrue(TransferFxTimeline.particleVelocityY(TransferFxTimeline.ENTER_UNDERSTORY) < 0.0F);
        assertTrue(TransferFxTimeline.particleVelocityY(TransferFxTimeline.RETURN_OVERWORLD) > 0.0F);
        assertTrue(TransferFxTimeline.soundPitch(TransferFxTimeline.ENTER_UNDERSTORY) < TransferFxTimeline.soundPitch(TransferFxTimeline.RETURN_OVERWORLD));
        assertEquals(0xD8111923, TransferFxTimeline.overlayColor(TransferFxTimeline.ENTER_UNDERSTORY, full));
        assertEquals(0xD82A2117, TransferFxTimeline.overlayColor(TransferFxTimeline.RETURN_OVERWORLD, full));
    }

    @Test
    void fogScaleKeepsTheDocumentedFullIntensityAndFloor() {
        assertEquals(0.12F, TransferFxTimeline.fogFarScale(1.0F), 0.0001F);
        assertEquals(1.0F, TransferFxTimeline.fogFarScale(0.0F), 0.0001F);
        assertEquals(0.08F, TransferFxTimeline.fogFarScale(1.1F), 0.0001F);
    }
}
