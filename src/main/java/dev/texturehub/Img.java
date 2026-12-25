package dev.texturehub;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

final class Img {
	private Img() {
	}

	static BufferedImage decode(byte[] data) throws IOException {
		BufferedImage img = ImageIO.read(new ByteArrayInputStream(data));
		if (img == null) {
			throw new IOException("Kein gueltiges PNG");
		}
		return img;
	}

	/**
	 * Verkleinert (bzw. uebernimmt) das erste Frame einer Textur auf size x size und gibt
	 * waagerechte Farb-Streifen {x, y, laenge, argb} zurueck. Das spart Zeichenaufrufe.
	 */
	static List<int[]> thumbRuns(BufferedImage img, int size) {
		int fw = img.getWidth();
		int fh = Math.min(img.getHeight(), fw); // animierte Texturen: nur das erste Frame
		int[] px = new int[size * size];
		for (int y = 0; y < size; y++) {
			for (int x = 0; x < size; x++) {
				int sx = (int) (((x * 2L + 1) * fw) / (size * 2L));
				int sy = (int) (((y * 2L + 1) * fh) / (size * 2L));
				sx = Math.min(sx, fw - 1);
				sy = Math.min(sy, fh - 1);
				px[y * size + x] = img.getRGB(sx, sy);
			}
		}
		List<int[]> runs = new ArrayList<>();
		for (int y = 0; y < size; y++) {
			int x = 0;
			while (x < size) {
				int c = px[y * size + x];
				if ((c >>> 24) == 0) {
					x++;
					continue;
				}
				int len = 1;
				while (x + len < size && px[y * size + x + len] == c) {
					len++;
				}
				runs.add(new int[] {x, y, len, c});
				x += len;
			}
		}
		return runs;
	}
}
