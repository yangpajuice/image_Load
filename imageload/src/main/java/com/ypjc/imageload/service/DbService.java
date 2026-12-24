package com.ypjc.imageload.service;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.ypjc.imageload.constants.CommonConstants;
import com.ypjc.imageload.item.PostImageItem;
import com.ypjc.imageload.item.SteamKeyItem;
import com.ypjc.imageload.mapper.IPostImageMapper;
import com.ypjc.imageload.mapper.ISteamKeyMapper;

/**
 * Reads TB_POST_IMAGE and saves the results. The tables are created by the dc crawler.
 * TB_POST_IMAGE를 읽고 결과를 저장. 테이블은 dc 크롤러가 생성함.
 */
@Service
public class DbService {
	private final Logger logger = LoggerFactory.getLogger(this.getClass());

	/** Result of {@link #insertSteamKey}: newly saved / 새로 저장됨 */
	public static final int SAVE_INSERTED = 1;
	/** Result of {@link #insertSteamKey}: already in the table / 이미 저장되어 있음 */
	public static final int SAVE_EXISTS = 0;
	/** Result of {@link #insertSteamKey}: invalid value or DB error / 값 오류 또는 DB 오류 */
	public static final int SAVE_FAILED = -1;

	private final ISteamKeyMapper steamKeyMapper;
	private final IPostImageMapper postImageMapper;

	DbService(ISteamKeyMapper steamKeyMapper, IPostImageMapper postImageMapper) {
		this.steamKeyMapper = steamKeyMapper;
		this.postImageMapper = postImageMapper;
	}

	/**
	 * Save a found Steam key. A key that already exists is left as it is (USED_DATE, RESULT kept).
	 * One single statement, so no explicit transaction is needed.
	 * 찾은 스팀키 저장. 이미 있는 키는 그대로 둠 (USED_DATE, RESULT 유지).
	 * 쿼리 하나뿐이므로 별도 트랜잭션은 필요 없음.
	 *
	 * @return {@link #SAVE_INSERTED}, {@link #SAVE_EXISTS} or {@link #SAVE_FAILED}
	 */
	public int insertSteamKey(SteamKeyItem item) {
		try {
			// Check NOT NULL / length limits before writing / 쓰기 전 NOT NULL·길이 검증
			item.validate();
			return (steamKeyMapper.insertSteamKey(item) > 0) ? SAVE_INSERTED : SAVE_EXISTS;

		} catch (Exception e) {
			// Item is not logged: it contains the key / 키가 들어 있으므로 item은 로그에 남기지 않음
			logger.error("Failed to save steam key / 스팀키 저장 실패", e);
			return SAVE_FAILED;
		}
	}

	/** Images not checked yet, newest first; empty on a DB error / 아직 확인하지 않은 이미지(최신순), DB 오류면 빈 목록 */
	public List<PostImageItem> findUncheckedImages(int limit) {
		try {
			return postImageMapper.selectUnchecked(CommonConstants.TYPE_ID_DC, limit);
		} catch (Exception e) {
			logger.error("Failed to find images / 이미지 조회 실패", e);
			return List.of();
		}
	}

	/**
	 * Save the text of an image and mark it as checked. Text longer than the column is cut.
	 * 이미지의 글자를 저장하고 확인됨으로 표시. 컬럼보다 긴 글자는 자름.
	 *
	 * @param text null if the image could not be read / 이미지를 읽지 못했으면 null
	 * @return false on a DB error / DB 오류면 false
	 */
	public boolean saveImageText(PostImageItem item, String text) {
		try {
			postImageMapper.updateImageText(CommonConstants.TYPE_ID_DC, item, PostImageItem.cutText(text));
			return true;
		} catch (Exception e) {
			logger.error("Failed to save image text / 이미지 글자 저장 실패", e);
			return false;
		}
	}
}
