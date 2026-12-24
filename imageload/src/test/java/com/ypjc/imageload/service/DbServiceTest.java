package com.ypjc.imageload.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.ypjc.imageload.item.PostImageItem;
import com.ypjc.imageload.item.SteamKeyItem;
import com.ypjc.imageload.mapper.IPostImageMapper;
import com.ypjc.imageload.mapper.ISteamKeyMapper;

/** Save results with a mocked mapper / mock 매퍼로 저장 결과 검증 */
class DbServiceTest {
	private final ISteamKeyMapper mapper = mock(ISteamKeyMapper.class);
	private final IPostImageMapper postImageMapper = mock(IPostImageMapper.class);
	private final DbService service = new DbService(mapper, postImageMapper);
	private final SteamKeyItem item = new SteamKeyItem("DC", "AAAA1-BBBB2-CCCC3", "https://m.dcinside.com/board/indiegame/1");

	@Test
	void reportsInsertedExistingAndFailed() {
		when(mapper.insertSteamKey(item)).thenReturn(1).thenReturn(0).thenThrow(new RuntimeException("db down"));

		assertEquals(DbService.SAVE_INSERTED, service.insertSteamKey(item));
		assertEquals(DbService.SAVE_EXISTS, service.insertSteamKey(item));
		assertEquals(DbService.SAVE_FAILED, service.insertSteamKey(item));
	}

	@Test
	void findsDcImagesAndReturnsNothingOnDbError() {
		List<PostImageItem> images = List.of(new PostImageItem("INDIEGAME", 1, 1, "https://img.example.com/1.jpg"));
		when(postImageMapper.selectUnchecked("DC", 20)).thenReturn(images).thenThrow(new RuntimeException("db down"));

		assertEquals(images, service.findUncheckedImages(20));
		assertTrue(service.findUncheckedImages(20).isEmpty());
	}

	@Test
	void reportsDbErrorWhenTextIsNotSaved() {
		when(postImageMapper.updateImageText(any(), any(), any())).thenThrow(new RuntimeException("db down"));

		assertFalse(service.saveImageText(new PostImageItem("INDIEGAME", 1, 1, "https://img.example.com/1.jpg"), "text"));
	}

	@Test
	void savesImageTextCutToTheColumn() {
		PostImageItem image = new PostImageItem("INDIEGAME", 1, 1, "https://img.example.com/1.jpg");

		assertTrue(service.saveImageText(image, "가".repeat(600)));
		verify(postImageMapper).updateImageText("DC", image, "가".repeat(PostImageItem.MAX_IMAGE_STRING));
		assertTrue(service.saveImageText(image, null));
		verify(postImageMapper).updateImageText("DC", image, null);
	}

	@Test
	void invalidItemIsNotSentToDb() {
		assertEquals(DbService.SAVE_FAILED, service.insertSteamKey(new SteamKeyItem("DC", "", null)));
		verify(mapper, never()).insertSteamKey(any());
	}
}
