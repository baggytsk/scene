package scene.app;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import scene.TestcontainersConfiguration;
import scene.app.AppVersionProperties.Platform;

/** 강제 업데이트. Android는 숫자가 아닌 값을 넣은 모양 (그래도 서버가 뜬다) */
@SpringBootTest(properties = {
        "SCENE_APP_IOS_MIN_BUILD=8", "SCENE_APP_IOS_LATEST_BUILD=9", "SCENE_APP_IOS_UPDATE_URL=https://apps.example.com/ios",
        "SCENE_APP_ANDROID_MIN_BUILD=팔", "SCENE_APP_ANDROID_LATEST_BUILD=", "SCENE_APP_ANDROID_UPDATE_URL="})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class AppVersionTest {

    static final String URL = "https://apps.example.com/ios";

    @Autowired
    MockMvc mockMvc;

    @Test
    void 로그인_없이_플랫폼마다_최소_빌드를_주고_잘못_넣은_곳은_막지_않는다() throws Exception {
        mockMvc.perform(get("/app/minimum-version"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ios.minBuild").value(8))
                .andExpect(jsonPath("$.ios.updateUrl").value(URL))
                .andExpect(jsonPath("$.android").doesNotExist());
    }

    @Test
    void 받을_수_없는_번호나_갈_곳이_없으면_막지_않는다() {
        assertThat(AppVersionController.check("iOS", new Platform("9", " 9 ", URL)))
                .isEqualTo(new AppVersionController.MinimumBuild(9, URL));
        assertThat(AppVersionController.check("iOS", new Platform("80", "9", URL))).isNull();
        assertThat(AppVersionController.check("iOS", new Platform("8", null, URL))).isNull();
        assertThat(AppVersionController.check("iOS", new Platform("8", "9", " "))).isNull();
        assertThat(AppVersionController.check("iOS", new Platform("8", "9", "apps.example.com"))).isNull();
        assertThat(AppVersionController.check("iOS", new Platform("8번", "9", URL))).isNull();
        assertThat(AppVersionController.check("iOS", new Platform("8", "아홉", URL))).isNull();
        assertThat(AppVersionController.check("iOS", new Platform("", "9", URL))).isNull();
        assertThat(AppVersionController.check("iOS", new Platform(null, "9", URL))).isNull();
        assertThat(AppVersionController.check("iOS", null)).isNull();
    }
}
