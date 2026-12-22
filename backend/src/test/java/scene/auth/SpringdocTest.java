package scene.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.lang.reflect.RecordComponent;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.core.ResolvableType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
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

        @Autowired
        @Qualifier("requestMappingHandlerMapping")
        RequestMappingHandlerMapping handlers;

        @Test
        void API_문서가_나온다() throws Exception {
            mockMvc.perform(get("/v3/api-docs")).andExpect(status().isOk());
        }

        /** 문서는 타입을 짧은 이름으로 적어, 이름이 같은 두 타입은 하나가 다른 하나를 조용히 덮는다 */
        @Test
        void API_타입_이름이_겹치지_않는다() {
            Map<String, Set<Class<?>>> byName = new TreeMap<>();
            Set<Class<?>> seen = new HashSet<>();
            handlers.getHandlerMethods().values().stream()
                    .filter(h -> h.getBeanType().getPackageName().startsWith("scene"))
                    .forEach(h -> {
                        collect(ResolvableType.forMethodReturnType(h.getMethod()), seen);
                        for (int i = 0; i < h.getMethod().getParameterCount(); i++) {
                            if (h.getMethod().getParameters()[i].isAnnotationPresent(RequestBody.class)) {
                                collect(ResolvableType.forMethodParameter(h.getMethod(), i), seen);
                            }
                        }
                    });
            seen.forEach(c -> byName.computeIfAbsent(c.getSimpleName(), k -> new HashSet<>()).add(c));
            byName.values().removeIf(classes -> classes.size() == 1);
            assertThat(seen).isNotEmpty();
            assertThat(byName).isEmpty();
        }

        private static void collect(ResolvableType type, Set<Class<?>> seen) {
            for (ResolvableType generic : type.getGenerics()) {
                collect(generic, seen);
            }
            Class<?> raw = type.resolve();
            if (raw == null || !raw.isRecord() || !raw.getPackageName().startsWith("scene") || !seen.add(raw)) {
                return;
            }
            for (RecordComponent component : raw.getRecordComponents()) {
                collect(ResolvableType.forType(component.getGenericType()), seen);
            }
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
