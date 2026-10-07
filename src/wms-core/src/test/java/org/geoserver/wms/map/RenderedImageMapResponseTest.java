/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.wms.map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

import java.awt.Transparency;
import java.awt.color.ColorSpace;
import java.awt.image.BufferedImage;
import java.awt.image.ColorModel;
import java.awt.image.ComponentColorModel;
import java.awt.image.DataBuffer;
import java.awt.image.IndexColorModel;
import java.awt.image.Raster;
import java.awt.image.RenderedImage;
import java.awt.image.WritableRaster;
import java.io.OutputStream;
import java.util.Collections;
import org.eclipse.imagen.TiledImage;
import org.geoserver.wms.GetMapRequest;
import org.geoserver.wms.MapProducerCapabilities;
import org.geoserver.wms.WMS;
import org.geoserver.wms.WMSMapContent;
import org.junit.Test;

/** Checks displayed colors and alpha, as well as preservation of unpaletted 16-bit samples. */
public class RenderedImageMapResponseTest {
    private final RenderedImageMapResponse response = new RenderedImageMapResponse((WMS) null) {
        @Override
        public void formatImageOutputStream(RenderedImage image, OutputStream out, WMSMapContent map) {}

        @Override
        public MapProducerCapabilities getCapabilities(String format) {
            return null;
        }
    };

    private WMSMapContent map(IndexColorModel palette) {
        GetMapRequest request = new GetMapRequest();
        request.setFormat("image/png8");
        request.setFormatOptions(Collections.emptyMap());
        WMSMapContent map = new WMSMapContent(request);
        map.setPalette(palette);
        return map;
    }

    private BufferedImage ushortImage(boolean rgb, boolean premultiplied) {
        ColorSpace space = ColorSpace.getInstance(rgb ? ColorSpace.CS_sRGB : ColorSpace.CS_GRAY);
        ComponentColorModel cm =
                new ComponentColorModel(space, true, premultiplied, Transparency.TRANSLUCENT, DataBuffer.TYPE_USHORT);
        WritableRaster raster = cm.createCompatibleWritableRaster(24, 1);
        int[] colors = {10000, 20000, 32768, 40000, 50000, 10000};
        int[] alphas = {65535, 65535, 65535, 32768, 0, 65535};
        for (int x = 0; x < 24; x++) {
            for (int band = 0; band < space.getNumComponents(); band++) {
                int value = colors[x / 4] + band * 1000;
                if (premultiplied) value = (int) Math.round(value * (alphas[x / 4] / 65535d));
                raster.setSample(x, 0, band, value);
            }
            raster.setSample(x, 0, space.getNumComponents(), alphas[x / 4]);
        }
        return new BufferedImage(cm, raster, premultiplied, null);
    }

    private void assertColors(BufferedImage source, RenderedImage result) {
        Raster data = result.getData();
        ColorModel cm = result.getColorModel();
        for (int x = 0; x < source.getWidth(); x++) {
            int expected = source.getRGB(x, 0);
            int actual = cm.getRGB(data.getDataElements(x, 0, null));
            assertEquals("alpha at x=" + x, expected >>> 24, actual >>> 24);
            if ((expected >>> 24) != 0) {
                assertEquals("color at x=" + x, expected, actual);
            }
        }
    }

    @Test
    public void ushortGrayAndRGBPreserveDisplayedColorsAndAlpha() {
        for (boolean rgb : new boolean[] {false, true}) {
            for (boolean premultiplied : new boolean[] {false, true}) {
                BufferedImage source = ushortImage(rgb, premultiplied);
                RenderedImage result = response.applyPalette(source, map(null), format -> true, true);
                assertColors(source, result);
            }
        }
    }

    @Test
    public void packedIntColorsAreNotStretchedOrLost() {
        BufferedImage source = new BufferedImage(16, 1, BufferedImage.TYPE_INT_ARGB);
        int[] colors = {0xff102030, 0xffc8a080, 0x80406080, 0x00000000};
        for (int x = 0; x < 16; x++) source.setRGB(x, 0, colors[x / 4]);
        assertColors(source, response.applyPalette(source, map(null), format -> true, true));
    }

    @Test
    public void userPaletteUsesHighBitsAndPreservesAlpha() {
        BufferedImage source = ushortImage(true, false);
        byte[] r = new byte[24], g = new byte[24], b = new byte[24], a = new byte[24];
        for (int x = 0; x < 24; x++) {
            int color = source.getRGB(x, 0);
            r[x] = (byte) (color >>> 16);
            g[x] = (byte) (color >>> 8);
            b[x] = (byte) color;
            a[x] = (byte) (color >>> 24);
        }
        IndexColorModel palette = new IndexColorModel(8, 24, r, g, b, a);
        assertColors(source, response.applyPalette(source, map(palette), format -> false, true));
    }

    @Test
    public void unpalettedOutputKeepsUshortSamples() {
        BufferedImage source = ushortImage(true, false);
        RenderedImage result = response.applyPalette(source, map(null), format -> false, true);
        assertSame(source, result);
        assertEquals(DataBuffer.TYPE_USHORT, result.getSampleModel().getDataType());
        assertEquals(32768, result.getData().getSample(8, 0, 0));
    }

    @Test
    public void translatedTilesPreserveColorsAndCoordinates() {
        BufferedImage source = ushortImage(true, false);
        TiledImage tiled = new TiledImage(
                -2, 3, 24, 1, -2, 3, source.getSampleModel().createCompatibleSampleModel(4, 1), source.getColorModel());
        tiled.setData(source.getData().createTranslatedChild(-2, 3));
        RenderedImage result = response.applyPalette(tiled, map(null), format -> true, true);
        assertEquals(-2, result.getMinX());
        assertEquals(3, result.getMinY());
        Raster data = result.getData();
        for (int x = 0; x < source.getWidth(); x++) {
            int actual = result.getColorModel().getRGB(data.getDataElements(x - 2, 3, null));
            int expected = source.getRGB(x, 0);
            assertEquals(expected >>> 24, actual >>> 24);
            if ((expected >>> 24) != 0) assertEquals(expected, actual);
        }
        tiled.dispose();
    }

    @Test
    public void signedShortColorModelPreservesDisplayedColors() {
        ComponentColorModel cm = new ComponentColorModel(
                ColorSpace.getInstance(ColorSpace.CS_sRGB),
                true,
                false,
                Transparency.TRANSLUCENT,
                DataBuffer.TYPE_SHORT);
        WritableRaster raster = cm.createCompatibleWritableRaster(16, 1);
        int[] values = {0, 10000, 20000, 32767};
        for (int x = 0; x < 16; x++) {
            for (int band = 0; band < 3; band++) raster.setSample(x, 0, band, values[x / 4]);
            raster.setSample(x, 0, 3, 32767);
        }
        BufferedImage source = new BufferedImage(cm, raster, false, null);
        assertColors(source, response.applyPalette(source, map(null), format -> true, true));
    }
}
