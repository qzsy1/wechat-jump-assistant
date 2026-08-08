package cn.jumpmobile;

import android.graphics.Bitmap;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/** Shared detector containing the independently selectable custom and upstream algorithms. */
final class JumpDetector {
    interface PixelSource {
        int width();
        int height();
        int pixelAt(int x, int y);
    }

    static final class Detection {
        final int pieceX;
        final int pieceY;
        final int boardX;
        final int boardY;
        final int deltaPieceY;

        Detection(int pieceX, int pieceY, int boardX, int boardY) {
            this(pieceX, pieceY, boardX, boardY, 0);
        }

        Detection(int pieceX, int pieceY, int boardX, int boardY, int deltaPieceY) {
            this.pieceX = pieceX;
            this.pieceY = pieceY;
            this.boardX = boardX;
            this.boardY = boardY;
            this.deltaPieceY = deltaPieceY;
        }

        boolean isValid() {
            return pieceX != 0 && boardX != 0 && boardY != 0;
        }

        /**
         * The ADB slim implementation only uses horizontal displacement. Multiplying by
         * 2/sqrt(3) preserves the scale of the old Euclidean formula for the game's 30° axis.
         */
        double distance() {
            return Math.abs(boardX - pieceX) * 2.0 / Math.sqrt(3.0);
        }

        double euclideanDistance() {
            return Math.hypot(boardX - pieceX, boardY - pieceY);
        }

        boolean isConsistentWith(Detection other, int screenWidth) {
            int tight = Math.max(8, (int) (screenWidth * 0.018));
            int loose = Math.max(12, (int) (screenWidth * 0.030));
            return other != null
                    && Math.abs(pieceX - other.pieceX) <= tight
                    && Math.abs(boardX - other.boardX) <= tight
                    && Math.abs(pieceY - other.pieceY) <= loose
                    && Math.abs(boardY - other.boardY) <= loose;
        }
    }

    private JumpDetector() {}

    static Detection detect(Bitmap bitmap) {
        return detect(bitmap, BuildConfig.ALGORITHM_MODE);
    }

    static Detection detect(Bitmap bitmap, String algorithmMode) {
        int width = bitmap.getWidth();
        int height = bitmap.getHeight();
        int[] pixels = new int[width * height];
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height);
        return detect(new PixelSource() {
            @Override public int width() { return width; }
            @Override public int height() { return height; }
            @Override public int pixelAt(int x, int y) { return pixels[y * width + x]; }
        }, algorithmMode);
    }

    static Detection detect(PixelSource image) {
        return detect(image, BuildConfig.ALGORITHM_MODE);
    }

    static Detection detect(PixelSource image, String algorithmMode) {
        String mode = JumpAlgorithm.normalize(algorithmMode);
        if (JumpAlgorithm.isStable(mode)) {
            return detectUpstreamOriginal(image);
        }
        if (JumpAlgorithm.isFlood(mode)) {
            return detectBurningclFlood(image);
        }
        if (JumpAlgorithm.isWindows(mode) || JumpAlgorithm.isClassic(mode)) {
            return detectOriginal(image);
        }
        return detectCustom(image, true);
    }

    /**
     * Android port of burningcl/wechat_jump_hack's MyPosFinder, NextCenterFinder and
     * WhitePointFinder. The original AWT image access is replaced by PixelSource.
     */
    private static Detection detectBurningclFlood(PixelSource image) {
        int w = image.width();
        int h = image.height();
        if (w < 120 || h < 200 || w >= h) {
            return empty();
        }
        double scale = w / 1080.0;

        int minPieceX = w;
        int maxPieceX = -1;
        int maxPieceY = -1;
        for (int x = 0; x < w; x++) {
            for (int y = h / 4; y < h * 3 / 4; y++) {
                if (matchesRgb(image.pixelAt(x, y), 40, 43, 86, 16)) {
                    minPieceX = Math.min(minPieceX, x);
                    maxPieceX = Math.max(maxPieceX, x);
                    maxPieceY = Math.max(maxPieceY, y);
                }
            }
        }
        if (maxPieceX < minPieceX || maxPieceY < 0) {
            return empty();
        }
        int pieceX = (minPieceX + maxPieceX) / 2
                + Math.max(1, (int) Math.round(3 * scale));
        int pieceY = maxPieceY;

        int upperBackground = image.pixelAt(0,
                Math.min(h - 1, Math.max(0, (int) Math.round(200 * h / 1920.0))));
        Map<Integer, Integer> bottomColors = new HashMap<>();
        int bottomBackground = image.pixelAt(0, h - 1);
        int bottomCount = 0;
        for (int x = 0; x < w; x++) {
            int color = image.pixelAt(x, h - 1) & 0x00ffffff;
            int count = bottomColors.getOrDefault(color, 0) + 1;
            bottomColors.put(color, count);
            if (count > bottomCount) {
                bottomCount = count;
                bottomBackground = color;
            }
        }
        int tolerance = 16;
        int minR = Math.min(red(upperBackground), red(bottomBackground)) - tolerance;
        int maxR = Math.max(red(upperBackground), red(bottomBackground)) + tolerance;
        int minG = Math.min(green(upperBackground), green(bottomBackground)) - tolerance;
        int maxG = Math.max(green(upperBackground), green(bottomBackground)) + tolerance;
        int minB = Math.min(blue(upperBackground), blue(bottomBackground)) - tolerance;
        int maxB = Math.max(blue(upperBackground), blue(bottomBackground)) + tolerance;

        int topX = 0;
        int topY = 0;
        outer:
        for (int y = h / 4; y < pieceY; y++) {
            for (int x = 0; x < w; x++) {
                int dx = Math.abs(x - pieceX);
                int dy = Math.abs(y - pieceY);
                if (dy > dx) {
                    continue;
                }
                int pixel = image.pixelAt(x, y);
                int r = red(pixel);
                int g = green(pixel);
                int b = blue(pixel);
                if (r < minR || r > maxR || g < minG || g > maxG
                        || b < minB || b > maxB) {
                    topX = x;
                    topY = Math.min(h - 6, y + Math.max(1,
                            (int) Math.round(2 * scale)));
                    break outer;
                }
            }
        }
        if (topX == 0 || topY == 0) {
            return empty();
        }

        long targetR = 0;
        long targetG = 0;
        long targetB = 0;
        for (int offset = 0; offset < 5; offset++) {
            int pixel = image.pixelAt(topX, topY + offset);
            targetR += red(pixel);
            targetG += green(pixel);
            targetB += blue(pixel);
        }
        int floodR = (int) (targetR / 5);
        int floodG = (int) (targetG / 5);
        int floodB = (int) (targetB / 5);

        int radiusX = Math.max(60, (int) Math.round(300 * scale));
        int radiusY = Math.max(80, (int) Math.round(400 * scale));
        int leftBound = Math.max(0, topX - radiusX);
        int rightBound = Math.min(w - 1, topX + radiusX);
        int topBound = Math.max(0, topY - radiusY);
        int bottomBound = Math.min(pieceY - 1, topY + radiusY);
        int regionWidth = rightBound - leftBound + 1;
        int regionHeight = bottomBound - topBound + 1;
        if (regionWidth <= 0 || regionHeight <= 0) {
            return empty();
        }

        boolean[] visited = new boolean[regionWidth * regionHeight];
        int[] queue = new int[regionWidth * regionHeight];
        int head = 0;
        int tail = 0;
        int startIndex = (topY - topBound) * regionWidth + (topX - leftBound);
        visited[startIndex] = true;
        queue[tail++] = startIndex;
        int leftX = Integer.MAX_VALUE;
        int leftY = Integer.MAX_VALUE;
        int rightX = Integer.MIN_VALUE;
        int rightY = Integer.MAX_VALUE;
        int apexX = topX;
        int apexY = topY;
        while (head < tail) {
            int index = queue[head++];
            int localX = index % regionWidth;
            int localY = index / regionWidth;
            int x = leftBound + localX;
            int y = topBound + localY;
            if (!matchesRgb(image.pixelAt(x, y), floodR, floodG, floodB, 16)) {
                continue;
            }
            if (x < leftX || (x == leftX && y < leftY)) {
                leftX = x;
                leftY = y;
            }
            if (x > rightX || (x == rightX && y < rightY)) {
                rightX = x;
                rightY = y;
            }
            if (y < apexY) {
                apexX = x;
                apexY = y;
            }
            if (localX > 0 && !visited[index - 1]) {
                visited[index - 1] = true;
                queue[tail++] = index - 1;
            }
            if (localX + 1 < regionWidth && !visited[index + 1]) {
                visited[index + 1] = true;
                queue[tail++] = index + 1;
            }
            if (localY > 0 && !visited[index - regionWidth]) {
                visited[index - regionWidth] = true;
                queue[tail++] = index - regionWidth;
            }
            if (localY + 1 < regionHeight && !visited[index + regionWidth]) {
                visited[index + regionWidth] = true;
                queue[tail++] = index + regionWidth;
            }
        }

        int boardX;
        int boardY;
        int[] whiteCenter = findBurningclWhitePoint(image,
                topX - (int) Math.round(120 * scale), topY,
                topX + (int) Math.round(120 * scale),
                topY + (int) Math.round(180 * scale), scale);
        if (whiteCenter != null) {
            boardX = whiteCenter[0];
            boardY = whiteCenter[1];
        } else if (leftX != Integer.MAX_VALUE && rightX != Integer.MIN_VALUE) {
            boardX = (leftX + rightX) / 2;
            boardY = (leftY + rightY) / 2;
        } else {
            boardX = apexX;
            boardY = apexY + Math.max(1, (int) Math.round(48 * scale));
        }
        Detection detection = new Detection(pieceX, pieceY, boardX, boardY);
        return isPlausible(detection, w, h) ? detection : empty();
    }

    private static int[] findBurningclWhitePoint(PixelSource image, int x1, int y1,
                                                  int x2, int y2, double scale) {
        int w = image.width();
        int h = image.height();
        x1 = Math.max(0, x1);
        x2 = Math.min(w - 1, x2);
        y1 = Math.max(0, y1);
        y2 = Math.min(h - 1, y2);
        int regionWidth = x2 - x1 + 1;
        int regionHeight = y2 - y1 + 1;
        if (regionWidth <= 0 || regionHeight <= 0) {
            return null;
        }
        boolean[] visited = new boolean[regionWidth * regionHeight];
        int[] queue = new int[regionWidth * regionHeight];
        for (int y = y1; y <= y2; y++) {
            for (int x = x1; x <= x2; x++) {
                if (!matchesRgb(image.pixelAt(x, y), 245, 245, 245, 0)) {
                    continue;
                }
                int head = 0;
                int tail = 0;
                int start = (y - y1) * regionWidth + (x - x1);
                visited[start] = true;
                queue[tail++] = start;
                int minX = x;
                int maxX = x;
                int minY = y;
                int maxY = y;
                while (head < tail) {
                    int index = queue[head++];
                    int localX = index % regionWidth;
                    int localY = index / regionWidth;
                    int px = x1 + localX;
                    int py = y1 + localY;
                    if (!matchesRgb(image.pixelAt(px, py), 245, 245, 245, 0)) continue;
                    minX = Math.min(minX, px);
                    maxX = Math.max(maxX, px);
                    minY = Math.min(minY, py);
                    maxY = Math.max(maxY, py);
                    if (localX > 0 && !visited[index - 1]) {
                        visited[index - 1] = true;
                        queue[tail++] = index - 1;
                    }
                    if (localX + 1 < regionWidth && !visited[index + 1]) {
                        visited[index + 1] = true;
                        queue[tail++] = index + 1;
                    }
                    if (localY > 0 && !visited[index - regionWidth]) {
                        visited[index - regionWidth] = true;
                        queue[tail++] = index - regionWidth;
                    }
                    if (localY + 1 < regionHeight && !visited[index + regionWidth]) {
                        visited[index + regionWidth] = true;
                        queue[tail++] = index + regionWidth;
                    }
                }
                int pointWidth = maxX - minX;
                int pointHeight = maxY - minY;
                if (pointWidth >= 35 * scale && pointWidth <= 45 * scale
                        && pointHeight >= 20 * scale && pointHeight <= 30 * scale) {
                    return new int[]{(minX + maxX) / 2, (minY + maxY) / 2};
                }
                return null;
            }
        }
        return null;
    }

    private static Detection detectCustom(PixelSource image, boolean allowLegacyFallback) {
        Detection adbStrict = detectAdbStyle(image, false);
        if (isPlausible(adbStrict, image.width(), image.height())) {
            return adbStrict;
        }
        Detection adbRelaxed = detectAdbStyle(image, true);
        if (isPlausible(adbRelaxed, image.width(), image.height())) {
            return adbRelaxed;
        }

        // Retain the executable's algorithm as a last fallback, but never trust a merely
        // non-zero result: it must pass the same geometry checks as the ADB implementation.
        if (allowLegacyFallback) {
            Detection original = detectOriginal(image);
            return isPlausible(original, image.width(), image.height()) ? original : empty();
        }
        return empty();
    }

    /**
     * Direct Java port of wangshub/wechat_jump_game master/wechat_jump_auto.py.
     * Constants are scaled exactly as device-specific config files did for other resolutions.
     */
    private static Detection detectUpstreamOriginal(PixelSource image) {
        int w = image.width();
        int h = image.height();
        if (w < 80 || h < 120) {
            return empty();
        }
        double resolutionScale = w / 1080.0;
        int pieceBaseHalfHeight = Math.max(1, (int) (20 * resolutionScale));
        int pieceBodyWidth = Math.max(1, (int) (70 * resolutionScale));
        int scanStep = 50;
        int verticalProbe = Math.max(1, (int) (5 * resolutionScale));
        int scanXBorder = w / 8;
        int scanStartY = 0;

        for (int y = h / 3; y < h * 2 / 3; y += scanStep) {
            int lastPixel = image.pixelAt(0, y);
            for (int x = 1; x < w; x++) {
                if (image.pixelAt(x, y) != lastPixel) {
                    scanStartY = y - scanStep;
                    break;
                }
            }
            if (scanStartY != 0) {
                break;
            }
        }
        scanStartY = Math.max(0, scanStartY);

        int pieceYMax = 0;
        long bottomXSum = 0;
        int bottomXCount = 0;
        for (int y = scanStartY; y < h * 2 / 3; y++) {
            long rowXSum = 0;
            int rowCount = 0;
            for (int x = scanXBorder; x < w - scanXBorder; x++) {
                int pixel = image.pixelAt(x, y);
                int r = red(pixel);
                int g = green(pixel);
                int b = blue(pixel);
                if (r > 50 && r < 60 && g > 53 && g < 63 && b > 95 && b < 110) {
                    rowXSum += x;
                    rowCount++;
                }
            }
            if (rowCount > 0) {
                pieceYMax = y;
                bottomXSum = rowXSum;
                bottomXCount = rowCount;
            }
        }
        if (bottomXCount == 0) {
            return empty();
        }
        int pieceX = (int) (bottomXSum / bottomXCount);
        int pieceY = pieceYMax - pieceBaseHalfHeight;

        int boardStart = pieceX < w / 2 ? pieceX : 0;
        int boardEnd = pieceX < w / 2 ? w : pieceX;
        int boardX = 0;
        for (int y = h / 3; y < h * 2 / 3 && y + verticalProbe < h; y++) {
            int background = image.pixelAt(0, y);
            long boardXSum = 0;
            int boardCount = 0;
            for (int x = boardStart; x < boardEnd; x++) {
                if (Math.abs(x - pieceX) < pieceBodyWidth) {
                    continue;
                }
                int pixel = image.pixelAt(x, y);
                int below = image.pixelAt(x, y + verticalProbe);
                if (colorDistance(pixel, background) > 10
                        && colorDistance(below, background) > 10) {
                    boardXSum += x;
                    boardCount++;
                }
            }
            if (boardXSum != 0 && boardCount != 0) {
                boardX = (int) (boardXSum / boardCount);
                break;
            }
        }
        if (boardX == 0) {
            return empty();
        }

        double centerX = w / 2.0 + (24.0 / 1080.0) * w;
        double centerY = h / 2.0 + (17.0 / 1920.0) * h;
        double slope = 25.5 / 43.5;
        int boardY;
        int deltaPieceY;
        if (pieceX > centerX) {
            boardY = (int) Math.round(slope * (boardX - centerX) + centerY);
            deltaPieceY = pieceY
                    - (int) Math.round(slope * (pieceX - centerX) + centerY);
        } else {
            boardY = (int) Math.round(-slope * (boardX - centerX) + centerY);
            deltaPieceY = pieceY
                    - (int) Math.round(-slope * (pieceX - centerX) + centerY);
        }
        return new Detection(pieceX, pieceY, boardX, boardY, deltaPieceY);
    }

    /**
     * Port of wangshub/wechat_jump_game's ADB algorithm. Differences are limited to the
     * screenshot source: Android supplies PixelSource instead of adb screencap + Pillow.
     */
    private static Detection detectAdbStyle(PixelSource image, boolean relaxedPieceColor) {
        int w = image.width();
        int h = image.height();
        if (w < 120 || h < 200 || w >= h) {
            return empty();
        }

        double scale = w / 1080.0;
        int gameHeight = Math.min(h, (int) Math.round(w * 16.0 / 9.0));
        int gameTop = Math.max(0, (h - gameHeight) / 2);
        int scanTop = Math.max(0, gameTop + gameHeight / 4);
        int scanBottom = Math.min(h, gameTop + gameHeight * 3 / 4);
        int xBorder = w / 10;
        int pieceWindowWidth = Math.max(40, (int) (110 * scale));
        int[] xHistogram = new int[w];

        for (int y = scanTop; y < scanBottom; y++) {
            for (int x = xBorder; x < w - xBorder; x++) {
                if (matchesPiece(image.pixelAt(x, y), relaxedPieceColor)) {
                    xHistogram[x]++;
                }
            }
        }

        int rolling = 0;
        int bestCount = 0;
        int bestEnd = -1;
        for (int x = xBorder; x < w - xBorder; x++) {
            rolling += xHistogram[x];
            if (x - pieceWindowWidth >= xBorder) {
                rolling -= xHistogram[x - pieceWindowWidth];
            }
            if (rolling > bestCount) {
                bestCount = rolling;
                bestEnd = x;
            }
        }
        int minimumPiecePixels = Math.max(24, (int) (36 * scale * scale));
        if (bestEnd < 0 || bestCount < minimumPiecePixels) {
            return empty();
        }

        int pieceLeft = Math.max(xBorder, bestEnd - pieceWindowWidth + 1);
        int pieceRight = Math.min(w - xBorder, pieceLeft + pieceWindowWidth);
        int pieceX = 0;
        int pieceYMax = 0;
        int minimumBottomRowPixels = Math.max(4, (int) (5 * scale));
        int pieceCenterCapacity = Math.max(6, Math.min(20, (int) Math.round(12 * scale)));
        int[] recentPieceCenters = new int[pieceCenterCapacity];
        int pieceCenterCount = 0;
        for (int y = scanTop; y < scanBottom; y++) {
            long rowXSum = 0;
            int rowCount = 0;
            for (int x = pieceLeft; x < pieceRight; x++) {
                if (matchesPiece(image.pixelAt(x, y), relaxedPieceColor)) {
                    rowXSum += x;
                    rowCount++;
                }
            }
            // ADB stable uses only the lowest matching row, not every purple pixel.
            if (rowCount >= minimumBottomRowPixels) {
                recentPieceCenters[pieceCenterCount % pieceCenterCapacity]
                        = (int) (rowXSum / rowCount);
                pieceCenterCount++;
                pieceYMax = y;
            }
        }
        if (pieceCenterCount == 0 || pieceYMax == 0) {
            return empty();
        }
        int availablePieceCenters = Math.min(pieceCenterCount, pieceCenterCapacity);
        int[] centersForMedian = Arrays.copyOf(recentPieceCenters, availablePieceCenters);
        Arrays.sort(centersForMedian);
        pieceX = centersForMedian[availablePieceCenters / 2];
        int pieceY = pieceYMax - Math.max(1, (int) (20 * scale));

        // The target apex is always in the half opposite the piece. Search from top to
        // bottom: the first persistent outline belongs to the target's top surface, while
        // its shadow and side faces start lower in the image.
        int centerX = w / 2;
        int boardStart = pieceX < centerX ? centerX : xBorder;
        int boardEnd = pieceX < centerX ? w - xBorder : centerX;
        int boardX = 0;
        int boardY = 0;
        int verticalProbe = Math.max(3, (int) (5 * scale));
        int colorThreshold = relaxedPieceColor ? 18 : 10;
        int minimumBoardPixels = Math.max(8, (int) (14 * scale));
        int allowedGap = Math.max(3, (int) Math.round(10 * scale));
        int centerTolerance = Math.max(6, (int) Math.round(w * 0.015));
        int requiredStableRows = Math.max(3, (int) Math.round(4 * scale));
        int maxBoardY = Math.min(pieceY - verticalProbe - 1, scanBottom);
        int boardScanTop = Math.max(0, (int) Math.round(h * 0.24));
        int trackedCenterSum = 0;
        int trackedCenterRows = 0;
        int trackedStartY = 0;

        for (int y = boardScanTop; y < maxBoardY; y++) {
            int background = averageColor(image.pixelAt(1, y), image.pixelAt(w - 2, y));
            int runStart = -1;
            int lastCandidate = -1;
            int bestRunStart = -1;
            int bestRunEnd = -1;
            for (int x = boardStart; x < boardEnd; x++) {
                int pixel = image.pixelAt(x, y);
                int below = image.pixelAt(x, y + verticalProbe);
                // The +5px test comes from the ADB stable source and rejects thin lines,
                // score glyphs and transient decoration that caused extreme press times.
                if (colorDistance(pixel, background) > colorThreshold
                        && colorDistance(below, background) > colorThreshold) {
                    if (runStart < 0) {
                        runStart = x;
                    }
                    lastCandidate = x;
                } else if (runStart >= 0 && x - lastCandidate > allowedGap) {
                    if (lastCandidate - runStart > bestRunEnd - bestRunStart) {
                        bestRunStart = runStart;
                        bestRunEnd = lastCandidate;
                    }
                    runStart = -1;
                    lastCandidate = -1;
                }
            }
            if (runStart >= 0
                    && lastCandidate - runStart > bestRunEnd - bestRunStart) {
                bestRunStart = runStart;
                bestRunEnd = lastCandidate;
            }

            int span = bestRunEnd - bestRunStart + 1;
            if (span >= minimumBoardPixels && span < w * 0.45) {
                // Near the top apex, a diamond, ellipse, cylinder or table top expands
                // symmetrically. Averaging these first few centers gives the real horizontal
                // center before a shadow or vertical side can join the silhouette.
                int candidateCenter = (bestRunStart + bestRunEnd) / 2;
                int trackedAverage = trackedCenterRows == 0
                        ? candidateCenter : trackedCenterSum / trackedCenterRows;
                if (trackedCenterRows == 0
                        || Math.abs(candidateCenter - trackedAverage) <= centerTolerance) {
                    if (trackedCenterRows == 0) {
                        trackedStartY = y;
                    }
                    trackedCenterSum += candidateCenter;
                    trackedCenterRows++;
                    if (trackedCenterRows >= requiredStableRows) {
                        boardX = Math.round(trackedCenterSum / (float) trackedCenterRows);
                        break;
                    }
                } else {
                    trackedCenterSum = candidateCenter;
                    trackedCenterRows = 1;
                    trackedStartY = y;
                }
            } else {
                trackedCenterSum = 0;
                trackedCenterRows = 0;
                trackedStartY = 0;
            }
        }
        if (boardX == 0) {
            return empty();
        }
        boardY = estimateBoardCenterY(image, boardX, trackedStartY, pieceY,
                colorThreshold, verticalProbe, minimumBoardPixels);
        if (boardY == 0) {
            return empty();
        }

        return new Detection(pieceX, pieceY, boardX, boardY);
    }

    private static int estimateBoardCenterY(PixelSource image, int boardX, int topY,
                                            int pieceY, int colorThreshold,
                                            int verticalProbe, int minimumBoardPixels) {
        int w = image.width();
        int maxRadius = Math.max(40, w / 3);
        int leftLimit = Math.max(1, boardX - maxRadius);
        int rightLimit = Math.min(w - 2, boardX + maxRadius);
        int maxY = Math.min(pieceY - verticalProbe - 1, topY + w / 2);
        int surfaceGap = Math.max(8, w / 60);
        int initialCenterGap = Math.max(30, w / 18);
        int maxSymmetricHalfWidth = 0;
        int rowsWithoutGrowth = 0;

        for (int y = topY; y < maxY; y++) {
            int background = averageColor(image.pixelAt(1, y), image.pixelAt(w - 2, y));
            int leftmost = boardX;
            int rightmost = boardX;
            boolean foundSurface = false;
            int lastSurfaceX = boardX;
            for (int x = boardX; x >= leftLimit; x--) {
                if (isBoardPixel(image, x, y, verticalProbe, background, colorThreshold)) {
                    foundSurface = true;
                    lastSurfaceX = x;
                    leftmost = x;
                } else if ((!foundSurface && boardX - x > initialCenterGap)
                        || (foundSurface && lastSurfaceX - x > surfaceGap)) {
                    break;
                }
            }
            foundSurface = false;
            lastSurfaceX = boardX;
            for (int x = boardX; x <= rightLimit; x++) {
                if (isBoardPixel(image, x, y, verticalProbe, background, colorThreshold)) {
                    foundSurface = true;
                    lastSurfaceX = x;
                    rightmost = x;
                } else if ((!foundSurface && x - boardX > initialCenterGap)
                        || (foundSurface && x - lastSurfaceX > surfaceGap)) {
                    break;
                }
            }

            int symmetricHalfWidth = Math.min(boardX - leftmost, rightmost - boardX);
            if (symmetricHalfWidth > maxSymmetricHalfWidth) {
                maxSymmetricHalfWidth = symmetricHalfWidth;
                rowsWithoutGrowth = 0;
            } else {
                rowsWithoutGrowth++;
            }
            int verticalTravel = y - topY;
            if (maxSymmetricHalfWidth >= minimumBoardPixels
                    && rowsWithoutGrowth > Math.max(6, w / 150)
                    && verticalTravel > maxSymmetricHalfWidth * 0.50) {
                break;
            }
        }
        if (maxSymmetricHalfWidth < minimumBoardPixels / 2) {
            return 0;
        }
        // The game's top surfaces use the same 25.5/43.5 isometric axis as the original
        // implementation. From the apex, this reaches the landing center after one half-width.
        return topY + (int) Math.round(maxSymmetricHalfWidth * (25.5 / 43.5));
    }

    private static boolean isBoardPixel(PixelSource image, int x, int y, int verticalProbe,
                                        int background, int colorThreshold) {
        return colorDistance(image.pixelAt(x, y), background) > colorThreshold
                && colorDistance(image.pixelAt(x, y + verticalProbe), background)
                > colorThreshold;
    }

    /** The original narrow-threshold algorithm recovered from the Python executable. */
    private static Detection detectOriginal(PixelSource image) {
        int w = image.width();
        int h = image.height();
        if (w < 80 || h < 120) {
            return empty();
        }

        double scale = w / 1080.0;
        int pieceBaseHalfHeight = (int) (20 * scale);
        int pieceBodyWidth = (int) (70 * scale);
        int pieceXSum = 0;
        int pieceXCount = 0;
        int pieceYMax = 0;
        int boardX = 0;
        int boardY;

        int leftValue = 0;
        int leftCount = 0;
        int rightValue = 0;
        int rightCount = 0;
        double fromLeftBoardY = 0;
        double fromRightBoardY = 0;

        int scanXBorder = w / 8;
        int scanStartY = 0;
        int scanStep = Math.max((int) (50 * scale), 1);

        for (int i = h / 3; i < h * 2 / 3; i += scanStep) {
            int lastPixel = image.pixelAt(0, i);
            for (int j = 1; j < w; j++) {
                int pixel = image.pixelAt(j, i);
                if (red(pixel) != red(lastPixel)
                        || green(pixel) != green(lastPixel)
                        || blue(pixel) != blue(lastPixel)) {
                    scanStartY = i - scanStep;
                    break;
                }
            }
            if (scanStartY != 0) {
                break;
            }
        }
        scanStartY = Math.max(scanStartY, 0);

        for (int i = scanStartY; i < h * 2 / 3; i++) {
            for (int j = scanXBorder; j < w - scanXBorder; j++) {
                int pixel = image.pixelAt(j, i);
                int r = red(pixel);
                int g = green(pixel);
                int b = blue(pixel);
                if (r > 50 && r < 60 && g > 53 && g < 63 && b > 95 && b < 110) {
                    pieceXSum += j;
                    pieceXCount++;
                    pieceYMax = Math.max(i, pieceYMax);
                }
            }
        }
        if (pieceXSum == 0 || pieceXCount == 0) {
            return empty();
        }

        int pieceX = pieceXSum / pieceXCount;
        int pieceY = pieceYMax - pieceBaseHalfHeight;
        int boardXCount = 0;

        for (int i = h / 3; i < h * 2 / 3; i++) {
            int lastPixel = image.pixelAt(0, i);
            double[] hsv = rgbToHsv(red(lastPixel), green(lastPixel), blue(lastPixel));
            int shadow = hsvToRgb(hsv[0], hsv[1], hsv[2] * 0.7);

            if (fromLeftBoardY != 0 && fromRightBoardY != 0) {
                break;
            }

            if (boardX == 0) {
                long boardXSum = 0;
                boardXCount = 0;
                for (int j = 0; j < w; j++) {
                    int pixel = image.pixelAt(j, i);
                    if (Math.abs(j - pieceX) < pieceBodyWidth) {
                        continue;
                    }
                    if (colorDistance(pixel, lastPixel) > 10) {
                        boardXSum += j;
                        boardXCount++;
                    }
                }
                if (boardXSum != 0 && boardXCount != 0) {
                    boardX = (int) (boardXSum / boardXCount);
                }
                continue;
            }

            for (int j = 0; j < w; j++) {
                int pixel = image.pixelAt(j, i);
                if (Math.abs(j - pieceX) < pieceBodyWidth
                        || colorDistance(pixel, lastPixel) <= 10
                        || colorDistance(pixel, shadow) <= 10) {
                    continue;
                }
                if (leftValue == j) {
                    leftCount++;
                } else {
                    leftValue = j;
                    leftCount = 1;
                }
                if (leftCount > 3) {
                    fromLeftBoardY = i - 3;
                    break;
                }
            }

            for (int j = w - 1; j >= 0; j--) {
                int pixel = image.pixelAt(j, i);
                if (Math.abs(j - pieceX) < pieceBodyWidth
                        || colorDistance(pixel, lastPixel) <= 10
                        || colorDistance(pixel, shadow) <= 10) {
                    continue;
                }
                if (rightValue == j) {
                    rightCount++;
                } else {
                    rightValue = j;
                    rightCount = 1;
                }
                if (rightCount > 3) {
                    fromRightBoardY = i - 3;
                    break;
                }
            }
        }

        if (boardXCount > 5) {
            fromLeftBoardY += boardXCount / 3.0;
            fromRightBoardY += boardXCount / 3.0;
        }

        boardY = (int) (pieceY - Math.abs(boardX - pieceX) * Math.sqrt(3) / 3.0);
        double selectedBoardY = Math.abs(boardY - fromLeftBoardY)
                > Math.abs(boardY - fromRightBoardY)
                ? fromRightBoardY : fromLeftBoardY;

        if (boardX == 0 || selectedBoardY == 0) {
            return empty();
        }
        return new Detection(pieceX, pieceY, boardX, (int) selectedBoardY);
    }

    /**
     * Fallback for phone screenshots whose display color conversion moves the piece outside
     * the original RGB(50..60, 53..63, 95..110) box. It retains the original piece geometry
     * scaling and isometric board-height calculation.
     */
    private static Detection detectAdaptive(PixelSource image) {
        int w = image.width();
        int h = image.height();
        if (w < 80 || h < 120) {
            return empty();
        }

        double scale = w / 1080.0;
        int yStart = Math.max(0, (int) (h * 0.36));
        int yEnd = Math.min(h, (int) (h * 0.82));
        int xBorder = w / 10;
        int[] xHistogram = new int[w];

        for (int y = yStart; y < yEnd; y++) {
            for (int x = xBorder; x < w - xBorder; x++) {
                if (isAdaptivePieceColor(image.pixelAt(x, y))) {
                    xHistogram[x]++;
                }
            }
        }

        int windowWidth = Math.max(36, (int) (100 * scale));
        windowWidth = Math.min(windowWidth, w - 2 * xBorder);
        int windowSum = 0;
        int bestWindowSum = 0;
        int bestWindowStart = -1;
        for (int x = xBorder; x < w - xBorder; x++) {
            windowSum += xHistogram[x];
            if (x - windowWidth >= xBorder) {
                windowSum -= xHistogram[x - windowWidth];
            }
            if (windowSum > bestWindowSum) {
                bestWindowSum = windowSum;
                bestWindowStart = x - windowWidth + 1;
            }
        }

        int minimumPiecePixels = Math.max(24, (int) (40 * scale * scale));
        if (bestWindowStart < 0 || bestWindowSum < minimumPiecePixels) {
            return empty();
        }

        int pieceMinX = Math.max(xBorder, bestWindowStart);
        int pieceMaxX = Math.min(w - xBorder, pieceMinX + windowWidth);
        long pieceXSum = 0;
        int pieceCount = 0;
        int pieceYMax = 0;
        for (int y = yStart; y < yEnd; y++) {
            for (int x = pieceMinX; x < pieceMaxX; x++) {
                if (isAdaptivePieceColor(image.pixelAt(x, y))) {
                    pieceXSum += x;
                    pieceCount++;
                    pieceYMax = Math.max(pieceYMax, y);
                }
            }
        }
        if (pieceCount < minimumPiecePixels) {
            return empty();
        }

        int pieceX = (int) (pieceXSum / pieceCount);
        int pieceY = pieceYMax - Math.max(1, (int) (20 * scale));
        int pieceExclusion = Math.max(24, (int) (70 * scale));
        boolean targetOnRight = pieceX < w / 2;
        int boardSearchStart = targetOnRight
                ? Math.min(w - xBorder, pieceX + pieceExclusion)
                : xBorder;
        int boardSearchEnd = targetOnRight
                ? w - xBorder
                : Math.max(xBorder, pieceX - pieceExclusion);
        if (boardSearchEnd - boardSearchStart < Math.max(20, (int) (30 * scale))) {
            return empty();
        }

        int boardX = 0;
        int maxBoardY = Math.min(pieceY - Math.max(6, (int) (8 * scale)),
                (int) (h * 0.74));
        int requiredRun = Math.max(10, (int) (14 * scale));
        int allowedGap = Math.max(1, (int) (3 * scale));
        for (int y = Math.max(h / 4, 1); y < maxBoardY && boardX == 0; y++) {
            int background = averageColor(image.pixelAt(1, y), image.pixelAt(w - 2, y));
            int runStart = -1;
            int lastDifferent = -1;
            int bestStart = -1;
            int bestEnd = -1;
            for (int x = boardSearchStart; x < boardSearchEnd; x++) {
                boolean different = colorDistance(image.pixelAt(x, y), background) > 24;
                if (different) {
                    if (runStart < 0) {
                        runStart = x;
                    }
                    lastDifferent = x;
                } else if (runStart >= 0 && x - lastDifferent > allowedGap) {
                    if (lastDifferent - runStart + 1 > bestEnd - bestStart + 1) {
                        bestStart = runStart;
                        bestEnd = lastDifferent;
                    }
                    runStart = -1;
                    lastDifferent = -1;
                }
            }
            if (runStart >= 0 && lastDifferent - runStart + 1 > bestEnd - bestStart + 1) {
                bestStart = runStart;
                bestEnd = lastDifferent;
            }
            int bestLength = bestEnd - bestStart + 1;
            if (bestLength >= requiredRun && bestLength < w / 2) {
                boardX = (bestStart + bestEnd) / 2;
            }
        }

        if (boardX == 0) {
            return empty();
        }
        int boardY = (int) Math.round(
                pieceY - Math.abs(boardX - pieceX) * Math.sqrt(3.0) / 3.0);
        if (boardY <= 0 || boardY >= h) {
            return empty();
        }
        return new Detection(pieceX, pieceY, boardX, boardY);
    }

    static int pressDurationMs(double distance, double coefficient, int intercept, int jitter) {
        int calculated = (int) (distance * coefficient + intercept) + jitter;
        return Math.min(1800, Math.max(200, calculated));
    }

    /** Exact distance formula recovered from the supplied Windows executable. */
    static int windowsPressDurationMs(double distance, double coefficient,
                                      int intercept, int jitter) {
        return Math.max(100, (int) (distance * coefficient + intercept) + jitter);
    }

    /** wechat_jump.py / curves variant: Euclidean distance times a device coefficient. */
    static int classicPressDurationMs(double normalizedEuclideanDistance,
                                      double coefficient, int intercept) {
        int calculated = (int) (normalizedEuclideanDistance * coefficient) + intercept;
        return Math.min(1800, Math.max(200, calculated));
    }

    /** Exact press-time relationship from wechat_jump_auto_slim.py. */
    static int slimPressDurationMs(int horizontalPixels, int screenshotWidth) {
        int press = (int) Math.round(1700.0 * Math.abs(horizontalPixels)
                / Math.max(1, screenshotWidth));
        return press == 0 ? 0 : Math.max(200, press);
    }

    /** Exact JUMP_RATIO relationship from burningcl/wechat_jump_hack. */
    static int burningclPressDurationMs(double euclideanPixels, int screenshotWidth) {
        int press = (int) Math.round(euclideanPixels * 1.390 * 1080.0
                / Math.max(1, screenshotWidth));
        return Math.max(100, press);
    }

    /** Least-squares prediction used by wechat_jump_auto_ai.py after collecting samples. */
    static int aiRegressionPressDurationMs(double targetDistance, double[] distances,
                                           int[] pressTimes, int count, int fallback) {
        if (count < 2) {
            return fallback;
        }
        double sumX = 0;
        double sumY = 0;
        double sumXX = 0;
        double sumXY = 0;
        for (int i = 0; i < count; i++) {
            sumX += distances[i];
            sumY += pressTimes[i];
            sumXX += distances[i] * distances[i];
            sumXY += distances[i] * pressTimes[i];
        }
        double denominator = count * sumXX - sumX * sumX;
        if (Math.abs(denominator) < 0.000001) {
            return fallback;
        }
        double slope = (count * sumXY - sumX * sumY) / denominator;
        double intercept = (sumY - slope * sumX) / count;
        if (!Double.isFinite(slope) || !Double.isFinite(intercept) || slope <= 0) {
            return fallback;
        }
        return Math.min(1800, Math.max(200, (int) Math.round(slope * targetDistance + intercept)));
    }

    static double normalizeDistanceForDisplay(double screenshotDistance,
                                              int screenshotWidth, int displayWidth) {
        return screenshotDistance * Math.max(1, displayWidth)
                / (double) Math.max(1, screenshotWidth);
    }

    /** Direct port of the stable ADB version's nonlinear kinematics equation. */
    static int upstreamPressDurationMs(Detection detection, int densityDpi,
                                       double pressCoefficient) {
        int basePress = nonlinearPressDurationMs(
                detection.euclideanDistance(), densityDpi, pressCoefficient);
        return Math.max(1, basePress + detection.deltaPieceY);
    }

    /** Modified build: corrected horizontal geometry plus upstream nonlinear kinematics. */
    static int modifiedPressDurationMs(double normalizedDistance, int densityDpi,
                                       double pressCoefficient, int intercept) {
        int nonlinear = nonlinearPressDurationMs(
                normalizedDistance, densityDpi, pressCoefficient);
        return Math.min(1800, Math.max(200, nonlinear + intercept));
    }

    private static int nonlinearPressDurationMs(double distance, int densityDpi,
                                                double pressCoefficient) {
        double headDiameter = Math.max(1.0, densityDpi / 8.0);
        double pixelToActualScale = 0.945 * 2.0 / headDiameter;
        double actualDistance = distance * pixelToActualScale * (Math.sqrt(6.0) / 2.0);
        double discriminant = 945.0 * 945.0 + 4.0 * 105.0 * 36.0 * actualDistance;
        double pressTime = (-945.0 + Math.sqrt(discriminant)) / (2.0 * 105.0) * 1000.0;
        pressTime *= pressCoefficient;
        return Math.max(200, (int) pressTime);
    }

    static double[] rgbToHsv(int r, int g, int b) {
        int max = Math.max(r, Math.max(g, b));
        int min = Math.min(r, Math.min(g, b));
        int delta = max - min;
        double h;
        if (delta == 0) {
            h = 0;
        } else if (max == r) {
            h = 60.0 * (((g - b) / (double) delta) % 6.0);
        } else if (max == g) {
            h = 60.0 * (((b - r) / (double) delta) + 2.0);
        } else {
            h = 60.0 * (((r - g) / (double) delta) + 4.0);
        }
        if (h < 0) {
            h += 360.0;
        }
        double s = max == 0 ? 0 : delta / (double) max;
        return new double[]{h, s, max / 255.0};
    }

    static int hsvToRgb(double h, double s, double v) {
        double c = v * s;
        double x = c * (1 - Math.abs((h / 60.0) % 2 - 1));
        double m = v - c;
        double rp;
        double gp;
        double bp;
        if (h < 60) {
            rp = c; gp = x; bp = 0;
        } else if (h < 120) {
            rp = x; gp = c; bp = 0;
        } else if (h < 180) {
            rp = 0; gp = c; bp = x;
        } else if (h < 240) {
            rp = 0; gp = x; bp = c;
        } else if (h < 300) {
            rp = x; gp = 0; bp = c;
        } else {
            rp = c; gp = 0; bp = x;
        }
        return argb((int) ((rp + m) * 255),
                (int) ((gp + m) * 255), (int) ((bp + m) * 255));
    }

    private static Detection empty() {
        return new Detection(0, 0, 0, 0);
    }

    private static int argb(int red, int green, int blue) {
        return 0xff000000 | ((red & 0xff) << 16) | ((green & 0xff) << 8) | (blue & 0xff);
    }

    private static int red(int color) { return (color >>> 16) & 0xff; }
    private static int green(int color) { return (color >>> 8) & 0xff; }
    private static int blue(int color) { return color & 0xff; }

    private static boolean isAdaptivePieceColor(int color) {
        int r = red(color);
        int g = green(color);
        int b = blue(color);
        return r >= 32 && r <= 105
                && g >= 32 && g <= 105
                && b >= 68 && b <= 175
                && b - r >= 20
                && b - g >= 16
                && Math.abs(r - g) <= 32;
    }

    private static boolean matchesPiece(int color, boolean relaxed) {
        if (relaxed) {
            return isAdaptivePieceColor(color);
        }
        int r = red(color);
        int g = green(color);
        int b = blue(color);
        // Stable + slim ADB ranges combined; still narrow enough to reject platforms.
        return r > 40 && r < 65 && g > 40 && g < 65 && b > 80 && b < 110;
    }

    private static boolean isPlausible(Detection detection, int w, int h) {
        if (detection == null || !detection.isValid() || w >= h) {
            return false;
        }
        int horizontal = Math.abs(detection.boardX - detection.pieceX);
        if (horizontal < w * 0.11 || horizontal > w * 0.82) {
            return false;
        }
        if (detection.pieceX < w / 2 && detection.boardX <= w / 2) {
            return false;
        }
        if (detection.pieceX >= w / 2 && detection.boardX >= w / 2) {
            return false;
        }
        return detection.pieceY > h * 0.30
                && detection.pieceY < h * 0.86
                && detection.boardY > h * 0.15
                && detection.boardY < detection.pieceY;
    }

    private static int averageColor(int first, int second) {
        return argb((red(first) + red(second)) / 2,
                (green(first) + green(second)) / 2,
                (blue(first) + blue(second)) / 2);
    }

    private static boolean matchesRgb(int color, int targetR, int targetG, int targetB,
                                      int tolerance) {
        return Math.abs(red(color) - targetR) <= tolerance
                && Math.abs(green(color) - targetG) <= tolerance
                && Math.abs(blue(color) - targetB) <= tolerance;
    }

    private static int colorDistance(int first, int second) {
        return Math.abs(red(first) - red(second))
                + Math.abs(green(first) - green(second))
                + Math.abs(blue(first) - blue(second));
    }
}
