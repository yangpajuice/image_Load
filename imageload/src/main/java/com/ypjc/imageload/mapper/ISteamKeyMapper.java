package com.ypjc.imageload.mapper;

import org.apache.ibatis.annotations.Mapper;

import com.ypjc.imageload.item.SteamKeyItem;

/**
 * Mapper for TB_STEAM_KEY. Queries are in database/mapperSteamKey.xml.
 * TB_STEAM_KEY 매퍼. 쿼리는 database/mapperSteamKey.xml에 있음.
 */
@Mapper
public interface ISteamKeyMapper {
	// 1 = inserted, 0 = already exists / 1이면 추가, 0이면 이미 있음
	public int insertSteamKey(SteamKeyItem item);
}
