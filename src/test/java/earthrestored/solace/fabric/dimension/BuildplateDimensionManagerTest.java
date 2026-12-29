package earthrestored.solace.fabric.dimension;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;

class BuildplateDimensionManagerTest {

	private static byte[] createZip(String entryName, byte[] content) throws IOException {
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		try (ZipOutputStream zipOut = new ZipOutputStream(output)) {
			zipOut.putNextEntry(new ZipEntry(entryName));
			zipOut.write(content);
			zipOut.closeEntry();
		}
		return output.toByteArray();
	}

	@Test
	void extractWorldZipSafely_AllowsOnlyRegionAndEntityMcaFiles(@TempDir Path tempDir) throws IOException {
		File dimDir = tempDir.toFile();
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		try (ZipOutputStream zipOut = new ZipOutputStream(output)) {
			zipOut.putNextEntry(new ZipEntry("region/r.0.0.mca"));
			zipOut.write("region-bytes".getBytes(StandardCharsets.UTF_8));
			zipOut.closeEntry();

			zipOut.putNextEntry(new ZipEntry("../escaped.txt"));
			zipOut.write("evil".getBytes(StandardCharsets.UTF_8));
			zipOut.closeEntry();

			zipOut.putNextEntry(new ZipEntry("datapacks/evil/data/minecraft/tags/functions/load.json"));
			zipOut.write("{}".getBytes(StandardCharsets.UTF_8));
			zipOut.closeEntry();
		}

		BuildplateDimensionManager.extractWorldZipSafely(output.toByteArray(), dimDir, 1024 * 1024, 32);

		assertTrue(new File(dimDir, "region/r.0.0.mca").exists());
		assertFalse(new File(dimDir.getParentFile(), "escaped.txt").exists());
		assertFalse(new File(dimDir, "datapacks/evil/data/minecraft/tags/functions/load.json").exists());
	}

	@Test
	void extractWorldZipSafely_RejectsArchivesExceedingSizeLimit(@TempDir Path tempDir) throws IOException {
		byte[] zipData = createZip("region/r.0.0.mca", new byte[2048]);
		assertThrows(IOException.class, () ->
				BuildplateDimensionManager.extractWorldZipSafely(zipData, tempDir.toFile(), 1024, 32));
	}
}
