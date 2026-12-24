package com.ypjc.imageload;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Map;

import org.apache.ibatis.session.SqlSessionFactory;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import com.ypjc.imageload.item.PostImageItem;
import com.ypjc.imageload.mapper.IPostImageMapper;
import com.ypjc.imageload.mapper.ISteamKeyMapper;

// The mappers are mocked and the connection values are dummies, so tests never touch the real DB
// 매퍼는 mock이고 접속 값은 더미이므로 테스트가 실제 DB에 접근하지 않음
@SpringBootTest(properties = {"spring.datasource.url=jdbc:mariadb://localhost:1/test",
		"spring.datasource.username=test", "spring.datasource.password="})
class ImageloadApplicationTests {
	@MockitoBean
	private ISteamKeyMapper steamKeyMapper;
	@MockitoBean
	private IPostImageMapper postImageMapper;
	@Autowired
	private SqlSessionFactory sqlSessionFactory;

	@Test
	void contextLoads() {
	}

	// Builds the SQL and reads every value without a DB connection / DB 연결 없이 SQL과 값 바인딩 검증
	@Test
	void imageTextSqlBindsEveryValue() {
		var config = sqlSessionFactory.getConfiguration();
		String namespace = IPostImageMapper.class.getName();
		PostImageItem item = new PostImageItem("INDIEGAME", 7, 1, "https://img.example.com/1.jpg");
		Map<String, Object> param = Map.of("typeId", "DC", "item", item, "text", "글자", "limit", 20);

		var meta = config.newMetaObject(param);
		var update = config.getMappedStatement(namespace + ".updateImageText").getBoundSql(param);
		assertEquals(List.of("글자", "DC", "INDIEGAME", 7L, 1, item.imageUrl()),
				update.getParameterMappings().stream().map(p -> meta.getValue(p.getProperty())).toList());
		var select = config.getMappedStatement(namespace + ".selectUnchecked").getBoundSql(param);
		assertEquals(List.of("DC", 20),
				select.getParameterMappings().stream().map(p -> meta.getValue(p.getProperty())).toList());
	}

	@Test
	void steamKeySqlIsMapped() {
		assertEquals(3, sqlSessionFactory.getConfiguration().getMappedStatement(ISteamKeyMapper.class.getName() + ".insertSteamKey")
				.getBoundSql(null).getParameterMappings().size());
	}
}
