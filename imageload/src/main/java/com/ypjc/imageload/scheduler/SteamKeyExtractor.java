package com.ypjc.imageload.scheduler;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Finds Steam keys in text, by the same rule as the dc crawler / dc 크롤러와 같은 규칙으로 글자에서 스팀키를 찾음 */
final class SteamKeyExtractor {
	// Steam key: 3 or 5 groups of 5 letters/digits, e.g. AAAA1-BBBB2-CCCC3. Not part of a longer token.
	// 스팀키: 영문·숫자 5자리 3묶음 또는 5묶음 (예: AAAA1-BBBB2-CCCC3). 더 긴 문자열의 일부는 제외.
	private static final Pattern STEAM_KEY = Pattern.compile(
			"(?<![A-Za-z0-9-])[A-Za-z0-9]{5}(?:-[A-Za-z0-9]{5}){2}(?:-[A-Za-z0-9]{5}-[A-Za-z0-9]{5})?(?![A-Za-z0-9-])");
	// URLs are removed first so path segments are not taken as keys / URL 경로가 키로 잡히지 않도록 먼저 제거
	private static final Pattern URL_TEXT = Pattern.compile("https?://\\S+");

	private SteamKeyExtractor() {
	}

	/**
	 * Steam keys in the text, upper-cased, without duplicates, in order of appearance.
	 * 텍스트 안의 스팀키를 대문자로, 중복 없이, 나온 순서대로 반환.
	 */
	static List<String> extract(String text) {
		Set<String> keys = new LinkedHashSet<>();
		Matcher m = STEAM_KEY.matcher(URL_TEXT.matcher(text).replaceAll(" "));
		while (m.find()) {
			keys.add(m.group().toUpperCase(Locale.ROOT));
		}
		return new ArrayList<>(keys);
	}
}
