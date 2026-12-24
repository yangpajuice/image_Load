package com.ypjc.imageload.scheduler;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Iterator;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;

import org.jsoup.Connection;
import org.jsoup.HttpStatusException;
import org.jsoup.Jsoup;

/**
 * Downloads a post image. The address was written by a site user, so the target and the content are checked.
 * 글 이미지 다운로드. 주소는 사이트 이용자가 쓴 값이므로 접속 대상과 내용을 검증.
 */
final class ImageDownloader {
	// Mobile browser, same as the dc crawler / dc 크롤러와 같은 모바일 브라우저
	private static final String USER_AGENT = "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 "
			+ "(KHTML, like Gecko) Chrome/140.0.0.0 Mobile Safari/537.36";
	private static final int TIMEOUT_MS = 20_000;
	private static final int MAX_REDIRECTS = 3;
	static final int MAX_BYTES = 10 * 1024 * 1024;
	// A small file can hold a huge picture that uses up the memory / 작은 파일이라도 메모리를 다 쓸 만큼 큰 그림일 수 있음
	private static final long MAX_PIXELS = 40_000_000;

	/** @param pixels width x height / 가로 x 세로 */
	record Image(byte[] data, long pixels) {
	}

	/** The image can never be read, so trying again is useless / 다시 시도해도 읽을 수 없는 이미지 */
	static class UnusableImageException extends IOException {
		private static final long serialVersionUID = 1L;

		UnusableImageException(String message) {
			super(message);
		}
	}

	private ImageDownloader() {
	}

	/**
	 * @throws RateLimitedException when the site answers 429 / 사이트가 429로 응답한 경우
	 * @throws UnusableImageException when the image is gone or not allowed / 이미지가 없거나 허용되지 않는 경우
	 * @throws IOException on a failure that may pass / 일시적일 수 있는 실패
	 */
	static Image download(String imageUrl) throws IOException {
		String url = imageUrl;
		for (int i = 0; i <= MAX_REDIRECTS; i++) {
			checkTarget(url);
			// Redirects are followed here, so every target is checked / 모든 접속 대상을 검증하려고 리다이렉트를 직접 처리
			Connection.Response response = Jsoup.connect(url).userAgent(USER_AGENT).timeout(TIMEOUT_MS)
					.maxBodySize(MAX_BYTES + 1).followRedirects(false).ignoreContentType(true).ignoreHttpErrors(true)
					.execute();
			int status = response.statusCode();
			if (status == 429) {
				throw new RateLimitedException(url, parseRetryAfter(response.header("Retry-After")));
			}
			String location = response.header("Location");
			if (status >= 300 && status < 400 && location != null) {
				try {
					url = URI.create(url).resolve(location).toString();
				} catch (IllegalArgumentException e) {
					throw new UnusableImageException("Invalid redirect / 잘못된 리다이렉트");
				}
				continue;
			}
			if (status == 403 || status == 404 || status == 410) {
				throw new UnusableImageException("HTTP " + status);
			}
			if (status != 200) {
				throw new HttpStatusException("HTTP error fetching image", status, url);
			}
			byte[] data = response.bodyAsBytes();
			return new Image(data, checkImage(data));
		}
		throw new UnusableImageException("Too many redirects / 리다이렉트 과다");
	}

	/** Retry-After in seconds, at most one day; zero if missing or a date / 초 단위 Retry-After (최대 하루), 없거나 날짜 형식이면 0 */
	static Duration parseRetryAfter(String value) {
		if (value == null || !value.strip().matches("[0-9]{1,9}")) {
			return Duration.ZERO;
		}
		return Duration.ofSeconds(Math.min(Long.parseLong(value.strip()), 86_400));
	}

	/**
	 * Only http(s) to public addresses, so a post cannot make this server call internal systems (SSRF).
	 * 공인 주소로 가는 http(s)만 허용. 게시글이 이 서버를 통해 내부 시스템을 호출하지 못하게 함 (SSRF 방지).
	 */
	static void checkTarget(String url) throws IOException {
		URI uri;
		try {
			uri = URI.create(url);
		} catch (IllegalArgumentException e) {
			throw new UnusableImageException("Invalid URL / 잘못된 URL");
		}
		if (uri.getHost() == null || !("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))) {
			throw new UnusableImageException("Invalid URL / 잘못된 URL");
		}
		// Unknown host: IOException, may pass / 알 수 없는 호스트는 IOException (일시적일 수 있음)
		for (InetAddress address : InetAddress.getAllByName(uri.getHost())) {
			if (!isPublic(address)) {
				throw new UnusableImageException("Address not allowed / 허용되지 않는 주소");
			}
		}
	}

	private static boolean isPublic(InetAddress address) {
		byte[] b = address.getAddress();
		int first = b[0] & 0xff;
		int second = b[1] & 0xff;
		boolean special = (address instanceof Inet6Address)
				? (first & 0xfe) == 0xfc                                           // fc00::/7, private / 사설
				: first == 0 || first >= 240 || (first == 100 && (second & 0xc0) == 64); // reserved, 100.64.0.0/10 / 예약, 통신사 내부
		return !(special || address.isAnyLocalAddress() || address.isLoopbackAddress() || address.isLinkLocalAddress()
				|| address.isSiteLocalAddress() || address.isMulticastAddress());
	}

	/**
	 * Accept still JPEG, PNG and WebP only, judged by the content: dcinside addresses have no file extension.
	 * 정지 이미지인 JPEG, PNG, WebP만 허용. 디시 주소에는 확장자가 없으므로 내용으로 판단.
	 *
	 * @return width x height / 가로 x 세로
	 */
	static long checkImage(byte[] data) throws IOException {
		if (data.length > MAX_BYTES) {
			throw new UnusableImageException("Image too large / 이미지 용량 초과");
		}
		String head = new String(data, 0, Math.min(16, data.length), StandardCharsets.ISO_8859_1);
		long pixels;
		if (head.startsWith("\u00ff\u00d8\u00ff") || head.startsWith("\u0089PNG\r\n")) {
			pixels = pixels(data);
		} else if (head.startsWith("RIFF") && head.startsWith("WEBP", 8) && data.length >= 30) {
			// Extended WebP: bit 1 of the flags means animation / 확장 WebP: 플래그의 1번 비트가 움직이는 이미지
			if (head.startsWith("VP8X", 12) && (data[20] & 0x02) != 0) {
				throw new UnusableImageException("Animated image / 움직이는 이미지");
			}
			pixels = webpPixels(data, head.substring(12));
		} else {
			// GIF, web page and so on / GIF, 웹페이지 등
			throw new UnusableImageException("Not a JPEG, PNG or WebP image / JPEG, PNG, WebP 이미지가 아님");
		}
		if (pixels > MAX_PIXELS) {
			throw new UnusableImageException("Picture too large / 그림 크기 초과: " + pixels + " px");
		}
		return pixels;
	}

	/** Width x height from the header, without decoding / 디코딩하지 않고 헤더에서 읽은 가로 x 세로 */
	private static long pixels(byte[] data) throws IOException {
		try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(data))) {
			Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
			if (!readers.hasNext()) {
				throw new UnusableImageException("Broken image / 손상된 이미지");
			}
			ImageReader reader = readers.next();
			try {
				reader.setInput(in);
				return (long) reader.getWidth(0) * reader.getHeight(0);
			} finally {
				reader.dispose();
			}
		} catch (IOException | RuntimeException e) {
			throw new UnusableImageException("Broken image / 손상된 이미지");
		}
	}

	// Java has no WebP reader; sizes are at fixed positions / 자바에는 WebP 리더가 없으며, 크기는 고정 위치에 있음
	private static long webpPixels(byte[] d, String chunk) {
		if (chunk.startsWith("VP8X")) {
			return (1L + le(d, 24, 3)) * (1L + le(d, 27, 3));
		}
		if (chunk.startsWith("VP8L")) {
			int bits = le(d, 21, 4);
			return (1L + (bits & 0x3fff)) * (1L + ((bits >>> 14) & 0x3fff));
		}
		return (long) (le(d, 26, 2) & 0x3fff) * (le(d, 28, 2) & 0x3fff);
	}

	/** Little-endian number / 리틀 엔디언 숫자 */
	private static int le(byte[] d, int offset, int length) {
		int value = 0;
		for (int i = 0; i < length; i++) {
			value |= (d[offset + i] & 0xff) << (8 * i);
		}
		return value;
	}
}
