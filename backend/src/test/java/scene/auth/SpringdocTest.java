package scene.auth;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import scene.TestcontainersConfiguration;
import tools.jackson.databind.json.JsonMapper;

/** API 문서는 기본 꺼짐. 켜는 프로필(local)에서만 나온다 */
class SpringdocTest {

    @Nested
    @SpringBootTest
    @AutoConfigureMockMvc
    @Import(TestcontainersConfiguration.class)
    class 기본_설정 {

        @Autowired
        MockMvc mockMvc;

        @Test
        void API_문서와_Swagger_UI가_없다() throws Exception {
            mockMvc.perform(get("/v3/api-docs")).andExpect(status().isNotFound());
            mockMvc.perform(get("/swagger-ui/index.html")).andExpect(status().isNotFound());
            // 정적 리소스 경로는 열지 않는다
            mockMvc.perform(get("/webjars/swagger-ui/index.html")).andExpect(status().isUnauthorized());
        }
    }

    @Nested
    @SpringBootTest
    @AutoConfigureMockMvc
    @Import(TestcontainersConfiguration.class)
    @TestPropertySource(properties = {"springdoc.api-docs.enabled=true", "springdoc.swagger-ui.enabled=true"})
    class 켰을_때 {

        @Autowired
        MockMvc mockMvc;

        @Test
        void API_문서가_나온다() throws Exception {
            mockMvc.perform(get("/v3/api-docs")).andExpect(status().isOk());
        }

        /** 앱 타입의 원본. CI가 다시 만들어 커밋된 것과 다르면 실패한다 */
        @Test
        void 앱이_쓰는_API_문서를_내보낸다() throws Exception {
            String body = mockMvc.perform(get("/v3/api-docs")).andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
            JsonMapper mapper = JsonMapper.builder().build();
            String pretty = mapper.writerWithDefaultPrettyPrinter().writeValueAsString(mapper.readTree(body)) + "\n";
            Files.writeString(Path.of("../app/src/api/openapi.json"), pretty);
        }
    }
}
