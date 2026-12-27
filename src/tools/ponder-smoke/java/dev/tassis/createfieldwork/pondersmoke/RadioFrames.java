package dev.tassis.createfieldwork.pondersmoke;

import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;

import java.io.IOException;
import java.nio.file.Files;

/** Client ticks can run in batches without a render. Inspect the completed framebuffer
 * at the fixed overhead camera, and retain the first blank frame even on recovery. */
final class RadioFrames {
    private final String name;
    private final String expected;
    private final boolean closeUp;
    private int count, matches, blanks, consecutiveBlanks, longestBlank, firstBlankTick, recoveredTick;
    private int firstMatchTick;
    private String prior;
    String last;
    IOException failure;

    RadioFrames(String name, String state, boolean closeUp, boolean removed) throws IOException {
        this.name = name;
        this.closeUp = closeUp;
        var folder = ScribingScreenChecks.folder().resolve("radio");
        Files.deleteIfExists(folder.resolve("blank-" + name + ".png"));
        Files.deleteIfExists(folder.resolve(name + ".png"));
        // Marker A, marker B, then the lamps for A, B and WORLD.
        expected = closeUp ? "lectern" : "" + state.charAt(0) + (removed ? '-' : state.charAt(4))
            + state.charAt(1) + state.charAt(5) + state.charAt(9);
    }

    void reset() { matches = 0; }
    boolean ready() { return matches >= 3; }

    void sample(Minecraft client, int tick, int stable) {
        if (failure != null) return;
        try (var image = Screenshot.takeScreenshot(client.getMainRenderTarget())) {
            count++;
            last = closeUp ? "lectern" : read(image);
            if (!last.equals(prior)) {
                System.out.println("RADIO FRAME " + name + " frame=" + count + " tick=" + tick
                    + " pixels=" + last + " expected=" + expected + " stable=" + stable);
                prior = last;
            }
            if (last.contains("?")) {
                if (++blanks == 1) {
                    firstBlankTick = tick;
                    save(image, "blank-" + name);
                }
                longestBlank = Math.max(longestBlank, ++consecutiveBlanks);
            } else {
                if (consecutiveBlanks > 0) recoveredTick = tick;
                consecutiveBlanks = 0;
            }
            if (stable == 0 || !last.equals(expected)) {
                matches = 0;
            } else {
                if (++matches == 1) firstMatchTick = tick;
                if (matches == 3) save(image, name);
            }
        } catch (IOException error) {
            failure = error;
        }
    }

    JsonObject finish() {
        System.out.println("RADIO RENDER " + name + " frames=" + count + " blanks=" + blanks
            + " longest=" + longestBlank + " firstTick=" + firstBlankTick + " restoredTick=" + recoveredTick
            + " matchTick=" + firstMatchTick);
        var result = new JsonObject();
        result.addProperty("step", name);
        result.addProperty("sampled", count);
        result.addProperty("pixelsChecked", !closeUp);
        result.addProperty("blankFrames", blanks);
        result.addProperty("longestBlank", longestBlank);
        result.addProperty("matchTick", firstMatchTick);
        return result;
    }

    private static void save(NativeImage image, String file) throws IOException {
        var folder = ScribingScreenChecks.folder().resolve("radio");
        Files.createDirectories(folder);
        image.writeToFile(folder.resolve(file + ".png").toFile());
    }

    // Sample small regions in 854x480 reference coordinates. Ignore sky, grey
    // platform and outlines. A missing lamp has no brown or amber face at all.
    private static String read(NativeImage image) {
        return "" + region(image, 448, 116, true) + region(image, 448, 240, true)
            + region(image, 524, 116, false) + region(image, 524, 240, false)
            + region(image, 524, 363, false);
    }

    private static char region(NativeImage image, int x, int y, boolean marker) {
        double scale = image.getHeight() / 480.0;
        int lit = 0, unlit = 0, orange = 0;
        for (int i = -12; i < 12; i++) {
            for (int j = -12; j < 12; j++) {
                int pixel = image.getPixelRGBA(image.getWidth() / 2 + (int) Math.round((x + i - 427) * scale),
                    (int) Math.round((y + j) * scale));
                int red = pixel & 255;
                int green = (pixel >> 8) & 255;
                int blue = (pixel >> 16) & 255;
                if (marker) {
                    if (red > 135 && red > 1.85 * green && blue > 30) lit++;
                    if (red > 110 && red < 1.85 * green && red - blue > 58) unlit++;
                    if (red > 120 && green > 40 && blue < 24) orange++;
                } else {
                    if (red > 195 && green > 118 && blue < 200) lit++;
                    if (red - blue > 40) unlit++;
                }
            }
        }
        if (lit > 110) return '1';
        if (unlit > 110) return '0';
        if (orange > 110) return '-';
        return '?';
    }
}
