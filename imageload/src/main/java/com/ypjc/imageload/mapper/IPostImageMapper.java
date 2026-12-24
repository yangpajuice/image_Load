package com.ypjc.imageload.mapper;

import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import com.ypjc.imageload.item.PostImageItem;

/**
 * Mapper for TB_POST_IMAGE. Queries are in database/mapperPostImage.xml.
 * TB_POST_IMAGE 매퍼. 쿼리는 database/mapperPostImage.xml에 있음.
 */
@Mapper
public interface IPostImageMapper {
	// Images with IMAGE_CHK 'N', newest first / IMAGE_CHK가 'N'인 이미지, 최신순
	public List<PostImageItem> selectUnchecked(@Param("typeId") String typeId, @Param("limit") int limit);
	// Save the text and set IMAGE_CHK 'Y'; 0 if the image changed meanwhile / 글자 저장 후 IMAGE_CHK 'Y', 그사이 이미지가 바뀌었으면 0
	public int updateImageText(@Param("typeId") String typeId, @Param("item") PostImageItem item, @Param("text") String text);
}
