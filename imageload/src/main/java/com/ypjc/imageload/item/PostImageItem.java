package com.ypjc.imageload.item;

/**
 * One image of a post in TB_POST_IMAGE, saved by the dc crawler. PK = (TYPE_ID, boardName, id, seq).
 * dc 크롤러가 TB_POST_IMAGE에 저장한 글의 이미지 하나. PK = (TYPE_ID, boardName, id, seq).
 *
 * @param boardName gallery id in upper case, same as TB_POST / 갤러리 ID 대문자, TB_POST와 같음
 * @param id        post number / 글 번호
 * @param seq       order in the post, from 1 / 글 안에서의 순서, 1부터
 */
public record PostImageItem(String boardName, long id, int seq, String imageUrl) {
	// Column size in TB_POST_IMAGE / TB_POST_IMAGE 컬럼 길이
	public static final int MAX_IMAGE_STRING = 500;

	/** Text cut to the size of IMAGE_STRING / IMAGE_STRING 컬럼 길이로 자른 글자 */
	public static String cutText(String text) {
		// Count code points: MariaDB counts an emoji as one character / MariaDB는 이모지를 한 글자로 세므로 코드 포인트 기준
		if (text == null || text.codePointCount(0, text.length()) <= MAX_IMAGE_STRING) {
			return text;
		}
		return text.substring(0, text.offsetByCodePoints(0, MAX_IMAGE_STRING));
	}
}
