package com.ypjc.imageload.scheduler;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.ypjc.imageload.constants.CommonConstants;
import com.ypjc.imageload.item.PostImageItem;
import com.ypjc.imageload.item.SteamKeyItem;
import com.ypjc.imageload.service.DbService;
import com.ypjc.imageload.service.OcrImage;
import com.ypjc.imageload.service.OcrService;

/**
 * Downloads the images in TB_POST_IMAGE that were not checked yet (IMAGE_CHK 'N'), reads the text in them,
 * and saves it to IMAGE_STRING with IMAGE_CHK 'Y'. Steam keys in the text are saved to TB_STEAM_KEY.
 * TB_POST_IMAGE에서 아직 확인하지 않은(IMAGE_CHK 'N') 이미지를 내려받아 글자를 읽고,
 * IMAGE_STRING에 저장하면서 IMAGE_CHK를 'Y'로 바꿈. 글자 안의 스팀키는 TB_STEAM_KEY에 저장.
 */
@Component
public class ImageScheduler {
	private final Logger logger = LoggerFactory.getLogger(this.getClass());

	// Images per run / 한 번에 처리할 이미지 수
	static final int BATCH_SIZE = 20;
	// Give up after this many failures, so broken images do not block the others / 계속 실패하는 이미지가 나머지를 막지 않도록 포기하는 횟수
	static final int MAX_ATTEMPTS = 3;
	// Shortest pause after a 429 answer / 429 응답 후 쉬는 최소 시간
	static final Duration MIN_BACKOFF = Duration.ofMinutes(10);

	private final DbService dbService;
	private final OcrService ocrService;
	private final ImageFetcher fetcher;
	private final long requestGapMs;
	private final Clock clock;

	// Failures per image URL; removed when done / 이미지 URL별 실패 횟수, 끝나면 제거
	private final Map<String, Integer> failures = new HashMap<>();
	private Instant pausedUntil = Instant.MIN;

	/** Image request; replaced in tests / 이미지 요청. 테스트에서 교체 */
	@FunctionalInterface
	interface ImageFetcher {
		ImageDownloader.Image fetch(String url) throws IOException;
	}

	@Autowired
	ImageScheduler(DbService dbService, OcrService ocrService,
			@Value("${crawler.image.request-gap-ms:3000}") long requestGapMs) {
		this(dbService, ocrService, ImageDownloader::download, requestGapMs, Clock.systemUTC());
		if (requestGapMs < 1_000) {
			throw new IllegalArgumentException("crawler.image.request-gap-ms must be >= 1000 / 1000 이상이어야 함: " + requestGapMs);
		}
	}

	ImageScheduler(DbService dbService, OcrService ocrService, ImageFetcher fetcher, long requestGapMs, Clock clock) {
		this.dbService = dbService;
		this.ocrService = ocrService;
		this.fetcher = fetcher;
		this.requestGapMs = requestGapMs;
		this.clock = clock;
	}

	// Interval from crawler.image.interval-ms (default 10s), counted from the end of the last run
	// 실행 간격은 crawler.image.interval-ms (기본 10초), 앞 실행이 끝난 뒤부터 계산
	@Scheduled(initialDelay = 30_000, fixedDelayString = "${crawler.image.interval-ms:10000}")
	public void readImages() {
		if (clock.instant().isBefore(pausedUntil)) {
			return;
		}
		long start = System.nanoTime();
		int total = 0;
		int done = 0;
		try {
			if (!ocrService.isReady()) {
				return;
			}
			List<PostImageItem> images = dbService.findUncheckedImages(BATCH_SIZE);
			if (images.isEmpty()) {
				return;
			}
			total = images.size();
			logger.info("Images to read / 읽을 이미지: {}", total);
			for (PostImageItem image : images) {
				readImage(image);
				done++;
				Thread.sleep(requestGapMs);
			}
		} catch (RateLimitedException e) {
			// Images not read yet stay 'N' / 아직 읽지 않은 이미지는 'N'으로 남음
			Duration wait = e.retryAfter().compareTo(MIN_BACKOFF) > 0 ? e.retryAfter() : MIN_BACKOFF;
			pausedUntil = clock.instant().plus(wait);
			logger.warn("Too many image requests, pausing {} min / 이미지 요청 과다(429), {}분 쉼", wait.toMinutes(), wait.toMinutes());
		} catch (InterruptedException e) {
			// Keep the interrupt flag so shutdown is not blocked / 종료가 막히지 않도록 인터럽트 상태 유지
			Thread.currentThread().interrupt();
		} finally {
			// Also after a 429 or shutdown; runs without images are not logged
			// 429나 종료로 중단되어도 남김. 이미지가 없던 실행은 남기지 않음
			if (total > 0) {
				logger.info("Run finished / 실행 완료: {}/{} images, {} ms (pauses included / 대기 포함)", done, total, elapsedMs(start));
			}
		}
	}

	private void readImage(PostImageItem image) throws RateLimitedException, InterruptedException {
		String name = image.boardName() + "/" + image.id() + "#" + image.seq();
		// Start of the current step: download, then reading / 현재 단계의 시작 시각: 다운로드, 그다음 읽기
		long start = System.nanoTime();
		try {
			ImageDownloader.Image downloaded = fetcher.fetch(image.imageUrl());
			logger.info("Image downloaded / 이미지 다운로드: {} ({} bytes, {} ms)", name, downloaded.data().length, elapsedMs(start));

			start = System.nanoTime();
			Reading reading = read(downloaded);
			// Enlarging and both OCR passes, without the DB save / 확대와 글자 인식 2회, DB 저장은 제외
			long readMs = elapsedMs(start);
			String text = reading.text();
			// Keys first: if one is not saved, the image stays 'N' and is read again
			// 키를 먼저 저장: 저장하지 못하면 이미지가 'N'으로 남아 다시 읽음
			if (saveKeys(image, reading.keyText()) && dbService.saveImageText(image, text)) {
				failures.remove(image.imageUrl());
				logger.info("Image read / 이미지 읽음: {} ({} chars, {} ms)", name, text.length(), readMs);
			}
		} catch (RateLimitedException e) {
			throw e;
		} catch (IOException e) {
			int count = failures.merge(image.imageUrl(), 1, Integer::sum);
			boolean giveUp = e instanceof ImageDownloader.UnusableImageException || count >= MAX_ATTEMPTS;
			logger.warn("Failed to read image / 이미지 읽기 실패{}: {} ({} ms, {})", giveUp ? ", skipped / 건너뜀" : "", name,
					elapsedMs(start), e.toString());
			if (giveUp && dbService.saveImageText(image, null)) {
				// 'Y' without text: IMAGE_STRING is NULL / 글자 없이 'Y': IMAGE_STRING은 NULL
				failures.remove(image.imageUrl());
			}
		}
	}

	/** Milliseconds since a System.nanoTime() value / System.nanoTime() 값 이후 지난 밀리초 */
	private static long elapsedMs(long startNanos) {
		return Duration.ofNanos(System.nanoTime() - startNanos).toMillis();
	}

	/** Save the Steam keys in the text; false on a DB error / 글자 안의 스팀키 저장, DB 오류면 false */
	private boolean saveKeys(PostImageItem image, String text) {
		// OCR may read a hyphen as a longer dash / 글자 인식이 하이픈을 긴 줄표로 읽을 수 있음
		String normalized = text.replaceAll("[\u2010-\u2015\u2212]", "-");
		String postUrl = "https://m.dcinside.com/board/" + image.boardName().toLowerCase(Locale.ROOT) + "/" + image.id();
		boolean saved = true;
		for (String key : SteamKeyExtractor.extract(normalized)) {
			int result = dbService.insertSteamKey(new SteamKeyItem(CommonConstants.TYPE_ID_DC, key, postUrl));
			if (result == DbService.SAVE_INSERTED) {
				logger.info("Steam key saved from image / 이미지에서 스팀키 저장: {} | {}", key, postUrl);
			}
			saved &= result != DbService.SAVE_FAILED;
		}
		return saved;
	}

	/** @param keyText text read again only to find keys / 키를 찾으려고 따로 읽은 글자 */
	private record Reading(String text, String keyText) {
	}

	// The file is deleted right after reading / 파일은 읽은 뒤 바로 삭제
	private Reading read(ImageDownloader.Image image) throws IOException, InterruptedException {
		Path file = Files.createTempFile("dc-image", ".img");
		try {
			Files.write(file, OcrImage.enlarge(image.data(), image.pixels()));
			return new Reading(ocrService.readText(file), ocrService.readKeyText(file));
		} finally {
			Files.deleteIfExists(file);
		}
	}
}
