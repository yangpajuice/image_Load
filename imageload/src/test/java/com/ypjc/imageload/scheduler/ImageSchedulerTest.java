package com.ypjc.imageload.scheduler;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.ypjc.imageload.item.PostImageItem;
import com.ypjc.imageload.item.SteamKeyItem;
import com.ypjc.imageload.scheduler.ImageDownloader.UnusableImageException;
import com.ypjc.imageload.service.DbService;
import com.ypjc.imageload.service.OcrService;

/** Tests without network, DB or tesseract / 네트워크, DB, tesseract 없이 검증 */
class ImageSchedulerTest {
	private static final PostImageItem FIRST = new PostImageItem("INDIEGAME", 1, 1, "https://img.example.com/1");
	private static final PostImageItem SECOND = new PostImageItem("INDIEGAME", 1, 2, "https://img.example.com/2");

	private final DbService dbService = mock(DbService.class);
	private final OcrService ocrService = mock(OcrService.class);
	private final ImageScheduler.ImageFetcher fetcher = mock(ImageScheduler.ImageFetcher.class);
	private final ImageScheduler scheduler = new ImageScheduler(dbService, ocrService, fetcher, 0,
			Clock.fixed(Instant.parse("2026-12-23T03:00:00Z"), ZoneOffset.UTC));

	@BeforeEach
	void setUp() throws Exception {
		when(ocrService.isReady()).thenReturn(true);
		when(ocrService.readText(any())).thenReturn("text");
		when(ocrService.readKeyText(any())).thenReturn("");
		when(dbService.findUncheckedImages(anyInt())).thenReturn(List.of(FIRST, SECOND));
		when(dbService.saveImageText(any(), any())).thenReturn(true);
		when(fetcher.fetch(any())).thenReturn(new ImageDownloader.Image(new byte[1], 1));
	}

	@Test
	void savesTextOfEveryImage() {
		scheduler.readImages();

		verify(dbService).saveImageText(FIRST, "text");
		verify(dbService).saveImageText(SECOND, "text");
	}

	@Test
	void savesKeysFoundInTheText() throws Exception {
		when(ocrService.readKeyText(any())).thenReturn("KEY AAAA1\u2014BBBB2-CCCC3").thenReturn("");
		when(dbService.insertSteamKey(any())).thenReturn(DbService.SAVE_INSERTED);
		scheduler.readImages();

		ArgumentCaptor<SteamKeyItem> saved = ArgumentCaptor.forClass(SteamKeyItem.class);
		verify(dbService, times(1)).insertSteamKey(saved.capture());
		assertEquals("DC", saved.getValue().getTypeId());
		assertEquals("AAAA1-BBBB2-CCCC3", saved.getValue().getSteamKey());
		assertEquals("https://m.dcinside.com/board/indiegame/1", saved.getValue().getUrl());
		// The normal reading is saved as text / 글자로는 일반 읽기 결과를 저장
		verify(dbService).saveImageText(FIRST, "text");
	}

	@Test
	void imageStaysUncheckedWhenItsKeyWasNotSaved() throws Exception {
		when(ocrService.readKeyText(any())).thenReturn("AAAA1-BBBB2-CCCC3").thenReturn("");
		when(dbService.insertSteamKey(any())).thenReturn(DbService.SAVE_FAILED);
		scheduler.readImages();

		verify(dbService, never()).saveImageText(eq(FIRST), any());
		verify(dbService).saveImageText(SECOND, "text");
	}

	@Test
	void nothingIsRequestedWithoutOcr() throws Exception {
		when(ocrService.isReady()).thenReturn(false);
		scheduler.readImages();

		verify(fetcher, never()).fetch(any());
		verify(dbService, never()).saveImageText(any(), any());
	}

	@Test
	void unusableImageIsSkippedAtOnceAndOthersContinue() throws Exception {
		when(fetcher.fetch(FIRST.imageUrl())).thenThrow(new UnusableImageException("HTTP 404"));
		scheduler.readImages();

		verify(dbService).saveImageText(FIRST, null);
		verify(dbService).saveImageText(SECOND, "text");
	}

	@Test
	void otherFailuresAreRetriedBeforeGivingUp() throws Exception {
		when(fetcher.fetch(FIRST.imageUrl())).thenThrow(new IOException("timeout"));
		for (int i = 1; i < ImageScheduler.MAX_ATTEMPTS; i++) {
			scheduler.readImages();
		}
		verify(dbService, never()).saveImageText(FIRST, null);

		scheduler.readImages();
		verify(dbService).saveImageText(FIRST, null);
	}

	@Test
	void stopsAndPausesOn429() throws Exception {
		when(fetcher.fetch(FIRST.imageUrl())).thenThrow(new RateLimitedException(FIRST.imageUrl(), Duration.ZERO));
		scheduler.readImages();
		scheduler.readImages();

		verify(fetcher, times(1)).fetch(any());
		verify(dbService, never()).saveImageText(any(), any());
	}

	// IP addresses only, so no DNS is needed / DNS가 필요 없도록 IP 주소만 사용
	@Test
	void onlyPublicHttpAddressesAreAllowed() {
		for (String url : List.of("http://127.0.0.1/a", "http://10.0.0.1/a", "http://172.16.0.1/a", "http://192.168.0.1/a",
				"http://169.254.169.254/latest", "http://100.64.0.1/a", "http://0.0.0.0/a", "http://[::1]/a", "http://[fd00::1]/a",
				"http://[::ffff:127.0.0.1]/a", "ftp://8.8.8.8/a", "file:///etc/passwd", "not a url")) {
			assertThrows(UnusableImageException.class, () -> ImageDownloader.checkTarget(url), url);
		}
		assertDoesNotThrow(() -> ImageDownloader.checkTarget("https://8.8.8.8/a"));
	}

	@Test
	void onlyStillImagesAreAccepted() throws Exception {
		assertDoesNotThrow(() -> ImageDownloader.checkImage(image("png")));
		assertDoesNotThrow(() -> ImageDownloader.checkImage(image("jpg")));
		assertDoesNotThrow(() -> ImageDownloader.checkImage(webp(0, 100)));

		assertThrows(UnusableImageException.class, () -> ImageDownloader.checkImage(image("gif")));
		assertThrows(UnusableImageException.class, () -> ImageDownloader.checkImage(webp(0x02, 100))); // animated / 움직임
		assertThrows(UnusableImageException.class, () -> ImageDownloader.checkImage(webp(0, 10_000))); // 100M pixels / 1억 픽셀
		assertThrows(UnusableImageException.class, () -> ImageDownloader.checkImage("<html></html>".getBytes()));
		assertThrows(UnusableImageException.class, () -> ImageDownloader.checkImage(new byte[0]));
	}

	@Test
	void parsesRetryAfter() {
		assertEquals(Duration.ofSeconds(120), ImageDownloader.parseRetryAfter("120"));
		assertEquals(Duration.ofDays(1), ImageDownloader.parseRetryAfter("999999999"));
		assertEquals(Duration.ZERO, ImageDownloader.parseRetryAfter(null));
		assertEquals(Duration.ZERO, ImageDownloader.parseRetryAfter("Wed, 23 Dec 2026 03:00:00 GMT"));
	}

	@Test
	void extractsKeysOnceAndIgnoresUrlsAndLongerTokens() {
		assertEquals(List.of("AAAA1-BBBB2-CCCC3", "AAAA1-BBBB2-CCCC3-DDDD4-EEEE5"), SteamKeyExtractor.extract(
				"aaaa1-bbbb2-cccc3 AAAA1-BBBB2-CCCC3 AAAA1-BBBB2-CCCC3-DDDD4-EEEE5"));
		assertEquals(List.of(), SteamKeyExtractor.extract("https://example.com/AAAA1-BBBB2-CCCC3 XAAAA1-BBBB2-CCCC3"));
	}

	private static byte[] image(String format) throws IOException {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		ImageIO.write(new BufferedImage(20, 10, BufferedImage.TYPE_INT_RGB), format, out);
		return out.toByteArray();
	}

	/** Header of an extended WebP / 확장 WebP 헤더 */
	private static byte[] webp(int flags, int size) {
		byte[] data = new byte[30];
		System.arraycopy("RIFF....WEBPVP8X".getBytes(), 0, data, 0, 16);
		data[20] = (byte) flags;
		for (int offset : new int[] {24, 27}) {
			data[offset] = (byte) (size - 1);
			data[offset + 1] = (byte) ((size - 1) >> 8);
		}
		return data;
	}
}
