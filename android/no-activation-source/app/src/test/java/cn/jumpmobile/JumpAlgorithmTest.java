package cn.jumpmobile;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public final class JumpAlgorithmTest {
    @Test
    public void resolutionDefaultKeepsThe1080Baseline() {
        if (BuildConfig.ALGORITHM_MODE.startsWith("upstream")
                || BuildConfig.ALGORITHM_MODE.startsWith("stable")
                || BuildConfig.ALGORITHM_MODE.startsWith("multi")
                || BuildConfig.ALGORITHM_MODE.startsWith("modified")) {
            assertEquals(1.392, JumpPreferences.defaultCoefficient(1080), 0.000001);
            assertEquals(1.392, JumpPreferences.defaultCoefficient(720), 0.000001);
        } else {
            assertEquals(1.35, JumpPreferences.defaultCoefficient(1080), 0.000001);
            assertEquals(2.025, JumpPreferences.defaultCoefficient(720), 0.000001);
            assertEquals(1.0125, JumpPreferences.defaultCoefficient(1440), 0.000001);
        }
    }

    @Test
    public void runtimeAlgorithmsHaveIndependentResolutionDefaults() {
        assertEquals(1.392, JumpPreferences.defaultCoefficient(
                JumpAlgorithm.STABLE_MASTER, 720), 0.000001);
        assertEquals(2.025, JumpPreferences.defaultCoefficient(
                JumpAlgorithm.WINDOWS_EXE, 720), 0.000001);
        assertEquals(2.025, JumpPreferences.defaultCoefficient(
                JumpAlgorithm.COMMUNITY_CLASSIC, 720), 0.000001);
        assertEquals(JumpAlgorithm.defaultForBuild(),
                JumpAlgorithm.normalize("not-an-algorithm"));
    }

    @Test
    public void windowsExecutableFormulaHasItsExactMinimumAndNoUpperClamp() {
        assertEquals(100, JumpDetector.windowsPressDurationMs(10, 1.0, 0, -1));
        assertEquals(775, JumpDetector.windowsPressDurationMs(500, 1.35, 100, 0));
        assertEquals(6750, JumpDetector.windowsPressDurationMs(5000, 1.35, 0, 0));
    }

    @Test
    public void pressDurationUsesOriginalLinearFormulaAndMinimum() {
        assertEquals(775, JumpDetector.pressDurationMs(500, 1.35, 100, 0));
        assertEquals(200, JumpDetector.pressDurationMs(10, 1.0, 0, -1));
        assertEquals(1800, JumpDetector.pressDurationMs(5000, 1.35, 0, 0));
    }

    @Test
    public void screenshotDistanceIsNormalizedToGestureDisplayCoordinates() {
        assertEquals(500.0,
                JumpDetector.normalizeDistanceForDisplay(250.0, 540, 1080), 0.000001);
        assertEquals(500.0,
                JumpDetector.normalizeDistanceForDisplay(500.0, 1080, 1080), 0.000001);
    }

    @Test
    public void hsvRoundTripPreservesRepresentativeColor() {
        double[] hsv = JumpDetector.rgbToHsv(72, 146, 219);
        int color = JumpDetector.hsvToRgb(hsv[0], hsv[1], hsv[2]);
        assertEquals(72, (color >>> 16) & 0xff, 1);
        assertEquals(146, (color >>> 8) & 0xff, 1);
        assertEquals(219, color & 0xff, 1);
    }

    @Test
    public void adaptiveFallbackRecognizesShiftedPhoneScreenshotColors() {
        JumpDetector.PixelSource screenshot = new JumpDetector.PixelSource() {
            @Override public int width() { return 1080; }
            @Override public int height() { return 1920; }

            @Override
            public int pixelAt(int x, int y) {
                if (x >= 245 && x <= 315 && y >= 990 && y <= 1120) {
                    return 0xff504b82; // shifted purple, outside the original narrow RGB box
                }
                if (x >= 690 && x <= 850 && y >= 650 && y <= 725) {
                    return 0xff9a744c;
                }
                return 0xffd6e3ec;
            }
        };

        JumpDetector.Detection detection = JumpDetector.detect(screenshot, "custom");
        assertTrue(detection.isValid());
        assertEquals(280, detection.pieceX, 3);
        assertEquals(770, detection.boardX, 3);
    }

    @Test
    public void customCenterUsesPlatformOutlineInsteadOfTextureWeightedMean() {
        JumpDetector.PixelSource screenshot = new JumpDetector.PixelSource() {
            @Override public int width() { return 1080; }
            @Override public int height() { return 1920; }

            @Override
            public int pixelAt(int x, int y) {
                if (x >= 245 && x <= 315 && y >= 990 && y <= 1120) {
                    return 0xff504b82;
                }
                if (x >= 690 && x <= 850 && y >= 650 && y <= 725) {
                    // A background-colored vertical texture must not drag the center right.
                    if (x >= 720 && x <= 727) {
                        return 0xffd6e3ec;
                    }
                    return 0xff9a744c;
                }
                return 0xffd6e3ec;
            }
        };

        JumpDetector.Detection detection = JumpDetector.detect(screenshot, "custom");
        assertTrue(detection.isValid());
        assertEquals(770, detection.boardX, 3);
    }

    @Test
    public void diagnosticIgnoresScoreAreaAboveThePlayfield() {
        JumpDetector.PixelSource screenshot = new JumpDetector.PixelSource() {
            @Override public int width() { return 1080; }
            @Override public int height() { return 1920; }

            @Override
            public int pixelAt(int x, int y) {
                if (x >= 245 && x <= 315 && y >= 990 && y <= 1120) {
                    return 0xff504b82;
                }
                // Score-like block above the playfield must not become the target.
                if (x >= 900 && x <= 980 && y >= 330 && y <= 410) {
                    return 0xff877260;
                }
                // Real platform centered at 770 and close to the isometric prediction.
                if (x >= 690 && x <= 850 && y >= 805 && y <= 875) {
                    return 0xff9a744c;
                }
                return 0xffd6e3ec;
            }
        };

        JumpDetector.Detection detection = JumpDetector.detect(screenshot, "diagnostic");
        assertTrue(detection.isValid());
        assertEquals(770, detection.boardX, 3);
        assertEquals(852, detection.boardY, 5);
    }

    @Test
    public void diagnosticUsesSymmetricTopSurfaceInsteadOfLeftShadow() {
        JumpDetector.PixelSource screenshot = new JumpDetector.PixelSource() {
            @Override public int width() { return 1080; }
            @Override public int height() { return 1920; }

            @Override
            public int pixelAt(int x, int y) {
                if (x >= 245 && x <= 315 && y >= 990 && y <= 1120) {
                    return 0xff504b82;
                }
                int halfWidth = 120 - Math.abs(y - 670) * 120 / 70;
                if (y >= 600 && y <= 740 && halfWidth >= 0
                        && x >= 770 - halfWidth && x <= 770 + halfWidth) {
                    return 0xff9a744c;
                }
                if (y >= 690 && y <= 760 && x >= 570 && x <= 735) {
                    return 0xff90949a; // large shadow extending only to the left
                }
                return 0xffd6e3ec;
            }
        };

        JumpDetector.Detection detection = JumpDetector.detect(screenshot, "diagnostic");
        assertTrue(detection.isValid());
        assertEquals(770, detection.boardX, 3);
        assertEquals(670, detection.boardY, 9);
    }

    @Test
    public void upstreamModePortsOriginalNarrowColorAndBoardScan() {
        JumpDetector.PixelSource screenshot = new JumpDetector.PixelSource() {
            @Override public int width() { return 1080; }
            @Override public int height() { return 1920; }

            @Override
            public int pixelAt(int x, int y) {
                if (x >= 245 && x <= 315 && y >= 990 && y <= 1120) {
                    return 0xff373a64; // inside upstream's exact piece RGB thresholds
                }
                if (x >= 690 && x <= 850 && y >= 650 && y <= 725) {
                    return 0xff9a744c;
                }
                return 0xffd6e3ec;
            }
        };

        JumpDetector.Detection detection = JumpDetector.detect(screenshot, "upstream");
        JumpDetector.Detection diagnosticDetection =
                JumpDetector.detect(screenshot, "upstream_diagnostic");
        assertTrue(detection.isValid());
        assertTrue(diagnosticDetection.isValid());
        assertEquals(280, detection.pieceX, 3);
        assertEquals(770, detection.boardX, 3);
        assertEquals(detection.pieceX, diagnosticDetection.pieceX);
        assertEquals(detection.boardX, diagnosticDetection.boardX);
    }

    @Test
    public void upstreamPressFormulaIncludesVerticalCorrection() {
        JumpDetector.Detection base = new JumpDetector.Detection(280, 1100, 770, 800, 0);
        JumpDetector.Detection corrected = new JumpDetector.Detection(280, 1100, 770, 800, 35);
        int baseMs = JumpDetector.upstreamPressDurationMs(base, 480, 1.392);
        assertEquals(baseMs + 35,
                JumpDetector.upstreamPressDurationMs(corrected, 480, 1.392));
        assertTrue(baseMs >= 200);
    }

    @Test
    public void modifiedNonlinearFormulaIsMonotonicAndUsesIntercept() {
        int shortPress = JumpDetector.modifiedPressDurationMs(300, 480, 1.392, 0);
        int mediumPress = JumpDetector.modifiedPressDurationMs(600, 480, 1.392, 0);
        int longPress = JumpDetector.modifiedPressDurationMs(900, 480, 1.392, 0);
        assertTrue(shortPress < mediumPress);
        assertTrue(mediumPress < longPress);
        assertTrue(mediumPress - shortPress > longPress - mediumPress);
        assertEquals(mediumPress + 25,
                JumpDetector.modifiedPressDurationMs(600, 480, 1.392, 25));
    }

    @Test
    public void communityClassicSlimAndAiFormulasMatchTheirSources() {
        assertEquals(875, JumpDetector.classicPressDurationMs(500, 1.75, 0));
        assertEquals(850, JumpDetector.slimPressDurationMs(612, 1224));

        double[] distances = {300, 500, 700, 900};
        int[] presses = {500, 800, 1100, 1400};
        assertEquals(950, JumpDetector.aiRegressionPressDurationMs(
                600, distances, presses, distances.length, 777));
        assertEquals(777, JumpDetector.aiRegressionPressDurationMs(
                600, distances, presses, 1, 777));
    }

    @Test
    public void burningclFloodFindsPieceAndTargetBounds() {
        JumpDetector.PixelSource screenshot = new JumpDetector.PixelSource() {
            @Override public int width() { return 1080; }
            @Override public int height() { return 1920; }

            @Override
            public int pixelAt(int x, int y) {
                if (x >= 245 && x <= 315 && y >= 990 && y <= 1120) {
                    return 0xff282b56;
                }
                if (x >= 690 && x <= 850 && y >= 650 && y <= 725) {
                    return 0xff9a744c;
                }
                return 0xffd6e3ec;
            }
        };

        JumpDetector.Detection detection = JumpDetector.detect(
                screenshot, JumpAlgorithm.BURNINGCL_FLOOD);
        assertTrue(detection.isValid());
        assertEquals(283, detection.pieceX, 2);
        assertEquals(770, detection.boardX, 2);
        assertEquals(650, detection.boardY, 2);
        assertEquals(695, JumpDetector.burningclPressDurationMs(500, 1080));
    }

    @Test
    public void pressDistanceUsesAdbHorizontalDisplacementOnly() {
        JumpDetector.Detection normal = new JumpDetector.Detection(250, 1100, 750, 800);
        JumpDetector.Detection badBoardY = new JumpDetector.Detection(250, 1100, 750, 100);
        assertEquals(normal.distance(), badBoardY.distance(), 0.000001);
    }

    @Test
    public void twoFrameConfirmationRejectsCoordinateOutliers() {
        JumpDetector.Detection first = new JumpDetector.Detection(250, 1100, 750, 800);
        JumpDetector.Detection stable = new JumpDetector.Detection(255, 1094, 758, 808);
        JumpDetector.Detection outlier = new JumpDetector.Detection(250, 1100, 950, 300);
        assertTrue(first.isConsistentWith(stable, 1080));
        assertTrue(!first.isConsistentWith(outlier, 1080));
    }

    @Test
    public void embeddedAdbBuildsExactInputSwipeCommandAndClampsDuration() {
        assertEquals("/system/bin/input touchscreen swipe 500 1584 510 1590 735",
                LocalAdbBridge.buildSwipeCommand(500, 1584, 510, 1590, 735));
        assertEquals("/system/bin/input touchscreen swipe 1 2 3 4 1",
                LocalAdbBridge.buildSwipeCommand(1, 2, 3, 4, 0));
        assertTrue(LocalAdbBridge.validIpv4("192.168.1.8"));
        assertTrue(LocalAdbBridge.validIpv4("127.0.0.1"));
        assertTrue(!LocalAdbBridge.validIpv4("192.168.1.999"));
        assertTrue(!LocalAdbBridge.validIpv4("192.168.1.8:37001"));
    }
}
