package com.ypjc.imageload.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;

class OcrServiceTest {
	@Test
	void missingProgramIsNotReady() throws Exception {
		assertFalse(new OcrService("no-such-program-for-test", "eng").isReady());
	}

	@Test
	void languageSettingIsChecked() {
		assertThrows(IllegalArgumentException.class, () -> new OcrService("tesseract", "eng --user-words x"));
	}

	@Test
	void smallImageIsEnlarged() throws Exception {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		ImageIO.write(new BufferedImage(30, 20, BufferedImage.TYPE_INT_ARGB), "png", out);
		byte[] data = out.toByteArray();

		BufferedImage result = ImageIO.read(new ByteArrayInputStream(OcrImage.enlarge(data, 600)));
		assertEquals(60, result.getWidth());
		assertEquals(40, result.getHeight());
		assertEquals(0xffffffff, result.getRGB(10, 10)); // transparent to white / 투명은 흰색으로

		// Large or unreadable images are left as they are / 크거나 읽을 수 없는 이미지는 그대로
		assertSame(data, OcrImage.enlarge(data, OcrImage.MAX_PIXELS + 1));
		byte[] unknown = {1, 2, 3};
		assertSame(unknown, OcrImage.enlarge(unknown, 1));
	}

	@Test
	void cleansText() {
		assertEquals("첫 줄\nAAAA1-BBBB2-CCCC3", OcrService.clean("  첫 \t줄 \n\n \nAAAA1-BBBB2-CCCC3\n\f"));
	}
}
