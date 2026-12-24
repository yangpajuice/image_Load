package com.ypjc.imageload.scheduler;

import java.io.IOException;
import java.time.Duration;

/** The site answered 429 Too Many Requests / 사이트가 429(요청 과다)로 응답함 */
class RateLimitedException extends IOException {
	private static final long serialVersionUID = 1L;

	private final Duration retryAfter;

	/** @param retryAfter wait asked by the site, zero if not given / 사이트가 요구한 대기 시간, 없으면 0 */
	RateLimitedException(String url, Duration retryAfter) {
		super("429 Too Many Requests: " + url);
		this.retryAfter = retryAfter;
	}

	Duration retryAfter() {
		return retryAfter;
	}
}
