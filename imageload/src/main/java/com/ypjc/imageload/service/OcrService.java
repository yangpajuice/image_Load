package com.ypjc.imageload.service;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Reads text in images with the tesseract command line program. It runs as a separate process, so no screen is
 * needed and a crash in it does not stop this app.
 * tesseract 명령줄 프로그램으로 이미지의 글자를 읽음. 별도 프로세스라 화면이 필요 없고, 비정상 종료해도 앱은 계속 동작.
 */
@Service
public class OcrService {
	private final Logger logger = LoggerFactory.getLogger(this.getClass());

	private static final int TIMEOUT_SECONDS = 60;
	// Keys have only these characters, always in English / 키는 이 문자로만 되어 있고 항상 영어로 읽음
	private static final String KEY_CHARACTERS = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789-";
	private static final String KEY_LANGUAGE = "eng";

	private final String command;
	private final String language;
	private boolean ready;
	private boolean problemLogged;

	OcrService(@Value("${crawler.image.ocr-command:tesseract}") String command,
			@Value("${crawler.image.ocr-language:kor+eng}") String language) {
		if (!language.matches("\\w+(\\+\\w+)*")) {
			throw new IllegalArgumentException("Invalid crawler.image.ocr-language / 잘못된 언어 설정: " + language);
		}
		this.command = command;
		this.language = language;
	}

	/**
	 * True if tesseract and the language data are installed. Checked until it succeeds, so installing them later
	 * needs no restart. The problem is logged once.
	 * tesseract와 언어 데이터가 설치되어 있으면 true. 성공할 때까지 확인하므로 나중에 설치해도 재시작이 필요 없음.
	 * 문제는 한 번만 로그로 남김.
	 */
	public synchronized boolean isReady() throws InterruptedException {
		if (ready) {
			return true;
		}
		String problem;
		try {
			List<String> installed = run(List.of(command, "--list-langs")).lines().map(String::strip).toList();
			List<String> missing = Stream.of((language + "+" + KEY_LANGUAGE).split("\\+")).distinct()
					.filter(l -> !installed.contains(l)).toList();
			if (missing.isEmpty()) {
				ready = true;
				logger.info("OCR ready / 글자 인식 준비됨: {}", language);
				return true;
			}
			problem = "language data missing / 언어 데이터 없음: " + missing;
		} catch (IOException e) {
			problem = e.getMessage();
		}
		if (!problemLogged) {
			problemLogged = true;
			logger.error("OCR not available, images are not read until tesseract is installed"
					+ " / 글자 인식 불가, tesseract를 설치할 때까지 이미지를 읽지 않음: {}", problem);
		}
		return false;
	}

	/** Text in the image, one line per text line, "" if there is none / 이미지의 글자, 없으면 "" */
	public String readText(Path image) throws IOException, InterruptedException {
		return clean(run(List.of(command, image.toAbsolutePath().toString(), "stdout", "-l", language, "--dpi", "150")));
	}

	/**
	 * Text read only to find Steam keys: scattered text (psm 11), key characters only. Other words come out wrong.
	 * 스팀키를 찾기 위한 읽기: 흩어진 글자(psm 11)를 키에 쓰이는 문자로만 읽음. 다른 단어는 엉뚱하게 나옴.
	 */
	public String readKeyText(Path image) throws IOException, InterruptedException {
		return clean(run(List.of(command, image.toAbsolutePath().toString(), "stdout", "-l", KEY_LANGUAGE, "--dpi", "150",
				"--psm", "11", "-c", "tessedit_char_whitelist=" + KEY_CHARACTERS)));
	}

	/** Remove control characters and blank lines / 제어 문자와 빈 줄 제거 */
	static String clean(String text) {
		return text.lines().map(line -> line.replaceAll("[\\p{Cntrl}\\s]+", " ").strip())
				.filter(line -> !line.isEmpty()).collect(Collectors.joining("\n"));
	}

	// Arguments are passed as a list, without a shell / 셸 없이 인자를 목록으로 전달
	private static String run(List<String> args) throws IOException, InterruptedException {
		File out = File.createTempFile("ocr", ".out");
		File err = File.createTempFile("ocr", ".err");
		try {
			ProcessBuilder builder = new ProcessBuilder(args).redirectOutput(out).redirectError(err);
			// One CPU core only, so the server stays responsive / 서버가 느려지지 않도록 CPU 코어 하나만 사용
			builder.environment().put("OMP_THREAD_LIMIT", "1");
			Process process = builder.start();
			try {
				if (!process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
					throw new IOException("OCR timeout / 글자 인식 시간 초과: " + TIMEOUT_SECONDS + "s");
				}
			} finally {
				process.destroyForcibly().waitFor(5, TimeUnit.SECONDS);
			}
			if (process.exitValue() != 0) {
				String message = clean(read(err)).replace('\n', ' ');
				throw new IOException("OCR exit code " + process.exitValue() + ": "
						+ message.substring(0, Math.min(200, message.length())));
			}
			return read(out);
		} finally {
			Files.deleteIfExists(out.toPath());
			Files.deleteIfExists(err.toPath());
		}
	}

	// Unlike Files.readString, bad bytes do not cause an exception / Files.readString과 달리 잘못된 바이트가 있어도 예외 없음
	private static String read(File file) throws IOException {
		return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
	}
}
