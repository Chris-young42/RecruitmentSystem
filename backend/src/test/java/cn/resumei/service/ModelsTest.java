package cn.resumei.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

import cn.resumei.Core;
import cn.resumei.repository.JdbcStore;
import cn.resumei.repository.ModelRepository;
import cn.resumei.support.DataCipher;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class ModelsTest {
  ModelService models;
  MockRestServiceServer server;
  DataCipher cipher;

  @BeforeEach
  void setup() {
    var jdbc = mock(JdbcTemplate.class);
    cipher = new DataCipher("a1".repeat(32));
    for (String name : List.of("deepseek", "bailian")) {
      var encrypted = cipher.seal(name + "-example-secret");
      assertFalse(encrypted.contains("example-secret"));
      when(jdbc.queryForList("select * from model_config where provider=?", name))
          .thenReturn(
              List.of(
                  Map.of(
                      "workspace", "testspace", "region", "cn-beijing", "ciphertext", encrypted)));
    }
    var builder = RestClient.builder();
    server = MockRestServiceServer.bindTo(builder).build();
    models =
        new ModelService(
            mock(AuditService.class),
            cipher,
            new ModelRepository(new JdbcStore(jdbc)),
            builder.build());
  }

  @Test
  void credentialsAreNotSharedAndVectorsAreReordered() {
    server
        .expect(requestTo("https://api.deepseek.com/chat/completions"))
        .andExpect(header("Authorization", "Bearer deepseek-example-secret"))
        .andExpect(jsonPath("$.model").value("deepseek-flash"))
        .andExpect(jsonPath("$.messages[1].content").value("[已隐藏]"))
        .andRespond(
            withSuccess(
                """
                {"choices":[{"finish_reason":"stop","message":{"content":"{\\"ok\\":true}"}}]}
                """,
                MediaType.APPLICATION_JSON));
    server
        .expect(
            requestTo(
                "https://testspace.cn-beijing.maas.aliyuncs.com/compatible-mode/v1/embeddings"))
        .andExpect(header("Authorization", "Bearer bailian-example-secret"))
        .andExpect(jsonPath("$.model").value("text-embedding-v4"))
        .andExpect(jsonPath("$.dimensions").value(1024))
        .andRespond(
            withSuccess(
                Core.om
                    .valueToTree(
                        Map.of(
                            "data",
                            List.of(
                                Map.of("index", 1, "embedding", Collections.nCopies(1024, 2)),
                                Map.of("index", 0, "embedding", Collections.nCopies(1024, 1)))))
                    .toString(),
                MediaType.APPLICATION_JSON));
    assertTrue(models.chat("test", "json", "13812345678", "test").path("ok").asBoolean());
    var result = models.vectors(List.of("a", "b"), "test", false);
    assertEquals(1, result.get(0)[0]);
    assertEquals(2, result.get(1)[0]);
    server.verify();
  }

  @Test
  void rejectMalformedProviderOutput() {
    server
        .expect(anything())
        .andRespond(
            withSuccess(
                """
                {"choices":[{"finish_reason":"stop","message":{"content":"not json"}}]}
                """,
                MediaType.APPLICATION_JSON));
    server
        .expect(anything())
        .andRespond(
            withSuccess(
                """
                {"data":[{"index":0,"embedding":[1,2]}]}
                """,
                MediaType.APPLICATION_JSON));
    assertThrows(Core.Problem.class, () -> models.chat("test", "json", "hello", "test"));
    assertThrows(Core.Problem.class, () -> models.vectors(List.of("bad"), "test", false));
    server.verify();
  }

  @Test
  void rejectBadKey() {
    server.expect(anything()).andRespond(withUnauthorizedRequest());
    var e = assertThrows(Core.Problem.class, () -> models.chat("test", "json", "hello", "test"));
    assertEquals(422, e.code);
    assertFalse(e.getMessage().contains("example-secret"));
    server.verify();
  }
}
