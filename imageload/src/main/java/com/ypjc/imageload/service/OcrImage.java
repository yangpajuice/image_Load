package com.ypjc.imageload.service;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

import javax.imageio.ImageIO;

/**
 * Makes an image easier to read for OCR: twice the size, in gray. Text in screenshots is usually too small.
 * 글자 인식이 쉽도록 이미지를 두 배로 키우고 회색조로 변환. 캡처 이미지의 글자는 대개 너무 작음.
 */
public final class OcrImage {
	private static final int SCALE = 2;
	// Larger pictures are not enlarged: it takes much memory and their text is big enough
	// 이보다 큰 그림은 키우지 않음: 메모리를 많이 쓰고 글자도 이미 충분히 큼
	static final long MAX_PIXELS = 4_000_000;

	private OcrImage() {
	}

	/**
	 * Enlarged gray PNG, or the same data if the image is large or Java cannot read it (WebP).
	 * 키운 회색조 PNG. 이미지가 크거나 자바가 읽을 수 없는 형식(WebP)이면 원본 그대로 반환.
	 *
	 * @param pixels width x height, checked before decoding / 디코딩 전에 확인한 가로 x 세로
	 */
	public static byte[] enlarge(byte[] data, long pixels) {
		if (pixels > MAX_PIXELS) {
			return data;
		}
		try {
			BufferedImage source = ImageIO.read(new ByteArrayInputStream(data));
			if (source == null) {
				return data;
			}
			int width = source.getWidth() * SCALE;
			int height = source.getHeight() * SCALE;
			BufferedImage result = new BufferedImage(width, height, BufferedImage.TYPE_BYTE_GRAY);
			Graphics2D g = result.createGraphics();
			try {
				g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
				// Transparent parts become white / 투명한 부분은 흰색으로
				g.setColor(Color.WHITE);
				g.fillRect(0, 0, width, height);
				g.drawImage(source, 0, 0, width, height, null);
			} finally {
				g.dispose();
			}
			ByteArrayOutputStream out = new ByteArrayOutputStream();
			ImageIO.write(result, "png", out);
			return out.toByteArray();
		} catch (IOException | RuntimeException e) {
			// Unusual format, e.g. CMYK JPEG: tesseract may still read it / CMYK JPEG 등 특이한 형식: tesseract는 읽을 수 있음
			return data;
		}
	}
}
