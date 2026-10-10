/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.wms.wms_1_1_1;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import java.awt.image.BufferedImage;
import java.awt.image.DataBuffer;
import java.awt.image.Raster;
import java.io.ByteArrayInputStream;
import java.io.File;
import javax.imageio.ImageIO;
import org.geoserver.catalog.Catalog;
import org.geoserver.catalog.CatalogBuilder;
import org.geoserver.catalog.CoverageInfo;
import org.geoserver.catalog.CoverageStoreInfo;
import org.geoserver.catalog.LayerInfo;
import org.geoserver.data.test.SystemTestData;
import org.geoserver.wms.WMSTestSupport;
import org.geotools.coverage.grid.GridCoverage2D;
import org.geotools.coverage.grid.GridCoverageFactory;
import org.geotools.gce.geotiff.GeoTiffWriter;
import org.geotools.geometry.jts.ReferencedEnvelope;
import org.geotools.referencing.crs.DefaultGeographicCRS;
import org.junit.Test;
import org.springframework.mock.web.MockHttpServletResponse;

/** Exercises GeoTools raster styling and GeoServer encoding through a real WMS request. */
public class UshortGetMapIntegrationTest extends WMSTestSupport {
    private static final String LAYER = "ushort_native_range";
    private static final int[] SAMPLES = {0, 127, 255, 256, 32767, 32768, 65534, 65535};
    private static final int HEIGHT = 4;

    @Override
    protected void onSetUp(SystemTestData testData) throws Exception {
        super.onSetUp(testData);
        BufferedImage image = new BufferedImage(SAMPLES.length, HEIGHT, BufferedImage.TYPE_USHORT_GRAY);
        for (int y = 0; y < HEIGHT; y++) {
            for (int x = 0; x < SAMPLES.length; x++) {
                image.getRaster().setSample(x, y, 0, SAMPLES[x]);
            }
        }
        File file = new File(testData.getDataDirectoryRoot(), LAYER + ".tif");
        GridCoverage2D coverage = new GridCoverageFactory()
                .create(LAYER, image, new ReferencedEnvelope(0, SAMPLES.length, 0, HEIGHT, DefaultGeographicCRS.WGS84));
        GeoTiffWriter writer = new GeoTiffWriter(file);
        try {
            writer.write(coverage);
        } finally {
            writer.dispose();
            coverage.dispose(true);
        }

        Catalog catalog = getCatalog();
        CatalogBuilder builder = new CatalogBuilder(catalog);
        CoverageStoreInfo store = builder.buildCoverageStore(LAYER);
        store.setWorkspace(catalog.getWorkspaceByName("sf"));
        store.setType("GeoTIFF");
        store.setURL(file.toURI().toString());
        catalog.add(store);
        builder.setStore(store);
        CoverageInfo info = builder.buildCoverage();
        catalog.add(info);
        LayerInfo layer = builder.buildLayer(info);
        layer.setDefaultStyle(catalog.getStyleByName("raster"));
        catalog.add(layer);
    }

    @Test
    public void geotiffPreservesNativeUshortSamples() throws Exception {
        MockHttpServletResponse response = getAsServletResponse("wms?service=WMS&version=1.1.1&request=GetMap"
                + "&layers=sf:" + LAYER
                + "&styles=&srs=EPSG:4326&bbox=0,0,8,4&width=8&height=4"
                + "&format=image/geotiff&transparent=false");
        assertEquals(200, response.getStatus());
        assertEquals("image/geotiff", response.getContentType());
        BufferedImage result = ImageIO.read(new ByteArrayInputStream(getBinary(response)));
        assertNotNull(result);
        assertEquals(SAMPLES.length, result.getWidth());
        assertEquals(HEIGHT, result.getHeight());
        Raster raster = result.getRaster();
        assertEquals(DataBuffer.TYPE_USHORT, raster.getSampleModel().getDataType());
        for (int y = 0; y < HEIGHT; y++) {
            for (int x = 0; x < SAMPLES.length; x++) {
                assertEquals("sample at " + x + "," + y, SAMPLES[x], raster.getSample(x, y, 0));
            }
        }
    }
}
