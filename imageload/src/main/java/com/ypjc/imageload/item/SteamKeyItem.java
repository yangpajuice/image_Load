package com.ypjc.imageload.item;

/**
 * A key to insert into TB_STEAM_KEY. PK = (typeId, steamKey).
 * TB_STEAM_KEY에 추가할 키. PK = (typeId, steamKey).
 */
public class SteamKeyItem {
	// Column sizes in TB_STEAM_KEY / TB_STEAM_KEY 컬럼 길이
	public static final int MAX_TYPE_ID = 20;
	public static final int MAX_STEAM_KEY = 50;
	public static final int MAX_URL = 300;

	private final String typeId;
	private final String steamKey;
	private final String url; // Post the key was found in / 키가 올라온 글

	public SteamKeyItem(String typeId, String steamKey, String url) {
		this.typeId = typeId;
		this.steamKey = steamKey;
		this.url = url;
	}

	/**
	 * Check NOT NULL and column lengths before writing to the DB.
	 * DB에 쓰기 전에 NOT NULL과 컬럼 길이 검증.
	 *
	 * @throws IllegalArgumentException when a value does not fit / 값이 맞지 않는 경우
	 */
	public void validate() {
		require("TYPE_ID", typeId, MAX_TYPE_ID, true);
		require("STEAM_KEY", steamKey, MAX_STEAM_KEY, true);
		require("URL", url, MAX_URL, false);
	}

	private static void require(String column, String value, int max, boolean notNull) {
		if (value == null || value.isBlank()) {
			if (notNull) {
				throw new IllegalArgumentException(column + " is required / 필수 값 없음");
			}
			return;
		}
		if (value.length() > max) {
			// Value itself is not printed (it may be a key) / 키일 수 있으므로 값 자체는 출력하지 않음
			throw new IllegalArgumentException(column + " too long / 길이 초과: " + value.length() + " > " + max);
		}
	}

	public String getTypeId() {
		return typeId;
	}

	public String getSteamKey() {
		return steamKey;
	}

	public String getUrl() {
		return url;
	}
}
